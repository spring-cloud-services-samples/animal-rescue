#!/bin/bash

set -euo pipefail

readonly ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/.."
QUIET_MODE="--quiet"
# Set by "start --gateway": run behind the local Tanzu API Gateway + Local Authorization Server.
BACKEND_RUN_ARGS=""
GATEWAY_MODE="false"
# Set by --config-server: also run the Tanzu Config Server (2.0.0, serves config and feature flags from config-repo/).
CONFIG_SERVER="false"
CONFIG_REPO_DIR="$ROOT_DIR/config-repo"
CONFIG_REPO_GIT="$ROOT_DIR/scripts/out/config-repo-git"
# Set by --mock-llm: replace the AI model with the scripted mock in e2e/mock-llm (fast, deterministic chat tests).
MOCK_LLM="false"
MOCK_LLM_PORT=9999
# Set by --tdf: also run the AI assessment pipeline on the local Tanzu Data Flow cluster (see tdf/README.md). Implies --config-server
# (the adoption-assessment feature flag) and needs the cluster from tdf/install.sh to be up.
TDF="false"
TDF_KUBECONFIG="$ROOT_DIR/scripts/out/kubeconfig-tdf"
TDF_BROKER_PORT=5673 # not 5672: that may be a RabbitMQ already running on the laptop

# Prefer the node on the PATH, fall back to the one the Maven build installs
nodeBin() {
  command -v node || echo "$ROOT_DIR/frontend/node/node"
}

# Wait until something answers HTTP on the URL (any status), e.g. waitForHttp http://localhost:8080/actuator/health "backend"
waitForHttp() {
  local url=$1 name=$2 seconds=${3:-180}
  printf "Waiting for %s" "$name"
  for ((i = 0; i < seconds; i++)); do
    if curl -s -o /dev/null -m 2 "$url"; then
      echo " - up"
      return 0
    fi
    printf "."
    sleep 1
  done
  echo " - gave up after ${seconds}s"
  return 1
}

stopMockLlm() {
  if lsof -iTCP:$MOCK_LLM_PORT -sTCP:LISTEN -t &> /dev/null; then
    kill $(lsof -iTCP:$MOCK_LLM_PORT -sTCP:LISTEN -t) || true
  fi
}

startMockLlm() {
  stopMockLlm
  printf "\n======== Starting mock LLM (%s) ========\n" "$MOCK_LLM_PORT"
  MOCK_LLM_PORT=$MOCK_LLM_PORT "$(nodeBin)" "$ROOT_DIR/e2e/mock-llm/server.mjs" > "$ROOT_DIR/scripts/out/mock_llm_output.log" 2>&1 &
  export OPENAI_BASE_URL="http://localhost:$MOCK_LLM_PORT/v1" OPENAI_API_KEY="mock" OPENAI_MODEL="mock-model"
}

portForward() { # portForward <local port> <service> <remote port>
  if lsof -iTCP:$1 -sTCP:LISTEN -t &> /dev/null; then kill $(lsof -iTCP:$1 -sTCP:LISTEN -t) || true; fi
  KUBECONFIG="$TDF_KUBECONFIG" kubectl -n dataflow port-forward "svc/$2" "$1:$3" > "$ROOT_DIR/scripts/out/port_forward_$1.log" 2>&1 &
  for ((i = 0; i < 20; i++)); do lsof -iTCP:$1 -sTCP:LISTEN -t &> /dev/null && return 0; sleep 0.5; done
  echo "port-forward to $2 failed, see scripts/out/port_forward_$1.log"; return 1
}

brokerSecret() {
  KUBECONFIG="$TDF_KUBECONFIG" kubectl -n dataflow get secret dataflow-mq-default-user -o jsonpath="{.data.$1}" | base64 -d
}

stopTdf() {
  for port in $TDF_BROKER_PORT 9393; do
    if lsof -iTCP:$port -sTCP:LISTEN -t &> /dev/null; then kill $(lsof -iTCP:$port -sTCP:LISTEN -t) || true; fi
  done
}

