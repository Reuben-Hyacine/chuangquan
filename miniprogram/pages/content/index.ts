import { api, mediaUrl } from '../../shared/api'
import { errorText, showDate } from '../../shared/presentation'
import { Publication } from '../../shared/types'

type Kind = 'notices' | 'articles'
type Item = Publication & { dateLabel: string; coverUrl?: string }

Page({
  data: { selected: null as Item | null, list: [] as Item[], kind: 'notices' as Kind, id: '', title: '', loading: true, error: '' },
  onLoad(options: { id?: string; kind?: string }) {
    const kind = options.kind === 'articles' ? 'articles' : 'notices'
    const title = kind === 'articles' ? '志愿风采' : '街道通知'
    wx.setNavigationBarTitle({ title })
    this.setData({ kind, title, id: options.id || '' })
    this.load()
  },
  async load() {
    this.setData({ loading: true, error: '' })
    try {
      const { id, kind } = this.data
      const list = (await api<Publication[]>('/' + kind)).map(item => ({ ...item, dateLabel: showDate(item.publishAt) }))
      const active: Item | undefined = id ? list.find(item => String(item.id) === id) : undefined
      if (active?.coverFileId) {
        try { active.coverUrl = await mediaUrl(active.coverFileId) } catch { active.coverUrl = '' }
      }
      this.setData({ list, selected: active || null })
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ loading: false }) }
  },
  open(event: MiniEvent<{ id: string }>) {
    const id = encodeURIComponent(event.currentTarget.dataset.id)
    wx.navigateTo({ url: '/pages/content/index?kind=' + this.data.kind + '&id=' + id })
  },
  back() { wx.navigateBack({ delta: 1 }) },
})
