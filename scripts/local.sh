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
  if lsof -i:$MOCK_LLM_PORT -t &> /dev/null; then
    kill $(lsof -i:$MOCK_LLM_PORT -t) || true
  fi
}

startMockLlm() {
  stopMockLlm
  printf "\n======== Starting mock LLM (%s) ========\n" "$MOCK_LLM_PORT"
  MOCK_LLM_PORT=$MOCK_LLM_PORT "$(nodeBin)" "$ROOT_DIR/e2e/mock-llm/server.mjs" > "$ROOT_DIR/scripts/out/mock_llm_output.log" 2>&1 &
  export OPENAI_BASE_URL="http://localhost:$MOCK_LLM_PORT/v1" OPENAI_API_KEY="mock" OPENAI_MODEL="mock-model"
}

# The Config Server serves feature flags only from Git repositories, so keep a throwaway Git repo in sync with config-repo/
syncConfigRepo() {
  mkdir -p "$CONFIG_REPO_GIT"
  rsync -a --delete --exclude .git "$CONFIG_REPO_DIR/" "$CONFIG_REPO_GIT/"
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
  for service in local-auth-server api-gateway; do
    ./mvnw -N -q tanzu-spring:launch -Dname=$service
  done
}

stopPlatformServices() {
  ./mvnw -N -q tanzu-spring:launch-stop || true
}

init() {
  ./mvnw package -DskipTests
}

stopFrontend() {
  if lsof -i:3000 -t &> /dev/null; then
    printf "\n======== Stopping frontend ========\n"
    # only the dev server on :3000 - pkill node would also kill unrelated node processes (e.g. the mock LLM, Cypress)
    kill $(lsof -i:3000 -t) || true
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
  if lsof -i:8080 -t &> /dev/null; then
    printf "\n======== Stopping backend ========\n"
    # only the backend on :8080 - pkill java would also kill the gateway and auth server launched just before it
    kill $(lsof -i:8080 -t) || true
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
  if lsof -i:8081 -t &> /dev/null; then
    printf "\n======== Stopping chat-server ========\n"
    kill $(lsof -i:8081 -t) || true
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
  if [[ $GATEWAY_MODE == "true" ]]; then
    BACKEND_RUN_ARGS="-Dspring-boot.run.profiles=local-gateway"
    startPlatformServices
  fi
  startBackend "$1"
  startChatServer "$1"
  startFrontend "$1"
}

stop() {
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

# Flags that apply to any command: --gateway (local API Gateway + SSO), --mock-llm (scripted AI model)
positional=()
for arg in "$@"; do
  case $arg in
    --gateway) GATEWAY_MODE="true" ;;
    --mock-llm) MOCK_LLM="true" ;;
    --config-server) CONFIG_SERVER="true" ;;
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
  echo 'Unknown command. Please specify "init", "gateway-routes", "config-sync", "backend", "ci", "e2e( --quiet)", "start( --quiet)", or "stop"; add --gateway, --mock-llm and/or --config-server to start, e2e and ci'
  ;;
esac