startTdf() {
  printf "\n======== Starting the assessment pipeline on Tanzu Data Flow ========\n"
  if ! KUBECONFIG="$TDF_KUBECONFIG" kubectl -n dataflow get svc dataflow-release-server &> /dev/null; then
    echo "Tanzu Data Flow cluster not reachable. First time: ./tdf/install.sh (needs REGISTRY_USERNAME / REGISTRY_PASSWORD). Otherwise: podman machine start tdf; podman start tdf-control-plane (CONTAINER_CONNECTION=tdf-root); kind export kubeconfig --name tdf --kubeconfig scripts/out/kubeconfig-tdf"; return 1
  fi
  portForward 9393 dataflow-release-server 8080
  portForward $TDF_BROKER_PORT dataflow-mq 5672
  # The mock LLM runs on the laptop; the assessor pod reaches it at host.containers.internal
  local llm=""
  if [[ $MOCK_LLM == "true" ]]; then llm="--mock-llm"; fi
  "$ROOT_DIR/tdf/deploy-pipeline.sh" --reuse-image $llm
  printf "Waiting for the streams"
  local deployed="false"
  for ((i = 0; i < 90; i++)); do
    local states
    states=$(for s in assess audit; do curl -s -m 5 localhost:9393/streams/definitions/$s | python3 -c "import json,sys;print(json.load(sys.stdin).get('status'))" 2>/dev/null; done | tr '\n' ' ')
    if [[ $states == "deployed deployed " ]]; then echo " - deployed"; deployed="true"; break; fi
    printf "."; sleep 2
  done
  if [[ $deployed != "true" ]]; then echo " - gave up (assess/audit: $states); see: kubectl -n dataflow get pods"; return 1; fi
  # Broker login for the backend; read from the cluster and never printed. The consumer must be bound at startup.
  export RABBITMQ_PORT=$TDF_BROKER_PORT
  RABBITMQ_USERNAME="$(brokerSecret username)"; export RABBITMQ_USERNAME
  RABBITMQ_PASSWORD="$(brokerSecret password)"; export RABBITMQ_PASSWORD
  export ADOPTIONASSESSMENT_CONSUMER_ENABLED=true
}

# The Config Server serves feature flags only from Git repositories, so keep a throwaway Git repo in sync with config-repo/
syncConfigRepo() {
  mkdir -p "$CONFIG_REPO_GIT"
  rsync -a --delete --exclude .git "$CONFIG_REPO_DIR/" "$CONFIG_REPO_GIT/"
  if [[ $TDF == "true" ]]; then
    # --tdf has the broker and the assess stream: turn the adoption assessment flag on (config-repo/ keeps it off by default)
    sed -i.bak -E '/^  adoption-assessment:/,/defaultVariant/ s/defaultVariant: *"?off"?/defaultVariant: "on"/' "$CONFIG_REPO_GIT/animal-rescue-backend.flags.yaml"
    rm -f "$CONFIG_REPO_GIT/animal-rescue-backend.flags.yaml.bak"
  fi
  (
    cd "$CONFIG_REPO_GIT"
    [[ -d .git ]] || git init -q -b main
    git add -A
    if ! git diff --cached --quiet; then
      git -c user.name="local-config" -c user.email="local-config@localhost" commit -q -m "Sync from config-repo/"
      echo "config-repo synced to $CONFIG_REPO_GIT"
    fi
  )
}

startConfigServer() {
  syncConfigRepo
  printf "\n======== Launching Config Server 2.0.0 (8888) ========\n"
  # Scoped to this one launch: the Git backend, and a management port that does not collide with the API Gateway (8889)
  SPRING_CLOUD_CONFIG_SERVER_GIT_URI="file://$CONFIG_REPO_GIT" MANAGEMENT_SERVER_PORT=8890 \
    ./mvnw -N -q tanzu-spring:launch -Dname=config-server
}

