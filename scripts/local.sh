#!/bin/bash

set -euo pipefail

readonly ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/.."
QUIET_MODE="--quiet"
# Set by "start --gateway": run behind the local Tanzu API Gateway + Local Authorization Server.
BACKEND_RUN_ARGS=""
GATEWAY_MODE="false"

startPlatformServices() {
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
    pkill node || true
  fi
}

startFrontend() {
  cd frontend || exit 1
  stopFrontend

  printf "\n======== Starting frontend ========\n"
  if [[ $GATEWAY_MODE == "true" ]]; then
    # Browse http://localhost:8889/rescue - everything goes through the gateway
    unset REACT_APP_CHAT_SERVER_URI
    export REACT_APP_BACKEND_BASE_URI="/api"
    export REACT_APP_LOGIN_URI="/rescue/login"
    export REACT_APP_LOGOUT_URI="/scg-logout?redirect=/rescue"
  else
    export REACT_APP_CHAT_SERVER_URI="http://localhost:8081/chat"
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
    pkill java || true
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

  if [[ $GATEWAY_MODE == "true" ]]; then
    BACKEND_RUN_ARGS="-Dspring-boot.run.profiles=local-gateway"
    startPlatformServices
  fi
  startBackend "$1"
  startChatServer "$1"
  startFrontend "$1"
}

stop() {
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
  if [[ $1 == "$QUIET_MODE" ]]; then
    npm test
  else
    npm run open
  fi
  cd ..
}

trap stop SIGINT

case $1 in
init)
  init
  ;;
backend)
  testBackend
  ;;
ci)
  testBackend
  start $QUIET_MODE
  testE2e $QUIET_MODE
  stop
  ;;
e2e)
  echo 'make sure you have executed the "start" command'
  testE2e "${2:-}"
  ;;
start)
  mode="${2:-}"
  if [[ $mode == "--gateway" ]]; then
    GATEWAY_MODE="true"
    mode="${3:-}"
  fi
  start "$mode"
  if [[ $mode != "$QUIET_MODE" ]]; then
    wait
  fi
  ;;
stop)
  stop
  ;;
*)
  echo 'Unknown command. Please specify "init", "backend", "ci", "e2e", "start( --gateway)( --quiet)", or "stop"'
  ;;
esac
