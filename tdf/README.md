# Tanzu Data Flow 2.2.2 on Podman + kind (local)

`./tdf/install.sh` builds a local cluster: Podman machine (4 CPU / 8 GiB) -> kind (K8s v1.34) -> cert-manager -> Tanzu RabbitMQ operators -> Postgres -> Tanzu Data Flow.
Needs `podman`, `kind`, `helm`, `kubectl`, and `REGISTRY_USERNAME` / `REGISTRY_PASSWORD` (Broadcom registry token) in the environment. Kubeconfig goes to `scripts/out/kubeconfig-tdf` (gitignored).

Deviations from the vendor quick start (all needed on an Apple-silicon laptop):
- **External Postgres** (`postgres.yaml`): the Tanzu PostgreSQL operator image is amd64-only and crashes under emulation.
- **RabbitMQ `command: ["rabbitmq-server"]`** (`values.yaml`): the image entrypoint requires env vars and a writable `conf.d` that the operator does not provide.
- **Reduced resource presets**: the defaults do not fit 4 CPUs.
- **Rosetta**: the app catalog's stream apps are amd64-only and crash under the VM's default QEMU emulation. Creating `/etc/containers/enable-rosetta` in the machine and restarting `rosetta-activation.service` switches amd64 execution to Rosetta (survives restarts; verified with a `http | splitter | log` stream).
- **kind node image v1.34.11**: kind's default Kubernetes is newer than TDF supports.

Dashboard: `kubectl -n dataflow port-forward svc/dataflow-release-server 9393:8080`, then http://localhost:9393/dashboard.
Note: `install.sh` was reconstructed from the manual steps and has not been re-run end to end.

## Reaching the TDF broker from the host
Port 5672 on the laptop may already be taken by a local RabbitMQ, so forward the TDF broker to **5673**:
`kubectl -n dataflow port-forward svc/dataflow-mq 5673:5672 15673:15672` (AMQP / management). Credentials are in secret `dataflow-mq-default-user`.
Pods reach LM Studio on the laptop at `http://host.containers.internal:1234/v1`.

## The adoption assessment pipeline
`./tdf/deploy-pipeline.sh` builds `adoption-assessor` (arm64 image from `adoption-assessor/Dockerfile`), loads it into kind and deploys two streams:

- `assess` = `:adoption-requests > adoption-assessor > :adoption-assessments` (the backend publishes the first destination and consumes the second)
- `audit` = `:adoption-assessments > filter --expression=#jsonPath(payload,'$.concern')=='HIGH' | log`

Facts verified on the cluster: TDF names the consumer group after the stream (queue `adoption-requests.assess`), binds a processor's channels as `input`/`output` (hence `spring.cloud.stream.function.bindings` in the assessor), injects the broker as `SPRING_RABBITMQ_*` env vars, and accepts a custom Docker app registered with no metadata URI. Rebuilds need a new image tag because the pull policy is `IfNotPresent`.

## Running the stack with the pipeline
`./scripts/local.sh start --mock-llm --tdf` (or `ci --mock-llm --tdf`) additionally: port-forwards the Data Flow server (9393) and the broker (5673), redeploys the two streams with `deploy-pipeline.sh --reuse-image` (pointing the assessor at the mock LLM, or LM Studio when `--mock-llm` is left out), waits until they are `deployed`, and starts the backend with the broker settings and the result consumer on. `--tdf` implies `--config-server` and turns the `adoption-assessment` flag on in the throwaway config repo (`config-repo/` keeps it off). The Cypress spec `z-adoption-assessment.cy.js` only runs in this mode. Build the image once first with `./tdf/deploy-pipeline.sh`.

If the cluster stops answering after a laptop sleep or restart: `podman machine start tdf`, `podman start tdf-control-plane` (with `CONTAINER_CONNECTION=tdf-root`), then `kind export kubeconfig --name tdf --kubeconfig scripts/out/kubeconfig-tdf`.