# Regenerate config/application.yaml (local gateway routes) from the api-route-config.json files
generateGatewayRoutes() {
  "$(nodeBin)" "$ROOT_DIR/scripts/gen-gateway-routes.mjs"
}

startPlatformServices() {
  generateGatewayRoutes
  printf "\n======== Launching local API Gateway (8889) and Local Authorization Server (9000) ========\n"
  # alice (employee) and bob (adopter), same as the backend's own login in plain mode: see config/local-auth-server.yml
  SPRING_CONFIG_ADDITIONAL_LOCATION="file:$ROOT_DIR/config/local-auth-server.yml" ./mvnw -N -q tanzu-spring:launch -Dname=local-auth-server
  ./mvnw -N -q tanzu-spring:launch -Dname=api-gateway
}

stopPlatformServices() {
  ./mvnw -N -q tanzu-spring:launch-stop || true
}

init() {
  ./mvnw package -DskipTests
}

stopFrontend() {
  if lsof -iTCP:3000 -sTCP:LISTEN -t &> /dev/null; then
    printf "\n======== Stopping frontend ========\n"
    # only the dev server on :3000 - pkill node would also kill unrelated node processes (e.g. the mock LLM, Cypress)
    kill $(lsof -iTCP:3000 -sTCP:LISTEN -t) || true
  fi
}

startFrontend() {
  cd frontend || exit 1
  stopFrontend

  printf "\n======== Starting frontend ========\n"
  if [[ $GATEWAY_MODE == "true" ]]; then
    # Browse http://localhost:8889/rescue - everything goes through the gateway
    unset VITE_CHAT_SERVER_URI
    export VITE_BACKEND_BASE_URI="/api"
    export VITE_LOGIN_URI="/rescue/login"
    export VITE_LOGOUT_URI="/scg-logout?redirect=/rescue"
  else
    export VITE_CHAT_SERVER_URI="http://localhost:8081/chat"
  fi
  if [[ $1 == "$QUIET_MODE" ]]; then
    echo "Entering quiet mode, output goes here ./scripts/out/frontend_output.log"
    BROWSER=none npm start &> "$ROOT_DIR/scripts/out/frontend_output.log" &
  else
    npm start &
  fi
  cd ..
}

stopBackend() {
  if lsof -iTCP:8080 -sTCP:LISTEN -t &> /dev/null; then
    printf "\n======== Stopping backend ========\n"
    # only the backend on :8080 - pkill java would also kill the gateway and auth server launched just before it
    kill $(lsof -iTCP:8080 -sTCP:LISTEN -t) || true
  fi
}

startBackend() {
  stopBackend
  printf "\n======== Starting backend ========\n"

  if [[ $1 == "$QUIET_MODE" ]]; then
    echo "Entering quiet mode, output goes here ./scripts/out/backend_output.log"
    ./mvnw -pl backend spring-boot:run $BACKEND_RUN_ARGS > "$ROOT_DIR/scripts/out/backend_output.log" &
  else
    ./mvnw -pl backend spring-boot:run $BACKEND_RUN_ARGS &
  fi
}

stopChatServer() {
  if lsof -iTCP:8081 -sTCP:LISTEN -t &> /dev/null; then
    printf "\n======== Stopping chat-server ========\n"
    kill $(lsof -iTCP:8081 -sTCP:LISTEN -t) || true
  fi
}

startChatServer() {
  stopChatServer
  # The chat-server's MCP client connects to the backend while it starts and aborts startup if it cannot
  waitForHttp http://localhost:8080/actuator/health "backend (needed by the chat-server's MCP client)" || true
  if [[ $MOCK_LLM == "true" ]]; then
    startMockLlm
  fi
  printf "\n======== Starting chat-server ========\n"

  if [[ $1 == "$QUIET_MODE" ]]; then
    echo "Entering quiet mode, output goes here ./scripts/out/chat_server_output.log"
    ./mvnw -pl chat-server spring-boot:run $BACKEND_RUN_ARGS > "$ROOT_DIR/scripts/out/chat_server_output.log" &
  else
    ./mvnw -pl chat-server spring-boot:run $BACKEND_RUN_ARGS &
  fi
}

