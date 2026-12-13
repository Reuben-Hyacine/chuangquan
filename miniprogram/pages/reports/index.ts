import { api } from '../../shared/api'
import { categories, errorText, reportStates, showDate } from '../../shared/presentation'
import { Report } from '../../shared/types'

type ReportView = Report & { categoryLabel: string; statusLabel: string; dateLabel: string }

Page({
  data: { reports: [] as ReportView[], loading: false, error: '' },
  onShow() { this.load() },
  onPullDownRefresh() { this.load().finally(() => wx.stopPullDownRefresh()) },
  async load() {
    this.setData({ loading: true, error: '' })
    try {
      const reports = await api<Report[]>('/reports')
      this.setData({ reports: reports.map(item => ({
        ...item,
        categoryLabel: categories[item.type],
        statusLabel: reportStates[item.status] || item.status,
        dateLabel: showDate(item.createdAt),
      })) })
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ loading: false }) }
  },
  add() { wx.navigateTo({ url: '/pages/report/index' }) },
})
