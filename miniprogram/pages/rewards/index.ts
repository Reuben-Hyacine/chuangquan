import { api, requestKey } from '../../shared/api'
import { errorText, showDate, toast } from '../../shared/presentation'
import { Me, PointAccount, RedeemOrder, Reward } from '../../shared/types'

type Tab = 'catalog' | 'ledger' | 'orders'
type OrderView = RedeemOrder & { dateLabel: string; statusLabel: string }
type RewardView = Reward & { typeLabel: string; validLabel: string; available: number }
type Entry = { id: string | number; rule: string; value: string; dateLabel: string }

const rewardTypes: Record<string, string> = { PHYSICAL: '实物礼品', CERTIFICATE: '电子证书', SERVICE: '社区权益' }
const orderStates: Record<string, string> = { PENDING: '待核销', VERIFIED: '已核销', CANCELLED: '已取消' }
const pointRules: Record<string, string> = { SERVICE: '志愿服务', REPORT: '问题上报', REDEEM: '礼品核销', DEMO: '体验积分' }

Page({
  data: {
    tab: 'catalog' as Tab,
    rewards: [] as RewardView[],
    orders: [] as OrderView[],
    entries: [] as Entry[],
    balance: 0,
    available: 0,
    me: null as Me | null,
    activeReward: '',
    attemptKeys: {} as Record<string, string>,
    loading: false,
    error: '',
  },
  onShow() { this.load() },
  onPullDownRefresh() { this.load().finally(() => wx.stopPullDownRefresh()) },
  select(event: MiniEvent<{ tab: Tab }>) { this.setData({ tab: event.currentTarget.dataset.tab }) },
  async load() {
    this.setData({ loading: true, error: '' })
    try {
      const [me, account, rewards, orders] = await Promise.all([
        api<Me>('/me'), api<PointAccount>('/points'),
        api<Reward[]>('/rewards'), api<RedeemOrder[]>('/redeem-orders/me'),
      ])
      this.setData({
        me,
        balance: account.balance,
        available: account.available,
        entries: account.records.map(entry => ({
          id: entry.id,
          rule: pointRules[entry.rule] || entry.rule,
          value: (entry.points > 0 ? '+' : '') + entry.points,
          dateLabel: showDate(entry.createdAt),
        })),
        rewards: rewards.map(item => ({
          ...item,
          typeLabel: rewardTypes[item.type] || '礼品',
          available: item.availableStock ?? item.stock,
          validLabel: item.validUntil ? showDate(item.validUntil) + ' 截止' : '',
        })),
        orders: orders.map(item => ({ ...item, dateLabel: showDate(item.createdAt), statusLabel: orderStates[item.status] || item.status })),
      })
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ loading: false }) }
  },
  apply() { wx.navigateTo({ url: '/pages/volunteer/index' }) },
  confirm(event: MiniEvent<{ id: string }>) {
    if (this.data.activeReward) return
    const id = String(event.currentTarget.dataset.id)
    const reward = this.data.rewards.find(item => String(item.id) === id)
    if (!reward) return
    this.setData({ activeReward: id })
    wx.showModal({
      title: '确认兑换',
      content: '兑换「' + reward.name + '」将预留 ' + reward.points + ' 积分。请在我的兑换中查看核销码。',
      confirmText: '确认兑换',
      success: result => {
        if (result.confirm) void this.redeem(id)
      },
      complete: result => {
        if (!result.confirm) this.setData({ activeReward: '' })
      },
    })
  },
  async redeem(id: string) {
    const key = this.data.attemptKeys[id] || requestKey('redeem')
    this.setData({ attemptKeys: { ...this.data.attemptKeys, [id]: key }, error: '' })
    try {
      await api('/rewards/' + encodeURIComponent(id) + '/redeem', 'POST', {}, key)
      const remaining = { ...this.data.attemptKeys }
      delete remaining[id]
      this.setData({ attemptKeys: remaining, tab: 'orders' })
      wx.showToast({ title: '兑换已提交', icon: 'success' })
      await this.load()
    } catch (error) { this.setData({ error: errorText(error) }) }
    finally { this.setData({ activeReward: '' }) }
  },
  copy(event: MiniEvent<{ code: string }>) {
    const { code } = event.currentTarget.dataset
    if (code) wx.setClipboardData({ data: String(code) })
    else toast('请刷新兑换记录')
  },
})
