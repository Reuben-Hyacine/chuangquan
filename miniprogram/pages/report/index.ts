import { api, requestKey, upload } from '../../shared/api'
import { categories, choosePhotos, errorText, location, Photo, toast } from '../../shared/presentation'
import { Category, Coordinates, Me, Report } from '../../shared/types'

const categoryOptions = Object.entries(categories).map(([value, label]) => ({ value: value as Category, label }))

Page({
  data: {
    categories: categoryOptions,
    selected: 0,
    description: '',
    address: '',
    coords: null as Coordinates | null,
    locationLabel: '',
    photos: [] as Photo[],
    me: null as Me | null,
    phone: '',
    busy: false,
    locating: false,
    binding: false,
    preparingPhotos: false,
    submitted: false,
    reportNumber: '',
    key: '',
    error: '',
    submitLabel: '提交上报',
  },

  onLoad() {
    this.setData({ key: requestKey('report') })
    this.load()
  },

  async load() {
    try { this.setData({ me: await api<Me>('/me'), error: '' }) }
    catch (error) { this.setData({ error: errorText(error) }) }
  },

  category(event: MiniEvent) { this.setData({ selected: Number(event.detail.value) }) },
  description(event: MiniEvent) { this.setData({ description: event.detail.value }) },
  address(event: MiniEvent) { this.setData({ address: event.detail.value }) },
  phone(event: MiniEvent) { this.setData({ phone: event.detail.value }) },

  async useLocation() {
    if (this.data.locating) return
    this.setData({ locating: true })
    try {
      const coords = await location()
      this.setData({ coords, locationLabel: coords.lat.toFixed(5) + '，' + coords.lng.toFixed(5), error: '' })
    } catch (error) { toast(errorText(error)) }
    finally { this.setData({ locating: false }) }
  },

  async photos() {
    const remaining = 9 - this.data.photos.length
    if (remaining < 1 || this.data.busy || this.data.preparingPhotos) return
    this.setData({ preparingPhotos: true })
    try {
      const selected = await choosePhotos(remaining)
      this.setData({ photos: [...this.data.photos, ...selected] })
    } catch (error) { toast(errorText(error)) }
    finally { this.setData({ preparingPhotos: false }) }
  },

  remove(event: MiniEvent<{ index: number }>) {
    if (this.data.busy) return
    const index = event.currentTarget.dataset.index
    this.setData({ photos: this.data.photos.filter((_, position) => position !== index) })
  },

  preview(event: MiniEvent<{ path: string }>) {
    wx.previewImage({ current: event.currentTarget.dataset.path, urls: this.data.photos.map(item => item.path) })
  },

  async bindManualPhone() {
    const phone = this.data.phone.trim()
    const demo = this.data.me?.phoneBindingMode === 'DEMO'
    const range = demo ? /^199000000(0[1-9]|[1-9]\d)$/ : /^1[3-9]\d{9}$/
    if (!range.test(phone)) {
      toast(demo ? '请填写 19900000001 至 19900000099' : '请输入 11 位测试手机号码')
      return
    }
    await this.bindPhone({ phone })
  },

  async bindWechatPhone(event: MiniEvent<object, { code?: string }>) {
    if (event.detail.code) await this.bindPhone({ code: event.detail.code })
    else toast('请完成微信手机号授权')
  },

  async bindPhone(body: { phone?: string; code?: string }) {
    if (this.data.binding) return
    this.setData({ binding: true, error: '' })
    try {
      await api('/me/phone', 'PUT', body)
      this.setData({ me: await api<Me>('/me') })
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ binding: false }) }
  },

  async submit() {
    if (this.data.busy || this.data.preparingPhotos) return
    const { me, coords, selected, key } = this.data
    const description = this.data.description.trim()
    const address = this.data.address.trim()
    if (!me?.phoneBound) { toast('请先绑定联系手机'); return }
    if (!description || !address || !coords || !this.data.photos.length) {
      toast('请补齐描述、照片及地点')
      return
    }
    this.setData({ busy: true, error: '', submitLabel: '正在提交' })
    try {
      const photos = this.data.photos.slice()
      for (const [index, photo] of photos.entries()) {
        if (!photo.fileId) {
          this.setData({ submitLabel: '上传照片 ' + (index + 1) + '/' + photos.length })
          photos[index] = { ...photo, fileId: await upload(photo.path) }
          this.setData({ photos: photos.slice() })
        }
      }
      this.setData({ submitLabel: '正在提交' })
      const report = await api<Report>('/reports', 'POST', {
        type: categoryOptions[selected].value,
        description,
        address,
        lat: coords.lat,
        lng: coords.lng,
        fileIds: photos.map(photo => photo.fileId),
      }, key)
      this.setData({ submitted: true, reportNumber: String(report.id) })
    } catch (error) {
      this.setData({ error: errorText(error), submitLabel: '重试提交' })
    } finally {
      this.setData({ busy: false })
    }
  },

  history() { wx.navigateTo({ url: '/pages/reports/index' }) },
  home() { wx.switchTab({ url: '/pages/home/index' }) },
})
