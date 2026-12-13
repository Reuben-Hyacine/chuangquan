import { config } from '../../config'
import { api, requestKey, upload } from '../../shared/api'
import { activityView, choosePhotos, errorText, location, Photo, toast } from '../../shared/presentation'
import { Activity, CheckIns, CheckType, Coordinates, Me } from '../../shared/types'

type ActivityView = ReturnType<typeof activityView>

Page({
  data: {
    id: '',
    activity: null as ActivityView | null,
    me: null as Me | null,
    photo: null as Photo | null,
    coords: null as Coordinates | null,
    dev: config.mode === 'dev',
    loading: false,
    locating: false,
    busy: false,
    preparingPhoto: false,
    error: '',
    key: '',
    minutes: 0,
  },
  onLoad(options: { id?: string }) { this.setData({ id: options.id || '', key: requestKey('checkin') }) },
  onShow() { this.load() },
  async load() {
    this.setData({ loading: true, error: '' })
    try {
      const [me, activities] = await Promise.all([api<Me>('/me'), api<Activity[]>('/activities')])
      const activity = activities.find(item => String(item.id) === this.data.id)
      if (!activity) throw new Error('请从活动列表选择服务项目')
      this.setData({ me, activity: activityView(activity) })
      if (activity.checkedOut) {
        const { records } = await api<CheckIns>('/checkins/me')
        const record = records.find(item => String(item.activityId) === this.data.id && item.type === 'OUT')
        this.setData({ minutes: record?.minutes || 0 })
      }
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ loading: false }) }
  },
  apply() { wx.navigateTo({ url: '/pages/volunteer/index' }) },
  async enroll() {
    if (this.data.busy) return
    this.setData({ busy: true, error: '' })
    try {
      await api('/activities/' + encodeURIComponent(this.data.id) + '/enroll', 'POST', {})
      wx.showToast({ title: '报名成功', icon: 'success' })
      await this.load()
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ busy: false }) }
  },
  async capture() {
    if (this.data.busy || this.data.preparingPhoto) return
    this.setData({ preparingPhoto: true })
    try {
      const [photo] = await choosePhotos(1, true)
      if (photo) this.setData({ photo })
    } catch (error) { toast(errorText(error)) }
    finally { this.setData({ preparingPhoto: false }) }
  },
  preview() {
    if (this.data.photo) wx.previewImage({ urls: [this.data.photo.path] })
  },
  async locate() {
    if (this.data.locating) return
    this.setData({ locating: true })
    try { this.setData({ coords: await location(), error: '' }) }
    catch (error) { toast(errorText(error)) }
    finally { this.setData({ locating: false }) }
  },
  async check() {
    const { activity, busy, photo, coords, key } = this.data
    if (!activity || busy || this.data.preparingPhoto) return
    if (!photo || !coords) { toast('请先拍照并获取当前位置'); return }
    const type: CheckType = activity.checkedIn ? 'OUT' : 'IN'
    this.setData({ busy: true, error: '' })
    try {
      const fileId = photo.fileId || await upload(photo.path)
      this.setData({ photo: { ...photo, fileId } })
      await api('/checkins', 'POST', { activityId: activity.id, type, ...coords, fileId }, key)
      this.setData({ photo: null, coords: null, key: requestKey('checkin') })
      wx.showToast({ title: type === 'IN' ? '签到成功' : '签退成功', icon: 'success' })
      await this.load()
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ busy: false }) }
  },
})
