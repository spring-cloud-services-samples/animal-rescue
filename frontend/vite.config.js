import {defineConfig} from 'vite';
import react from '@vitejs/plugin-react';

// Vite only serves the app at /rescue/ (404 for /rescue), but the gateway routes, the "/" redirect and the sign in/out
// redirects all use /rescue (the Staticfile server in production accepts both). Redirect so local dev behaves the same.
const redirectToTrailingSlash = {
  name: 'redirect-rescue-trailing-slash',
  configureServer(server) {
    server.middlewares.use((req, res, next) => {
      if (req.url === '/rescue' || req.url.startsWith('/rescue?')) {
        res.statusCode = 302;
        res.setHeader('Location', req.url.replace('/rescue', '/rescue/'));
        res.end();
        return;
      }
      next();
    });
  },
};

// The app is served under /rescue (see gateway/api-route-config.json) and builds into ./build,
// which is what manifest.yml / the Staticfile buildpack deploys.
export default defineConfig({
  base: '/rescue/',
  plugins: [react(), redirectToTrailingSlash],
  build: {
    outDir: 'build',
    emptyOutDir: true,
    assetsDir: 'static',
  },
  server: {
    host: true, // listen on IPv4 and IPv6 like CRA did: the gateway, wait-on and Cypress reach it via localhost
    port: 3000,
    strictPort: true,
    // Used when running without the API gateway (scripts/local.sh start): the backend serves form login and the API.
    proxy: {
      '^/(animals|features|whoami|login|logout)': 'http://localhost:8080',
      '^/me($|\\?)': 'http://localhost:8080',
    },
  },
});
