import { api } from '../../shared/api'
import { activityView, errorText } from '../../shared/presentation'
import { Activity } from '../../shared/types'

type ActivityView = ReturnType<typeof activityView>
type ActivityTab = 'open' | 'joined'

Page({
  data: {
    current: 'open' as ActivityTab,
    all: [] as ActivityView[],
    visible: [] as ActivityView[],
    loading: false,
    error: '',
  },
  onShow() { this.load() },
  onPullDownRefresh() { this.load().finally(() => wx.stopPullDownRefresh()) },
  refresh(current: ActivityTab, all: ActivityView[]) {
    this.setData({
      current,
      all,
      visible: all.filter(item => current === 'joined' ? item.enrolled : item.status === 'PUBLISHED'),
    })
  },
  async load() {
    this.setData({ loading: true, error: '' })
    try {
      const activities = await api<Activity[]>('/activities')
      this.refresh(this.data.current, activities.map(activityView))
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ loading: false }) }
  },
  select(event: MiniEvent<{ tab: ActivityTab }>) {
    this.refresh(event.currentTarget.dataset.tab, this.data.all)
  },
  detail(event: MiniEvent<{ id: string }>) {
    wx.navigateTo({ url: '/pages/activity/index?id=' + encodeURIComponent(event.currentTarget.dataset.id) })
  },
})
