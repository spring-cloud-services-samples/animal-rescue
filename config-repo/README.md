# Config repository

Configuration and feature flags for the sample, in the layout Tanzu Application Configuration expects
(this is what a Git repository bound to the service looks like on Tanzu Platform):

| File | Purpose |
|---|---|
| `animal-rescue-backend.yml` | properties for the backend |
| `animal-rescue-backend.flags.yaml` | feature flags for the backend (`chat-enabled`) |
| `animal-rescue-chat-server.flags.yaml` | feature flags for the chat server (`adoption-tools-enabled`) |

Locally, `./scripts/local.sh start --config-server` serves this folder with the Tanzu Config Server. The server only serves
feature flags from a Git repository, so the script copies this folder into a throwaway Git repo under `scripts/out/` and
commits it. After editing a file here run `./scripts/local.sh config-sync`; flags are picked up within the poll interval
(10 seconds), properties after `POST /actuator/refresh`.

## Defaults when there is no flag value
`adoption-tools-enabled` (chat server) falls back to the property `animal-rescue.adoption-tools-default`, which is **false** unless set, so the tools that
change data and expose adopter details fail closed when the config server is missing or down. `scripts/local.sh` sets it to true
(`ANIMAL_RESCUE_ADOPTION_TOOLS_DEFAULT`) for local runs without `--config-server`. A deployment without Application Configuration that wants
adoption via chat has to set it explicitly, e.g. in `manifest.yml`.
