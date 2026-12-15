#!/usr/bin/env bash
# Install Tanzu Data Flow 2.2.2 on a local kind cluster running on Podman. See README.md.
# Requires REGISTRY_USERNAME / REGISTRY_PASSWORD (Broadcom registry token) in the environment.
set -euo pipefail
cd "$(dirname "$0")"
: "${REGISTRY_USERNAME:?}" "${REGISTRY_PASSWORD:?}"
export KIND_EXPERIMENTAL_PROVIDER=podman
export KUBECONFIG="$PWD/../scripts/out/kubeconfig-tdf"
mkdir -p "$(dirname "$KUBECONFIG")"
CLUSTER=tdf; NS=dataflow
TDF_CHART=oci://tanzu-dataflow.packages.broadcom.com/dataflow/dataflow
MQ_CHART=oci://rabbitmq-helmoci.packages.broadcom.com/tanzu-rabbitmq-operators/tanzu-rabbitmq-operators

# 1. Podman machine (rootful, 4 CPUs / 8 GiB) + kind (K8s 1.34 -- kind's default 1.37 is not supported by TDF)
podman machine inspect tdf >/dev/null 2>&1 || podman machine init tdf --cpus 4 --memory 8192 --rootful
podman machine list --format '{{.Name}} {{.Running}}' | grep -q '^tdf\*\? true' || podman machine start tdf
export CONTAINER_CONNECTION=tdf-root
# The catalog's stream-app images are amd64-only and crash under QEMU; Fedora CoreOS ships Rosetta disabled behind a marker file
podman machine ssh tdf 'test -e /etc/containers/enable-rosetta || sudo touch /etc/containers/enable-rosetta; sudo systemctl restart rosetta-activation.service'
kind get clusters | grep -qx "$CLUSTER" || kind create cluster --name "$CLUSTER" --image kindest/node:v1.34.11 --kubeconfig "$KUBECONFIG"
kind export kubeconfig --name "$CLUSTER" --kubeconfig "$KUBECONFIG"

# 2. Registry login for Helm (token passed on stdin, not argv) and cert-manager (needed by the RabbitMQ operators)
printf %s "$REGISTRY_PASSWORD" | helm registry login tanzu-dataflow.packages.broadcom.com -u "$REGISTRY_USERNAME" --password-stdin
printf %s "$REGISTRY_PASSWORD" | helm registry login rabbitmq-helmoci.packages.broadcom.com -u "$REGISTRY_USERNAME" --password-stdin
kubectl apply -f https://github.com/cert-manager/cert-manager/releases/download/v1.19.1/cert-manager.yaml
kubectl -n cert-manager rollout status deploy --timeout=300s

# 3. RabbitMQ operators
kubectl create ns rabbitmq-system --dry-run=client -o yaml | kubectl apply -f -
kubectl -n rabbitmq-system create secret docker-registry tanzu-rabbitmq-registry-secret --docker-server=rabbitmq-helmoci.packages.broadcom.com \
  --docker-username="$REGISTRY_USERNAME" --docker-password="$REGISTRY_PASSWORD" --dry-run=client -o yaml | kubectl apply -f -
helm upgrade --install tanzu-rabbitmq "$MQ_CHART" --version 4.4.1 -n rabbitmq-system --wait

# 4. Namespace, registry secrets, external Postgres
kubectl create ns $NS --dry-run=client -o yaml | kubectl apply -f -
for s in tanzu-dataflow-registry-secret tanzu-rabbitmq-registry-secret; do
  kubectl -n $NS create secret docker-registry $s --docker-server=packages.broadcom.com \
    --docker-username="$REGISTRY_USERNAME" --docker-password="$REGISTRY_PASSWORD" --dry-run=client -o yaml | kubectl apply -f -
done
if ! kubectl -n $NS get secret tdf-postgres >/dev/null 2>&1; then
  PW=$(openssl rand -hex 16)
  sed "s/__DB_PASSWORD__/$PW/" postgres.yaml | kubectl apply -f -
  for p in server:dataflow skipper:skipper; do
    kubectl -n $NS create secret generic tdf-${p%%:*}-db --from-literal=username=tdf --from-literal=password="$PW" \
      --from-literal=jdbc-url="jdbc:postgresql://tdf-postgres.$NS.svc.cluster.local:5432/${p##*:}"
  done
fi
kubectl -n $NS rollout status statefulset/tdf-postgres --timeout=180s

# 5. Tanzu Data Flow
helm upgrade --install dataflow-release "$TDF_CHART" --version 2.2.2 -n $NS -f values.yaml --wait --timeout 15m
echo "Done. Dashboard: kubectl -n $NS port-forward svc/dataflow-release-server 9393:8080  ->  http://localhost:9393/dashboard"
