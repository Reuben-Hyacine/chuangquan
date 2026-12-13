function envVersion(): 'develop' | 'trial' | 'release' {
  try {
    return wx.getAccountInfoSync().miniProgram.envVersion || 'release'
  } catch {
    return 'release'
  }
}

function savedDevBase(): string {
  try {
    return (wx.getStorageSync('chuangquan.devBaseUrl') as string) || ''
  } catch {
    return ''
  }
}

// 开发者工具里自动连本地后端；体验版/正式版仍然走云托管。
const debugging = envVersion() === 'develop'

// 真机调试时 127.0.0.1 指向手机自己，需要在开发者工具 Console 里执行
// wx.setStorageSync('chuangquan.devBaseUrl', 'http://<电脑局域网IP>:8080') 再编译。
export const config: { mode: 'dev' | 'cloud'; devBaseUrl: string; cloudEnvId: string; cloudService: string } = {
  "mode": debugging ? "dev" : "cloud",
  "devBaseUrl": savedDevBase() || "http://127.0.0.1:8080",
  "cloudEnvId": "prod-d7gm5unsr8e3db72e",
  "cloudService": "app-api"
}
