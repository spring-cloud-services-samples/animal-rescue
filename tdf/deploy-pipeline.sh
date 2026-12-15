#!/usr/bin/env bash
# Build the adoption-assessor image, load it into the kind cluster and (re)deploy the two TDF streams.
# Needs the Data Flow server on localhost:9393:  kubectl -n dataflow port-forward svc/dataflow-release-server 9393:8080
set -euo pipefail
cd "$(dirname "$0")/.."
export KIND_EXPERIMENTAL_PROVIDER=podman CONTAINER_CONNECTION=tdf-root KUBECONFIG="$PWD/scripts/out/kubeconfig-tdf"
DF=${DATAFLOW_URL:-http://localhost:9393}
TAG=${1:-$(date +%Y%m%d%H%M%S)}   # a new tag per build: kind keeps images by tag and the pull policy is IfNotPresent
IMAGE=localhost/animal-rescue/adoption-assessor:$TAG

./mvnw -q -B -pl adoption-assessor package -DskipTests
podman build -q -t "$IMAGE" adoption-assessor >/dev/null
podman save -o "${TMPDIR:-/tmp}/adoption-assessor.tar" "$IMAGE"
kind load image-archive "${TMPDIR:-/tmp}/adoption-assessor.tar" --name tdf

api() { curl -s -m 120 -o /dev/null -w "%{http_code}" "$@"; }
for s in assess audit; do api -X DELETE "$DF/streams/definitions/$s" >/dev/null || true; done
for v in $(curl -s "$DF/apps/processor/adoption-assessor" | python3 -c "import json,sys;print(' '.join(v['version'] for v in json.load(sys.stdin).get('versions') or []))" 2>/dev/null); do
  api -X DELETE "$DF/apps/processor/adoption-assessor/$v" >/dev/null || true
done
api -X POST "$DF/apps" -d 'uri=https://dataflow.spring.io/rabbitmq-docker-tdf-2-0' >/dev/null   # stock apps (filter, log, ...), keeps existing registrations
api -X POST "$DF/apps/processor/adoption-assessor" -d "uri=docker:$IMAGE"

# The backend publishes to :adoption-requests and consumes :adoption-assessments (its own group); audit logs only HIGH concern.
curl -s -m 60 -o /dev/null -X POST "$DF/streams/definitions" --data-urlencode name=assess \
  --data-urlencode 'definition=:adoption-requests > adoption-assessor > :adoption-assessments' -d deploy=true
curl -s -m 60 -o /dev/null -X POST "$DF/streams/definitions" --data-urlencode name=audit \
  --data-urlencode "definition=:adoption-assessments > filter --expression=#jsonPath(payload,'\$.concern')=='HIGH' | log" -d deploy=true
echo "Deploying (about a minute): kubectl -n dataflow get pods"
