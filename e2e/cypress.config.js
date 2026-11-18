const { defineConfig } = require('cypress')

// Two ways to run the suite:
//   default            UI on :3000 + backend form login (alice / test)        -> scripts/local.sh start
//   CYPRESS_gateway=true   everything through the local API Gateway on :8889,
//                          SSO login on the Local Authorization Server (user / password)
//                                                                              -> scripts/local.sh start --gateway
// Other overrides (CYPRESS_ prefix): CYPRESS_BASE_URL, CYPRESS_username, CYPRESS_password,
// CYPRESS_backendUrl (plain mode login), CYPRESS_chatTimeout (ms to wait for an LLM reply; slow local reasoning models need e.g. 600000).
module.exports = defineConfig({
  chromeWebSecurity: false,
  e2e: {
    baseUrl: 'http://localhost:3000',
    testIsolation: false,
    setupNodeEvents(on, config) {
      const gateway = String(config.env.gateway) === 'true'
      config.env.gateway = gateway
      config.env.username = config.env.username || (gateway ? 'user' : 'alice')
      config.env.password = config.env.password || (gateway ? 'password' : 'test')
      config.env.authServer = config.env.authServer || 'http://localhost:9000'
      config.env.backendUrl = config.env.backendUrl || 'http://localhost:8080'
      config.env.chatTimeout = Number(config.env.chatTimeout || 30000)
      if (gateway && !process.env.CYPRESS_BASE_URL) {
        config.baseUrl = 'http://localhost:8889'
      }
      require('./cypress/plugins/index.js')(on, config)
      return config // must return the config, otherwise the changes above are discarded
    },
  },
})
