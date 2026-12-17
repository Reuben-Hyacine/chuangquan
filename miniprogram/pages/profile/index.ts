import { config } from '../../config'
import { api, mediaUrl, persona, usePersona } from '../../shared/api'
import { errorText, showDate, volunteerStates } from '../../shared/presentation'
import { CheckIns, Me, Persona, Volunteer, VolunteerMembers } from '../../shared/types'

type RecordView = CheckIns['records'][number] & { typeLabel: string; dateLabel: string }

Page({
  data: {
    dev: config.mode === 'dev',
    persona: 'resident' as Persona,
    me: null as Me | null,
    volunteer: null as Volunteer | null,
    member: null as (Volunteer & { avatarUrl?: string; initial?: string }) | null,
    memberCount: 0,
    volunteerLabel: '',
    totalMinutes: 0,
    records: [] as RecordView[],
    loading: false,
    error: '',
  },
  onShow() { this.load() },
  onPullDownRefresh() { this.load().finally(() => wx.stopPullDownRefresh()) },
  async load() {
    this.setData({ loading: true, error: '', persona: persona() })
    try {
      const [me, roster, volunteer, checkins] = await Promise.all([
        api<Me>('/me'), api<VolunteerMembers>('/volunteers').catch(() => null),
        api<Volunteer | null>('/volunteer/me'), api<CheckIns>('/checkins/me'),
      ])
      const current = roster?.members.find(item => item.id === roster.activeId) || null
      this.setData({
        me,
        volunteer,
        member: current ? { ...current, initial: current.realName.slice(0, 1) } : null,
        memberCount: roster?.members.length || 0,
        volunteerLabel: volunteer ? volunteerStates[volunteer.status] : '开放登记',
        totalMinutes: checkins.totalMinutes,
        records: checkins.records.map(item => ({
          ...item, typeLabel: item.type === 'IN' ? '签到' : '签退', dateLabel: showDate(item.checkedAt),
        })),
      })
      if (current?.avatarFileId) {
        const url = await mediaUrl(current.avatarFileId).catch(() => '')
        if (url) this.setData({ member: { ...current, initial: current.realName.slice(0, 1), avatarUrl: url } })
      }
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ loading: false }) }
  },
  select(event: MiniEvent<{ persona: Persona }>) {
    if (this.data.dev && !this.data.loading) {
      const next = event.currentTarget.dataset.persona
      if (next === this.data.persona) return
      usePersona(next)
      this.setData({ me: null, volunteer: null, volunteerLabel: '', records: [], totalMinutes: 0, member: null, memberCount: 0 })
      this.load()
    }
  },
  apply() { wx.navigateTo({ url: '/pages/volunteer/index' }) },
  reports() { wx.navigateTo({ url: '/pages/reports/index' }) },
  points() { wx.switchTab({ url: '/pages/rewards/index' }) },
})
