# Animal Rescue frontend

React 18 + [Vite](https://vite.dev/) single-page app, served under `/rescue`.

| Command | What it does |
|---|---|
| `npm start` | Vite dev server on :3000 (waits for the backend on :8080) |
| `npm run build` | Production build into `build/` with `VITE_BACKEND_BASE_URI=/api` |
| `npm run lint` | ESLint (`src`, `.js`/`.jsx`) |

Normally you don't run these directly: `./mvnw package` builds it, and `./scripts/local.sh start [--gateway]` runs it.

## Configuration (Vite env vars)

| Variable | Default | Purpose |
|---|---|---|
| `VITE_BACKEND_BASE_URI` | `` (same origin) | Prefix for backend API calls; `/api` when behind the gateway |
| `VITE_CHAT_SERVER_URI` | `/chat` | Chat endpoint; `local.sh` points it at `http://localhost:8081/chat` without the gateway |
| `VITE_LOGIN_URI` / `VITE_LOGOUT_URI` | `/rescue/login` / `/scg-logout?redirect=/rescue` | Sign in/out links; `npm start` defaults them to the backend's form login |

Without the gateway, `vite.config.js` proxies `/animals`, `/whoami`, `/login` and `/logout` to the backend on :8080.
