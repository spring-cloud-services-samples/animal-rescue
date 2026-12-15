#!/usr/bin/env bash
# Build the adoption-assessor image, load it into the kind cluster and (re)deploy the two TDF streams.
#   deploy-pipeline.sh [--mock-llm] [--reuse-image] [tag]
#   --mock-llm     point the assessor at the scripted mock LLM on the laptop (e2e/mock-llm, port 9999) instead of LM Studio
#   --reuse-image  skip the build and redeploy the version of the assessor that is already registered
# Needs the Data Flow server on localhost:9393:  kubectl -n dataflow port-forward svc/dataflow-release-server 9393:8080
set -euo pipefail
cd "$(dirname "$0")/.."
export KIND_EXPERIMENTAL_PROVIDER=podman CONTAINER_CONNECTION=tdf-root KUBECONFIG="$PWD/scripts/out/kubeconfig-tdf"
DF=${DATAFLOW_URL:-http://localhost:9393}
LAST_IMAGE="$PWD/scripts/out/assessor-image"   # the image the last build produced (scripts/out is gitignored)
MOCK_LLM=false REUSE=false TAG=""
for arg in "$@"; do
  case $arg in
    --mock-llm) MOCK_LLM=true ;;
    --reuse-image) REUSE=true ;;
    *) TAG=$arg ;;
  esac
done
# Deployment properties: the LLM the assessor talks to (from a pod, host.containers.internal is the laptop)
PROPS=""
if [[ $MOCK_LLM == true ]]; then
  PROPS="app.adoption-assessor.spring.ai.openai.base-url=http://host.containers.internal:9999/v1,app.adoption-assessor.spring.ai.openai.chat.options.model=mock-model"
fi

if [[ $REUSE == true ]]; then
  IMAGE_URI=$(cat "$LAST_IMAGE" 2>/dev/null) || { echo "No image built yet: run without --reuse-image first"; exit 1; }
else
  TAG=${TAG:-$(date +%Y%m%d%H%M%S)}   # a new tag per build: kind keeps images by tag and the pull policy is IfNotPresent
  IMAGE_URI=localhost/animal-rescue/adoption-assessor:$TAG
  ./mvnw -q -B -pl adoption-assessor package -DskipTests
  podman build -q -t "$IMAGE_URI" adoption-assessor >/dev/null
  podman save -o "${TMPDIR:-/tmp}/adoption-assessor.tar" "$IMAGE_URI"
  kind load image-archive "${TMPDIR:-/tmp}/adoption-assessor.tar" --name tdf
  mkdir -p "$(dirname "$LAST_IMAGE")" && echo "$IMAGE_URI" > "$LAST_IMAGE"
fi

api() { curl -s -m 120 -o /dev/null -w "%{http_code}" "$@"; }
for s in assess audit; do api -X DELETE "$DF/streams/definitions/$s" >/dev/null || true; done
for v in $(curl -s "$DF/apps/processor/adoption-assessor" | python3 -c "import json,sys;print(' '.join(v['version'] for v in json.load(sys.stdin).get('versions') or []))" 2>/dev/null); do
  api -X DELETE "$DF/apps/processor/adoption-assessor/$v" >/dev/null || true
done
api -X POST "$DF/apps" -d 'uri=https://dataflow.spring.io/rabbitmq-docker-tdf-2-0' >/dev/null   # stock apps (filter, log, ...), keeps existing registrations
api -X POST "$DF/apps/processor/adoption-assessor" -d "uri=docker:$IMAGE_URI"

# The backend publishes to :adoption-requests and consumes :adoption-assessments (its own group); audit logs only HIGH concern.
curl -s -m 60 -o /dev/null -X POST "$DF/streams/definitions" --data-urlencode name=assess \
  --data-urlencode 'definition=:adoption-requests > adoption-assessor > :adoption-assessments' -d deploy=false
# the deployments endpoint takes a JSON map of properties
BODY=$(PROPS="$PROPS" python3 -c "import json,os;print(json.dumps(dict(p.split('=',1) for p in os.environ['PROPS'].split(',') if p)))")
curl -s -m 120 -o /dev/null -X POST "$DF/streams/deployments/assess" -H 'Content-Type: application/json' -d "$BODY"
curl -s -m 60 -o /dev/null -X POST "$DF/streams/definitions" --data-urlencode name=audit \
  --data-urlencode "definition=:adoption-assessments > filter --expression=#jsonPath(payload,'\$.concern')=='HIGH' | log" -d deploy=true
echo "Deploying (about a minute): kubectl -n dataflow get pods"
