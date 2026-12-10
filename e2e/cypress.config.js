const { defineConfig } = require('cypress')
const { execFileSync } = require('node:child_process')
const fs = require('node:fs')
const path = require('node:path')

// Two ways to run the suite:
//   default            UI on :3000 + backend form login (alice / test)        -> scripts/local.sh start
//   CYPRESS_gateway=true   everything through the local API Gateway on :8889,
//                          SSO login on the Local Authorization Server (user / password)
//                                                                              -> scripts/local.sh start --gateway
// Other overrides (CYPRESS_ prefix): CYPRESS_BASE_URL, CYPRESS_username, CYPRESS_password,
// CYPRESS_configServer / CYPRESS_configRepo (set by local.sh --config-server),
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
      on('task', {
        // Sets defaultVariant of a flag in the throwaway config repo and commits it: Application Configuration picks it up
        setFlag({file, flag, variant}) {
          const repo = config.env.configRepo
          if (!repo) throw new Error('CYPRESS_configRepo is not set: start the stack with ./scripts/local.sh ... --config-server')
          const target = path.join(repo, file)
          const yaml = fs.readFileSync(target, 'utf8')
          const flagBlock = new RegExp(`(\\n  ${flag}:[\\s\\S]*?defaultVariant: )"[a-z]+"`)
          if (!flagBlock.test(yaml)) throw new Error(`flag ${flag} not found in ${file}`)
          fs.writeFileSync(target, yaml.replace(flagBlock, `$1"${variant}"`))
          const git = (...args) => execFileSync('git', ['-c', 'user.name=e2e', '-c', 'user.email=e2e@localhost', ...args], {cwd: repo})
          git('add', '-A')
          git('commit', '-q', '--allow-empty', '-m', `e2e: ${flag} -> ${variant}`)
          return null
        },
      })
      require('./cypress/plugins/index.js')(on, config)
      return config // must return the config, otherwise the changes above are discarded
    },
  },
})
