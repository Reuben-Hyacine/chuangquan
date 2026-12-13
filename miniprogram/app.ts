import { config } from './config'

App({
  onLaunch() {
    if (config.mode === 'cloud' && config.cloudEnvId) {
      wx.cloud.init({ env: config.cloudEnvId })
    }
  },
})