start() {
  mkdir -p "$ROOT_DIR/scripts/out"

  if [[ $CONFIG_SERVER == "true" ]]; then
    startConfigServer # before the apps: they read their configuration while starting
  fi
  if [[ $TDF == "true" ]]; then
    startTdf # before the backend: it reads the broker settings from the environment
  fi
  if [[ $GATEWAY_MODE == "true" ]]; then
    BACKEND_RUN_ARGS="-Dspring-boot.run.profiles=local-gateway"
    startPlatformServices
  fi
  if [[ $CONFIG_SERVER != "true" ]]; then
    # No flags to read: keep chat adoption on for local runs (it is off by default so that it fails closed elsewhere)
    export ANIMAL_RESCUE_ADOPTION_TOOLS_DEFAULT=true
  fi
  startBackend "$1"
  startChatServer "$1"
  startFrontend "$1"
}

stop() {
  stopTdf
  stopMockLlm
  stopPlatformServices
  stopChatServer
  stopBackend
  stopFrontend
}

testBackend() {
  printf "\n======== Running backend unit tests ========\n"
  ./mvnw -pl backend test
}

testE2e() {
  cd e2e || exit 1
  if [[ $CONFIG_SERVER == "true" ]]; then
    export CYPRESS_configServer=true CYPRESS_configRepo="$CONFIG_REPO_GIT"
  fi
  if [[ $TDF == "true" ]]; then
    export CYPRESS_tdf=true
    [[ $MOCK_LLM == "true" ]] && export CYPRESS_mockLlm=true
  fi
  local suffix="" status=0
  [[ $GATEWAY_MODE == "true" ]] && suffix=":gateway"
  # keep the exit status: callers may run this in a "|| ..." context where set -e is off
  if [[ $1 == "$QUIET_MODE" ]]; then
    npm run "test$suffix" || status=$?
  else
    npm run "open$suffix" || status=$?
  fi
  cd ..
  return $status
}

# Flags that apply to any command: --gateway (local API Gateway + SSO), --mock-llm (scripted AI model), --config-server, --tdf
positional=()
for arg in "$@"; do
  case $arg in
    --gateway) GATEWAY_MODE="true" ;;
    --mock-llm) MOCK_LLM="true" ;;
    --config-server) CONFIG_SERVER="true" ;;
    --tdf) TDF="true"; CONFIG_SERVER="true" ;;
    *) positional+=("$arg") ;;
  esac
done
set -- ${positional[@]+"${positional[@]}"}

trap stop SIGINT

case ${1:-} in
config-sync)
  syncConfigRepo
  ;;
gateway-routes)
  generateGatewayRoutes
  ;;
init)
  init
  ;;
backend)
  testBackend
  ;;
ci)
  testBackend
  start $QUIET_MODE
  e2e_status=0
  testE2e $QUIET_MODE || e2e_status=$?
  stop # always tear the stack down, even when the e2e tests fail
  exit $e2e_status
  ;;
e2e)
  echo 'make sure you have executed the "start" command (with the same --gateway / --mock-llm flags)'
  testE2e "${2:-}"
  ;;
start)
  start "${2:-}"
  if [[ ${2:-} != "$QUIET_MODE" ]]; then
    wait
  fi
  ;;
stop)
  stop
  ;;
*)
  echo 'Unknown command. Please specify "init", "gateway-routes", "config-sync", "backend", "ci", "e2e( --quiet)", "start( --quiet)", or "stop"; add --gateway, --mock-llm, --config-server and/or --tdf to start, e2e and ci'
  ;;
esac
