import { config } from '../config'
import { Me, Persona } from './types'

const prefix = '/api/app/v1'
const personaKey = 'chuangquan.devAccount'
const memberKey = 'chuangquan.activeMember'
let login: Promise<Me> | undefined

interface Envelope<T> {
  code: number
  msg?: string
  data: T
}

class ApiFailure extends Error {
  constructor(readonly status: number, message: string) {
    super(message)
  }
}

/**
 * 本地开发体验账号：
 * - resident：你的主账号（居民 → 志愿者登记 → 审核通过后就是志愿者）
 * - fresh：一个全新的未登记居民账号，用来演示“还没成为志愿者”的居民视角
 * - volunteer：预置的演示志愿者账号（陈小禾）
 */
export function persona(): Persona {
  const value = wx.getStorageSync(personaKey)
  return value === 'fresh' || value === 'volunteer' ? value : 'resident'
}

export function usePersona(value: Persona) {
  if (config.mode === 'dev' && value !== persona()) {
    wx.setStorageSync(personaKey, value)
    wx.removeStorageSync(memberKey)
    login = undefined
  }
}

/** 当前选中的家庭成员（志愿者成员 id）；未选择时后端按“本人优先”兜底。 */
export function activeMember(): number | undefined {
  const stored = Number(wx.getStorageSync(memberKey))
  return Number.isFinite(stored) && stored > 0 ? stored : undefined
}

export function useMember(id?: number) {
  if (id && id > 0) wx.setStorageSync(memberKey, String(id))
  else wx.removeStorageSync(memberKey)
}

function unpack<T>(response: WechatResponse): T {
  let body: Envelope<T>
  try {
    body = (typeof response.data === 'string' ? JSON.parse(response.data) : response.data) as Envelope<T>
  } catch {
    throw new Error('服务响应需要重试')
  }
  if (response.statusCode >= 400 || body?.code !== 0) {
    throw new ApiFailure(response.statusCode, body?.msg || '服务响应需要重试')
  }
  return body.data
}

function send<T>(path: string, method: HttpMethod = 'GET', data?: object, key?: string): Promise<T> {
  return new Promise((resolve, reject) => {
    const header: Record<string, string> = { 'content-type': 'application/json' }
    if (key) header['Idempotency-Key'] = key
    const member = activeMember()
    if (member) header['X-Member'] = String(member)
    const options: RequestOptions = {
      method,
      data,
      header,
      success(response) {
        try { resolve(unpack<T>(response)) } catch (error) { reject(error) }
      },
      fail() { reject(new Error('请检查网络连接，然后重试')) },
    }
    if (config.mode === 'cloud') {
      if (!config.cloudEnvId) {
        reject(new Error('请先配置微信云环境'))
        return
      }
      header['X-WX-SERVICE'] = config.cloudService
      wx.cloud.callContainer({ ...options, config: { env: config.cloudEnvId }, path: prefix + path })
    } else {
      header['X-Dev-User'] = persona()
      wx.request({ ...options, url: config.devBaseUrl + prefix + path })
    }
  })
}

export function ensureSession() {
  if (!login) {
    const pending = send<Me>('/auth/login', 'POST', {})
    login = pending
    pending.catch(() => { if (login === pending) login = undefined })
  }
  return login
}

export async function api<T>(path: string, method: HttpMethod = 'GET', data?: object, key?: string) {
  await ensureSession()
  return send<T>(path, method, data, key)
}

type StoredUpload = { fileId: string }
type CloudUploadTicket = { ticket: string; cloudPath: string }
type PendingCloudUpload = { ticket: string; cloudFileId: string }
const pendingCloudUploads = new Map<string, PendingCloudUpload>()

function uploadToCloud(cloudPath: string, filePath: string) {
  return new Promise<string>((resolve, reject) => {
    const retryMessage = '图片上传中断，请恢复网络后重试'
    wx.cloud.uploadFile({
      cloudPath,
      filePath,
      config: { env: config.cloudEnvId },
      success(response) {
        if (response.fileID) resolve(response.fileID)
        else reject(new Error(retryMessage))
      },
      fail() { reject(new Error(retryMessage)) },
    })
  })
}

async function cloudUpload(filePath: string): Promise<string> {
  let pending = pendingCloudUploads.get(filePath)
  if (!pending) {
    const grant = await send<CloudUploadTicket>('/media/ticket', 'POST', {})
    const cloudFileId = await uploadToCloud(grant.cloudPath, filePath)
    pending = { ticket: grant.ticket, cloudFileId }
    pendingCloudUploads.set(filePath, pending)
  }
  const { ticket, cloudFileId } = pending
  try {
    const { fileId } = await send<StoredUpload>('/media/complete', 'POST', { ticket, cloudFileId })
    pendingCloudUploads.delete(filePath)
    return fileId
  } catch (error) {
    if (error instanceof ApiFailure && error.status >= 400 && error.status < 500
      && error.status !== 408 && error.status !== 429) {
      pendingCloudUploads.delete(filePath)
    }
    throw error
  }
}

export async function upload(filePath: string): Promise<string> {
  await ensureSession()
  const prepared = await shrinkIfNeeded(filePath)
  if (config.mode === 'cloud') return cloudUpload(prepared)
  return new Promise((resolve, reject) => {
    wx.uploadFile({
      url: config.devBaseUrl + prefix + '/media/upload',
      filePath: prepared,
      name: 'file',
      header: { 'X-Dev-User': persona() },
      success(response) {
        try { resolve(unpack<StoredUpload>(response).fileId) } catch (error) { reject(error) }
      },
      fail() { reject(new Error('图片上传中断，请恢复网络后重试')) },
    })
  })
}

function fileSize(filePath: string): Promise<number> {
  return new Promise(resolve => {
    wx.getFileSystemManager().getFileInfo({
      filePath,
      success: value => resolve(value.size),
      fail: () => resolve(0),
    })
  })
}

function shrink(filePath: string): Promise<string> {
  return new Promise(resolve => {
    wx.compressImage({
      src: filePath,
      quality: 72,
      success: value => resolve(value.tempFilePath),
      fail: () => resolve(filePath),
    })
  })
}

const compressLimit = 900 * 1024

async function shrinkIfNeeded(filePath: string): Promise<string> {
  return (await fileSize(filePath)) > compressLimit ? shrink(filePath) : filePath
}

/** 头像等单图选择：不压缩、无尺寸限制，交给上传前统一处理。 */
export function pickImage(source: 'album' | 'camera' = 'album'): Promise<string | null> {
  return new Promise(resolve => {
    wx.chooseMedia({
      count: 1,
      mediaType: ['image'],
      sourceType: [source],
      sizeType: ['original'],
      success: value => resolve(value.tempFiles[0]?.tempFilePath || null),
      fail: () => resolve(null),
    })
  })
}

export async function mediaUrl(fileId: string): Promise<string> {
  const { url } = await api<{ url: string }>('/media/url?fileId=' + encodeURIComponent(fileId))
  return config.mode === 'dev' && url.startsWith('/') ? config.devBaseUrl + url : url
}

export function requestKey(prefixValue: string) {
  return prefixValue + '-' + Date.now() + '-' + Math.random().toString(36).slice(2)
}
