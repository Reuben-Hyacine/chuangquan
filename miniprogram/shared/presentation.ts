import { Activity, Category, Coordinates } from './types'

export const categories: Record<Category, string> = {
  ENVIRONMENT: '市容卫生',
  PARKING: '车辆停放',
  SAFETY: '安全隐患',
  OTHER: '其他',
}

export const reportStates: Record<string, string> = {
  SUBMITTED: '待受理', ACCEPTED: '处理中', REJECTED: '已退回', DONE: '已完成',
}

export const volunteerStates: Record<string, string> = {
  PENDING: '审核中', APPROVED: '已通过', REJECTED: '请补充资料',
}

export const verifyStates: Record<string, string> = {
  VERIFIED: '已实名', UNVERIFIED: '待实名',
}

export const verifyMethods: Record<string, string> = {
  DEMO: '演示免核身', ID_CARD: '身份证核验', FACE: '人脸核身',
}

export function showDate(value?: string) {
  if (!value) return ''
  const time = value.replace('T', ' ').slice(0, 16)
  return time.slice(5).replace('-', '/')
}

export function dateRange(startAt: string, endAt: string) {
  return showDate(startAt) + ' 至 ' + showDate(endAt)
}

export function activityView(activity: Activity) {
  return {
    ...activity,
    categoryLabel: categories[activity.type] || '志愿服务',
    timeLabel: dateRange(activity.startAt, activity.endAt),
    stateLabel: activity.checkedOut ? '服务完成' : activity.checkedIn ? '服务进行中'
      : activity.status === 'CLOSED' ? '活动已结束' : activity.enrolled ? '已报名' : '开放报名',
  }
}

export function errorText(error: unknown) {
  return error instanceof Error ? error.message : '请稍后重试'
}

export function toast(message: string) {
  wx.showToast({ title: message, icon: 'none' })
}

export function location(): Promise<Coordinates> {
  return new Promise((resolve, reject) => {
    wx.getLocation({
      type: 'gcj02',
      isHighAccuracy: true,
      success(value) {
        resolve({ lat: value.latitude, lng: value.longitude, accuracy: value.accuracy ?? 0 })
      },
      fail(issue) {
        if (/auth|permission|privacy/i.test(issue.errMsg)) {
          wx.showModal({
            title: '开启位置访问',
            content: '请在设置中开启位置权限，然后回到页面获取当前位置。',
            confirmText: '去设置',
            success(value) { if (value.confirm) wx.openSetting({}) },
          })
        }
        reject(new Error('请开启位置访问后重试'))
      },
    })
  })
}

export interface Photo {
  path: string
  fileId?: string
}

const photoLimit = 1024 * 1024
const compressionPresets = [
  { width: 1600, quality: 75 },
  { width: 1100, quality: 65 },
  { width: 800, quality: 55 },
]

function compressedPath(original: string, width: number, quality: number): Promise<string> {
  return new Promise((resolve, reject) => {
    wx.compressImage({
      src: original,
      compressedWidth: width,
      quality,
      success(value) { resolve(value.tempFilePath) },
      fail() { reject(new Error('请重新选择或拍摄照片')) },
    })
  })
}

function photoSize(filePath: string): Promise<number> {
  return new Promise((resolve, reject) => {
    wx.getFileSystemManager().getFileInfo({
      filePath,
      success(value) { resolve(value.size) },
      fail() { reject(new Error('请重新选择或拍摄照片')) },
    })
  })
}

async function preparePhoto(file: { tempFilePath: string; size: number }): Promise<Photo> {
  if (file.size <= photoLimit) return { path: file.tempFilePath }
  for (const { width, quality } of compressionPresets) {
    const path = await compressedPath(file.tempFilePath, width, quality)
    if (await photoSize(path) <= photoLimit) return { path }
  }
  throw new Error('请选择 1 MB 以内的照片')
}

export function choosePhotos(count: number, cameraOnly = false): Promise<Photo[]> {
  return new Promise((resolve, reject) => {
    wx.chooseMedia({
      count,
      mediaType: ['image'],
      sourceType: cameraOnly ? ['camera'] : ['camera', 'album'],
      sizeType: ['compressed'],
      success(value) {
        Promise.all(value.tempFiles.map(preparePhoto)).then(resolve, reject)
      },
      fail(issue) {
        if (/cancel/i.test(issue.errMsg)) resolve([])
        else {
          if (/auth|permission|privacy/i.test(issue.errMsg)) {
            wx.showModal({
              title: '开启照片访问',
              content: '请在设置中开启相机或相册权限，然后返回选择照片。',
              confirmText: '去设置',
              success(value) { if (value.confirm) wx.openSetting({}) },
            })
          }
          reject(new Error('请检查媒体权限后重试'))
        }
      },
    })
  })
}
