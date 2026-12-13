import { api, mediaUrl } from '../../shared/api'
import { activityView, errorText, showDate } from '../../shared/presentation'
import { Activity, Me, Publication } from '../../shared/types'

type PublicationView = Publication & { dateLabel: string; coverUrl?: string }
type ActivityView = ReturnType<typeof activityView>

Page({
  data: {
    me: null as Me | null,
    notice: null as PublicationView | null,
    articles: [] as PublicationView[],
    activity: null as ActivityView | null,
    error: '',
    loading: false,
  },

  onShow() { this.load() },
  onPullDownRefresh() { this.load().finally(() => wx.stopPullDownRefresh()) },

  async load() {
    this.setData({ loading: true, error: '' })
    try {
      const [me, notices, articles, activities] = await Promise.all([
        api<Me>('/me'), api<Publication[]>('/notices'), api<Publication[]>('/articles'), api<Activity[]>('/activities'),
      ])
      const featuredActivity = activities.find(item => item.status === 'PUBLISHED')
      this.setData({
        me,
        notice: notices[0] ? { ...notices[0], dateLabel: showDate(notices[0].publishAt) } : null,
        articles: articles.slice(0, 2).map(item => ({ ...item, dateLabel: showDate(item.publishAt) })),
        activity: featuredActivity ? activityView(featuredActivity) : null,
      })
      const covered = await Promise.all(this.data.articles.map(async item => {
        if (!item.coverFileId) return item
        try { return { ...item, coverUrl: await mediaUrl(item.coverFileId) } } catch { return item }
      }))
      this.setData({ articles: covered })
    } catch (error) {
      this.setData({ error: errorText(error) })
    } finally {
      this.setData({ loading: false })
    }
  },

  report() { wx.navigateTo({ url: '/pages/report/index' }) },
  history() { wx.navigateTo({ url: '/pages/reports/index' }) },
  volunteer() { wx.navigateTo({ url: '/pages/volunteer/index' }) },
  activityList() { wx.switchTab({ url: '/pages/activities/index' }) },
  activityDetail(event: MiniEvent<{ id: string }>) {
    wx.navigateTo({ url: '/pages/activity/index?id=' + encodeURIComponent(event.currentTarget.dataset.id) })
  },
  content(event: MiniEvent<{ kind: string; id?: string }>) {
    const { kind, id } = event.currentTarget.dataset
    wx.navigateTo({ url: '/pages/content/index?kind=' + kind + (id ? '&id=' + encodeURIComponent(id) : '') })
  },
})
