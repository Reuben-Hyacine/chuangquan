type HttpMethod = 'GET' | 'POST' | 'PUT' | 'DELETE'
interface WechatIssue { errMsg: string }
interface WechatResponse { data: unknown; statusCode: number }
interface RequestOptions {
  method: HttpMethod
  data?: object
  header: Record<string, string>
  success(value: WechatResponse): void
  fail(error: WechatIssue): void
}
interface MiniEvent<T = Record<string, string>, D = { value: string }> {
  currentTarget: { dataset: T }
  detail: D
}

declare function App(options: object): void
declare function Page<State, Methods>(options: { data: State } & Methods &
  ThisType<Methods & { data: State; setData(value: Partial<State>): void }>): void

declare const wx: {
  cloud: {
    init(config: { env: string }): void
    callContainer(options: RequestOptions & { config: { env: string }; path: string }): void
    uploadFile(options: {
      cloudPath: string
      filePath: string
      config: { env: string }
      success(value: { fileID: string; statusCode?: number }): void
      fail(error: WechatIssue): void
    }): void
  }
  request(options: RequestOptions & { url: string }): void
  uploadFile(options: {
    url: string
    filePath: string
    name: string
    header?: Record<string, string>
    success(value: WechatResponse): void
    fail(error: WechatIssue): void
  }): void
  chooseMedia(options: {
    count: number
    mediaType: string[]
    sourceType: string[]
    sizeType: string[]
    success(value: { tempFiles: Array<{ tempFilePath: string; size: number }> }): void
    fail(error: WechatIssue): void
  }): void
  compressImage(options: {
    src: string
    quality?: number
    compressedWidth?: number
    success(value: { tempFilePath: string }): void
    fail(error: WechatIssue): void
  }): void
  getFileSystemManager(): {
    getFileInfo(options: {
      filePath: string
      success(value: { size: number }): void
      fail(error: WechatIssue): void
    }): void
  }
  getLocation(options: {
    type: string
    isHighAccuracy: boolean
    success(value: { latitude: number; longitude: number; accuracy?: number }): void
    fail(error: WechatIssue): void
  }): void
  getAccountInfoSync(): { miniProgram: { envVersion: 'develop' | 'trial' | 'release' } }
  getStorageSync(key: string): unknown
  setStorageSync(key: string, value: string): void
  removeStorageSync(key: string): void
  navigateTo(options: { url: string }): void
  navigateBack(options?: { delta: number }): void
  switchTab(options: { url: string }): void
  setNavigationBarTitle(options: { title: string }): void
  showToast(options: { title: string; icon?: 'success' | 'none' }): void
  showModal(options: {
    title: string
    content: string
    confirmText?: string
    showCancel?: boolean
    success?(value: { confirm: boolean }): void
    complete?(value: { confirm?: boolean }): void
  }): void
  openSetting(options: object): void
  previewImage(options: { current?: string; urls: string[] }): void
  setClipboardData(options: { data: string }): void
  stopPullDownRefresh(): void
}
