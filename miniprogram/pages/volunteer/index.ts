import { api, mediaUrl, upload, useMember, activeMember } from '../../shared/api'
import { errorText, toast, volunteerStates, verifyStates, verifyMethods } from '../../shared/presentation'
import { Volunteer, VolunteerMembers, Me } from '../../shared/types'
import { config } from '../../config'

type MemberView = Volunteer & {
  statusLabel: string
  verifyLabel: string
  verifyHint: string
  verified: boolean
  avatarUrl?: string
  initial: string
}

const relations = ['本人', '子女', '父母', '配偶', '其他']
const memberLimit = 5

Page({
  data: {
    members: [] as MemberView[],
    volunteer: null as MemberView | null,
    limit: memberLimit,
    relations,
    relationIndex: 0,
    adding: false,
    editing: false,
    name: '',
    community: '',
    idCard: '',
    loading: true,
    busy: false,
    demoVerify: config.mode === 'dev',
    error: '',
  },
  onShow() { this.load() },
  onPullDownRefresh() { this.load().finally(() => wx.stopPullDownRefresh()) },
  async load() {
    this.setData({ loading: true, error: '' })
    try {
      const payload = await api<VolunteerMembers>('/volunteers')
      const me = config.mode === 'dev' ? null : await api<Me>('/me').catch(() => null)
      const members: MemberView[] = []
      for (const item of payload.members) {
        const verified = item.verifyStatus === 'VERIFIED'
        members.push({
          ...item,
          statusLabel: volunteerStates[item.status],
          verifyLabel: verifyStates[item.verifyStatus || 'UNVERIFIED'],
          verifyHint: verified ? (verifyMethods[item.verifyMethod || 'DEMO'] || '已实名') : '待完成实名核身',
          verified,
          initial: item.realName.slice(0, 1),
          avatarUrl: item.avatarFileId ? await mediaUrl(item.avatarFileId).catch(() => '') : '',
        })
      }
      const wanted = Number(payload.activeId) || activeMember()
      const current = members.find(item => item.id === wanted) || members[0] || null
      if (current) useMember(Number(current.id))
      else useMember(undefined)
      this.setData({
        members,
        limit: payload.limit || memberLimit,
        volunteer: current,
        name: current ? current.realName : this.data.name,
        community: current ? current.community : this.data.community,
        idCard: '',
        adding: false,
        editing: false,
        demoVerify: config.mode === 'dev' || me?.phoneBindingMode === 'DEMO',
      })
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ loading: false }) }
  },
  select(event: MiniEvent<{ id: string }>) {
    const id = Number(event.currentTarget.dataset.id)
    if (!id || id === Number(this.data.volunteer?.id)) return
    useMember(id)
    this.setData({ volunteer: null })
    this.load()
  },
  startAdd() {
    if (this.data.members.length >= this.data.limit) {
      toast(`每个账号最多登记 ${this.data.limit} 名志愿者`)
      return
    }
    this.setData({ adding: true, editing: false, name: '', community: '', idCard: '', relationIndex: 0, error: '' })
  },
  startEdit() {
    this.setData({ editing: true, adding: false, error: '' })
  },
  cancel() { this.setData({ adding: false, editing: false, error: '' }) },
  name(event: MiniEvent) { this.setData({ name: event.detail.value }) },
  community(event: MiniEvent) { this.setData({ community: event.detail.value }) },
  idCard(event: MiniEvent) { this.setData({ idCard: event.detail.value }) },
  relation(event: MiniEvent<{ value: string }>) { this.setData({ relationIndex: Number(event.detail.value) }) },
  async submit() {
    if (this.data.busy) return
    const realName = this.data.name.trim()
    const community = this.data.community.trim()
    const idCard = this.data.idCard.trim().toUpperCase()
    if (!realName || !community) { toast('请填写姓名和所属社区'); return }
    if (!/^\d{17}[\dX]$/.test(idCard)) { toast('请填写 18 位身份证号'); return }
    this.setData({ busy: true, error: '' })
    try {
      const created = await api<Volunteer>('/volunteers', 'POST', {
        realName, community, idCard, relation: relations[this.data.relationIndex],
      })
      useMember(Number(created.id))
      wx.showToast({ title: '已提交审核', icon: 'success' })
      await this.load()
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ busy: false }) }
  },
  async save() {
    const volunteer = this.data.volunteer
    if (!volunteer || this.data.busy) return
    const community = this.data.community.trim()
    if (!community) { toast('请填写所属社区'); return }
    this.setData({ busy: true, error: '' })
    try {
      await api(`/volunteers/${volunteer.id}`, 'PUT', { community })
      wx.showToast({ title: '资料已更新', icon: 'success' })
      await this.load()
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ busy: false }) }
  },
  async pickAvatar() {
    const volunteer = this.data.volunteer
    if (!volunteer || this.data.busy) return
    const file = await new Promise<string | null>(resolve => {
      wx.chooseMedia({
        count: 1,
        mediaType: ['image'],
        sourceType: ['album', 'camera'],
        sizeType: ['compressed'],
        success: response => resolve(response.tempFiles[0]?.tempFilePath || null),
        fail: () => resolve(null),
      })
    })
    if (!file) return
    this.setData({ busy: true, error: '' })
    try {
      const fileId = await upload(file)
      await api(`/volunteers/${volunteer.id}`, 'PUT', { avatarFileId: fileId })
      wx.showToast({ title: '头像已更新', icon: 'success' })
      await this.load()
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ busy: false }) }
  },
  async startVerify() {
    const volunteer = this.data.volunteer
    if (!volunteer || this.data.busy) return
    const method = this.data.demoVerify ? 'DEMO' : 'FACE'
    this.setData({ busy: true, error: '' })
    try {
      await api(`/volunteers/${volunteer.id}/verify`, 'POST', { method })
      wx.showToast({ title: '实名完成', icon: 'success' })
      await this.load()
    } catch (error) {
      const text = errorText(error)
      wx.showModal({
        title: '实名核身',
        content: /501|接通|接入/.test(text) ? '正式环境需先开通人脸核身（腾讯云慧眼/微信人脸核身），当前仅体验版支持演示实名。' : text,
        showCancel: false,
      })
      this.setData({ error: '' })
    } finally { this.setData({ busy: false }) }
  },
  activities() { wx.switchTab({ url: '/pages/activities/index' }) },
})
