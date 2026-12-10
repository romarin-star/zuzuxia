<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import request from '@/api/request'
import { useUserStore } from '@/stores/user'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ORDER_STATUS_META, ACTIVE_ORDER_STATUS_KEYS, ITEM_STATUS_META, USER_STATUS_META, avatarUrl, formatFullAddress } from '@/utils/constants'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const rows = ref([])
const total = ref(0)
const stats = ref({})
const recentOrders = ref([])
const pendingCounts = ref({ items: 0, realnames: 0, disputed: 0 })
const busy = ref(false)
const loadError = ref('')
const recentBusy = ref(false)
const dialog = ref(false)
const saving = ref(false)
const order = ref(null)
const orderDialog = ref(false)
const deduction = reactive({ amount: 1, reason: '' })
const resolveRemark = ref('')
const query = reactive({ keyword: '', status: '', page: 1, size: 10 })
const form = reactive({ id: null, name: '', sort: 0, icon: '', status: 'ENABLED' })

let loadSeq = 0

const section = computed(() => route.path.split('/')[2] || 'stats')
const pageMeta = {
  stats: { title: '数据概览', sub: '实时追踪平台用户增长、物品库存、订单履约与待处理风控事项' },
  users: { title: '用户管理', sub: '查看注册用户资产、信用档案与账号状态，支持异常账号封禁与解封' },
  items: { title: '物品管理', sub: '管理全平台已发布闲置物品、价格库存与合规状态，支持违规下架' },
  orders: { title: '订单管理', sub: '追踪全量租借订单履约进度，处理押金赔付扣款与争议订单仲裁结单' },
  categories: { title: '分类管理', sub: '配置前台导航分类名称、展示图标、排序权重与启停状态' }
}

const ICON_PRESETS = [
  'Camera', 'VideoCamera', 'Sunny', 'Tools',
  'HomeFilled', 'Iphone', 'Headset', 'Basketball',
  'Goods', 'Monitor', 'Watch', 'Bicycle'
]

const STATUS_COLORS = {
  FINISHED: '#10b981',
  RENTING: '#3b82f6',
  PAID: '#6366f1',
  RETURNING: '#06b6d4',
  RESERVED: '#f59e0b',
  PENDING: '#fb923c',
  DISPUTED: '#ef4444',
  OVERDUE: '#dc2626',
  REJECTED: '#94a3b8',
  CANCELLED: '#cbd5e1'
}

const canDeduct = (status) => ['RENTING', 'RETURNING', 'OVERDUE', 'DISPUTED'].includes(status)
const canBanUser = (row) => row.role !== 'ADMIN' && Number(row.id) !== Number(userStore.userInfo?.id)
const maxDeposit = computed(() => {
  const n = Number(order.value?.depositAmount || 0)
  return Number.isFinite(n) && n > 0 ? n : 0
})

function formatMoney(v) {
  const n = Number(v || 0)
  if (!Number.isFinite(n)) return '0.00'
  return n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

function formatDateTime(v) {
  if (!v) return '—'
  return String(v).replace('T', ' ').slice(0, 16)
}

function formatShortDate(v) {
  if (!v) return '—'
  const s = String(v).slice(0, 10)
  return s.length === 10 ? s.slice(5) : s
}

function onAvatarError(e) {
  const img = e?.target
  if (img && !img.dataset.fallbackApplied) {
    img.dataset.fallbackApplied = '1'
    img.src = avatarUrl('')
  }
}

function creditTone(score) {
  const n = Number(score ?? 0)
  if (n >= 90) return 'high'
  if (n >= 75) return 'mid'
  return 'low'
}

function thumbOf(row) {
  const raw = row?.coverImage || row?.itemFirstImage
  if (raw && !String(raw).startsWith('/uploads/demo/')) return raw
  return itemArt(row, []) || itemFallbackArt(row, []) || ''
}

function emitBadgeRefresh() {
  window.dispatchEvent(new CustomEvent('zuzuxia:admin-badge-refresh'))
}

/** ── 数据概览交互状态 ── */
const trendMetric = ref('orders') // 'orders' | 'amount'
const hoveredTrendIdx = ref(-1)
const distTab = ref('category') // 'category' | 'status'
const hoveredStatus = ref('')
const recentFilter = ref('ALL') // 'ALL' | 'ACTIVE' | 'DISPUTED' | 'FINISHED'

const ACTIVE_ORDER_SET = new Set(['PENDING', 'RESERVED', 'PAID', 'RENTING', 'RETURNING', 'OVERDUE', 'DISPUTED'])

function safePercent(part, whole) {
  const p = Number(part || 0)
  const w = Number(whole || 0)
  if (!Number.isFinite(p) || !Number.isFinite(w) || w <= 0) return 0
  return Math.min(100, Math.max(0, Math.round((p / w) * 100)))
}

const completionRate = computed(() => safePercent(stats.value?.finishedOrderCount, stats.value?.orderCount))
const onShelfRate = computed(() => safePercent(stats.value?.onShelfItemCount, stats.value?.itemCount))
const verifiedRate = computed(() => safePercent(stats.value?.verifiedUserCount, stats.value?.userCount))
const avgCreditDisplay = computed(() => {
  const n = Number(stats.value?.avgCreditScore)
  return Number.isFinite(n) ? n.toFixed(1) : '—'
})

/** 生成无过冲平滑三次贝塞尔路径（Horizontal-Tangent S-Curve） */
function buildSmoothPath(points) {
  if (!points.length) return ''
  if (points.length === 1) return `M ${points[0].x} ${points[0].y}`
  let d = `M ${points[0].x.toFixed(2)} ${points[0].y.toFixed(2)}`
  for (let i = 0; i < points.length - 1; i++) {
    const p0 = points[i]
    const p1 = points[i + 1]
    const midX = ((p0.x + p1.x) / 2).toFixed(2)
    d += ` C ${midX} ${p0.y.toFixed(2)}, ${midX} ${p1.y.toFixed(2)}, ${p1.x.toFixed(2)} ${p1.y.toFixed(2)}`
  }
  return d
}

/** 近 14 天趋势图几何与汇总 */
const TREND_W = 640
const TREND_H = 208
const TREND_PAD = { top: 18, right: 16, bottom: 28, left: 46 }

const trendRaw = computed(() => {
  const list = Array.isArray(stats.value?.dailyTrend) ? stats.value.dailyTrend : []
  return list.map((d) => ({
    date: String(d.date || ''),
    label: String(d.label || ''),
    orders: Number(d.orders || 0),
    amount: Number(d.amount || 0)
  }))
})

const trendSummary = computed(() => {
  const list = trendRaw.value
  const totalOrders = list.reduce((s, d) => s + d.orders, 0)
  const totalAmount = list.reduce((s, d) => s + d.amount, 0)
  const days = Math.max(list.length, 1)
  const peakOrders = list.reduce((m, d) => Math.max(m, d.orders), 0)
  const peakAmount = list.reduce((m, d) => Math.max(m, d.amount), 0)
  return {
    totalOrders,
    totalAmount,
    avgOrders: (totalOrders / days).toFixed(1),
    avgAmount: totalAmount / days,
    peakOrders,
    peakAmount
  }
})

const trendChart = computed(() => {
  const list = trendRaw.value
  const isAmount = trendMetric.value === 'amount'
  const values = list.map((d) => (isAmount ? d.amount : d.orders))
  const rawMax = Math.max(...values, 0)
  const hasData = rawMax > 0
  // 向上取整至友好的刻度上限
  let maxVal = 4
  if (rawMax > 0) {
    if (isAmount) {
      const mag = Math.pow(10, Math.floor(Math.log10(rawMax)))
      maxVal = Math.ceil((rawMax * 1.15) / (mag / 2)) * (mag / 2)
    } else {
      maxVal = Math.max(4, Math.ceil((rawMax * 1.18) / 2) * 2)
    }
  }

  const plotW = TREND_W - TREND_PAD.left - TREND_PAD.right
  const plotH = TREND_H - TREND_PAD.top - TREND_PAD.bottom
  const baseY = TREND_PAD.top + plotH
  const count = list.length
  const stepX = count > 1 ? plotW / (count - 1) : plotW

  const points = list.map((d, i) => {
    const val = isAmount ? d.amount : d.orders
    const x = count > 1 ? TREND_PAD.left + i * stepX : TREND_PAD.left + plotW / 2
    const ratio = maxVal > 0 ? val / maxVal : 0
    const y = baseY - ratio * plotH
    return { ...d, idx: i, val, x, y, showTick: i === 0 || i === count - 1 || i % 2 === 1 }
  })

  const linePath = buildSmoothPath(points)
  const areaPath = points.length
    ? `${linePath} L ${points[points.length - 1].x.toFixed(2)} ${baseY.toFixed(2)} L ${points[0].x.toFixed(2)} ${baseY.toFixed(2)} Z`
    : ''

  const yTicks = [0, 0.33, 0.67, 1].map((t) => {
    const v = maxVal * t
    const y = baseY - plotH * t
    const text = isAmount
      ? (v >= 1000 ? `¥${(v / 1000).toFixed(1)}k` : `¥${Math.round(v)}`)
      : String(Math.round(v))
    return { y, text }
  })

  const hitWidth = count > 1 ? stepX : plotW
  return {
    points,
    linePath,
    areaPath,
    yTicks,
    baseY,
    hasData,
    hitWidth,
    stroke: isAmount ? '#6366f1' : '#fe1251',
    gradId: isAmount ? 'trendGradIndigo' : 'trendGradBrand'
  }
})

const activeTrendPoint = computed(() => {
  const idx = hoveredTrendIdx.value
  if (idx < 0 || idx >= trendChart.value.points.length) return null
  const pt = trendChart.value.points[idx]
  const leftPct = Math.min(82, Math.max(18, (pt.x / TREND_W) * 100))
  return { ...pt, leftPct }
})

/** 顶部 Hero KPI 迷你 Sparkline */
const heroSparkline = computed(() => {
  const list = trendRaw.value
  if (!list.length) return { line: '', area: '' }
  const vals = list.map((d) => (d.amount > 0 ? d.amount : d.orders))
  const maxVal = Math.max(...vals, 1)
  const w = 116
  const h = 36
  const padY = 4
  const step = list.length > 1 ? w / (list.length - 1) : w
  const pts = vals.map((v, i) => ({
    x: i * step,
    y: h - padY - (v / maxVal) * (h - padY * 2)
  }))
  const line = buildSmoothPath(pts)
  const area = `${line} L ${w} ${h} L 0 ${h} Z`
  return { line, area }
})

/** 风控待办队列 */
const queueItems = computed(() => {
  const overdue = Number(stats.value?.overdueOrderCount || 0)
  return [
    {
      key: 'items',
      title: '待审核物品',
      desc: '新发布闲置等待合规核验上架',
      count: Number(pendingCounts.value.items || 0),
      icon: 'Box',
      tone: 'amber',
      route: { path: '/admin/audits', query: { tab: 'items' } }
    },
    {
      key: 'realnames',
      title: '待审实名认证',
      desc: '用户身份认证资料等待复核',
      count: Number(pendingCounts.value.realnames || 0),
      icon: 'Postcard',
      tone: 'indigo',
      route: { path: '/admin/audits', query: { tab: 'realnames' } }
    },
    {
      key: 'disputed',
      title: '争议待仲裁订单',
      desc: '需要平台介入定损赔付或结单',
      count: Number(pendingCounts.value.disputed || 0),
      icon: 'Warning',
      tone: 'rose',
      route: { path: '/admin/disputes' }
    },
    {
      key: 'overdue',
      title: '逾期未归还预警',
      desc: '超过约定租期仍未归还的订单',
      count: overdue,
      icon: 'AlarmClock',
      tone: 'red',
      route: { path: '/admin/orders', query: { status: 'OVERDUE' } }
    }
  ]
})

const totalPendingCount = computed(() => queueItems.value.reduce((s, q) => s + q.count, 0))

/** 品类分布条形图 */
const CATEGORY_BAR_COLORS = ['#fe1251', '#6366f1', '#0ea5e9', '#10b981', '#f59e0b', '#8b5cf6', '#64748b']
const categoryChartRows = computed(() => {
  const raw = Array.isArray(stats.value?.categoryStats) ? stats.value.categoryStats : []
  const top = raw.slice(0, 7)
  const maxItems = Math.max(...top.map((c) => Number(c.itemCount || 0)), 1)
  return top.map((c, idx) => {
    const itemCount = Number(c.itemCount || 0)
    const onShelfCount = Number(c.onShelfCount || 0)
    const orderCount = Number(c.orderCount || 0)
    return {
      id: c.id,
      name: c.name,
      itemCount,
      onShelfCount,
      orderCount,
      totalWidth: itemCount > 0 ? Math.max(8, Math.round((itemCount / maxItems) * 100)) : 0,
      onShelfWidth: itemCount > 0 ? Math.round((onShelfCount / maxItems) * 100) : 0,
      color: CATEGORY_BAR_COLORS[idx % CATEGORY_BAR_COLORS.length]
    }
  })
})

/** 概览 SVG 环形图切片计算 */
const DONUT_R = 60
const DONUT_C = 2 * Math.PI * DONUT_R

const statusChartRows = computed(() => {
  const list = Array.isArray(stats.value?.ordersByStatus) ? stats.value.ordersByStatus : []
  const totalOrders = list.reduce((sum, r) => sum + Number(r.count || 0), 0)
  const sorted = [...list].sort((a, b) => Number(b.count || 0) - Number(a.count || 0))
  let offset = 0
  return sorted.map((r) => {
    const count = Number(r.count || 0)
    const ratio = totalOrders > 0 ? count / totalOrders : 0
    const dash = ratio * DONUT_C
    const item = {
      status: r.status,
      label: ORDER_STATUS_META[r.status]?.label || r.status,
      count,
      percent: Math.round(ratio * 100),
      color: STATUS_COLORS[r.status] || '#94a3b8',
      dashArray: `${Math.max(dash - 1.5, 0)} ${DONUT_C}`,
      dashOffset: -offset
    }
    offset += dash
    return item
  })
})

const donutCenterInfo = computed(() => {
  if (hoveredStatus.value) {
    const hit = statusChartRows.value.find((r) => r.status === hoveredStatus.value)
    if (hit) {
      return { value: hit.count, label: `${hit.label} · ${hit.percent}%`, color: hit.color }
    }
  }
  return { value: stats.value?.orderCount ?? 0, label: '累计订单', color: '' }
})

/** 实时订单快捷筛选（点击争议/已完成时直查后端，避免超出前 12 条被截断） */
const filteredRecentOrders = computed(() => {
  const list = recentOrders.value || []
  if (recentFilter.value === 'ACTIVE') return list.filter((o) => ACTIVE_ORDER_SET.has(o.status)).slice(0, 6)
  if (recentFilter.value === 'DISPUTED') return list.filter((o) => o.status === 'DISPUTED').slice(0, 6)
  if (recentFilter.value === 'FINISHED') return list.filter((o) => o.status === 'FINISHED').slice(0, 6)
  return list.slice(0, 6)
})

async function setRecentFilter(nextFilter) {
  recentFilter.value = nextFilter
  if (section.value !== 'stats') return
  recentBusy.value = true
  try {
    const params = { page: 1, size: nextFilter === 'ACTIVE' ? 24 : 12 }
    if (nextFilter === 'DISPUTED' || nextFilter === 'FINISHED') {
      params.status = nextFilter
    }
    const res = await request.get('/admin/orders', { params, silent: true })
    if (recentFilter.value === nextFilter && section.value === 'stats') {
      recentOrders.value = res?.list || []
    }
  } catch {} finally {
    recentBusy.value = false
  }
}

async function load() {
  const target = section.value
  const seq = ++loadSeq
  busy.value = true
  loadError.value = ''
  try {
    if (target === 'stats') {
      const recentParams = { page: 1, size: recentFilter.value === 'ACTIVE' ? 24 : 12 }
      if (recentFilter.value === 'DISPUTED' || recentFilter.value === 'FINISHED') {
        recentParams.status = recentFilter.value
      }
      const [s, recent, pendingItems, pendingReals, disputed] = await Promise.all([
        request.get('/admin/stats'),
        request.get('/admin/orders', { params: recentParams, silent: true }).catch(() => ({ list: [] })),
        request.get('/admin/item-audits', { params: { status: 'PENDING_REVIEW', page: 1, size: 1 }, silent: true }).catch(() => ({ total: 0 })),
        request.get('/admin/realnames', { params: { status: 'PENDING', page: 1, size: 1 }, silent: true }).catch(() => ({ total: 0 })),
        request.get('/admin/orders', { params: { status: 'DISPUTED', page: 1, size: 1 }, silent: true }).catch(() => ({ total: 0 }))
      ])
      if (seq !== loadSeq || section.value !== target) return
      stats.value = s || {}
      recentOrders.value = recent?.list || []
      pendingCounts.value = {
        items: pendingItems?.total || 0,
        realnames: pendingReals?.total || 0,
        disputed: disputed?.total || 0
      }
    } else {
      const v = await request.get('/admin/' + target, { params: { ...query } })
      if (seq !== loadSeq || section.value !== target) return
      if (target === 'categories') {
        rows.value = Array.isArray(v) ? v : []
        total.value = rows.value.length
      } else {
        rows.value = v?.list || []
        total.value = v?.total || 0
      }
    }
  } catch (err) {
    if (seq === loadSeq) {
      loadError.value = err?.message || '数据加载失败，请确认服务已启动后重试'
    }
  } finally {
    if (seq === loadSeq) busy.value = false
  }
}

function handleAdminReconnect() {
  load()
}

function handleVisibilityRecovery() {
  if (document.visibilityState === 'visible' && loadError.value) {
    load()
  }
}

onMounted(() => {
  window.addEventListener('zuzuxia:admin-reconnected', handleAdminReconnect)
  document.addEventListener('visibilitychange', handleVisibilityRecovery)
})

onBeforeUnmount(() => {
  window.removeEventListener('zuzuxia:admin-reconnected', handleAdminReconnect)
  document.removeEventListener('visibilitychange', handleVisibilityRecovery)
})

async function toggle(row) {
  const isUsers = section.value === 'users'
  if (isUsers && !canBanUser(row)) {
    ElMessage.warning('管理员账号或当前登录账号不可封禁')
    return
  }
  const actionLabel = isUsers
    ? (row.status === 'BANNED' ? `解封用户「${row.nickname || row.username}」` : `封禁用户「${row.nickname || row.username}」`)
    : (row.status === 'DELISTED' ? `恢复上架「${row.title}」` : `违规下架「${row.title}」`)
  try {
    await ElMessageBox.confirm(`确认${actionLabel}？`, '管理操作', { type: 'warning' })
    await request.put(`/admin/${section.value}/${row.id}/status`, null, {
      params: isUsers ? { banned: row.status !== 'BANNED' } : { delisted: row.status !== 'DELISTED' }
    })
    ElMessage.success('状态已更新')
    await load()
  } catch {}
}

function edit(row) {
  Object.assign(form, { id: null, name: '', sort: 0, icon: 'Goods', status: 'ENABLED' }, row || {})
  form.sort = Number(form.sort) || 0
  dialog.value = true
}

async function save() {
  if (saving.value) return
  if (!String(form.name || '').trim()) {
    ElMessage.warning('请输入分类名称')
    return
  }
  saving.value = true
  try {
    const payload = {
      name: String(form.name).trim(),
      sort: Number.isFinite(Number(form.sort)) ? Math.trunc(Number(form.sort)) : 0,
      icon: String(form.icon || '').trim(),
      status: form.status || 'ENABLED'
    }
    await request[form.id ? 'put' : 'post']('/admin/categories' + (form.id ? '/' + form.id : ''), payload)
    dialog.value = false
    ElMessage.success('分类已保存')
    await load()
  } catch {} finally {
    saving.value = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确认删除分类「${row.name}」？删除前需确保没有物品关联。`, '删除分类', { type: 'warning' })
    await request.delete('/admin/categories/' + row.id)
    ElMessage.success('分类已删除')
    await load()
  } catch {}
}

async function showOrder(row) {
  try {
    order.value = await request.get('/orders/' + row.id)
    const dep = Number(order.value?.depositAmount || 0)
    deduction.amount = dep > 0 ? Math.min(1, dep) : 0.01
    deduction.reason = ''
    resolveRemark.value = ''
    orderDialog.value = true
  } catch {}
}

async function deduct() {
  const amount = Number(deduction.amount)
  const reason = String(deduction.reason || '').trim()
  if (!Number.isFinite(amount) || amount < 0.01 || amount > maxDeposit.value) {
    ElMessage.warning(`扣款金额需在 0.01 至 ${maxDeposit.value.toFixed(2)} 元之间`)
    return
  }
  if (!reason) {
    ElMessage.warning('请填写扣款原因')
    return
  }
  if (reason.length > 240) {
    ElMessage.warning('扣款原因不能超过 240 字')
    return
  }
  try {
    await ElMessageBox.confirm(`确认从该订单押金中扣除 ¥${amount.toFixed(2)} 并赔付出租人？`, '押金赔付确认', { type: 'warning' })
    await request.put('/admin/orders/' + order.value.id + '/deduct', { amount, remark: reason })
    ElMessage.success('扣款已完成')
    order.value = await request.get('/orders/' + order.value.id)
    deduction.reason = ''
    await load()
    emitBadgeRefresh()
  } catch {}
}

async function resolveDispute() {
  try {
    await ElMessageBox.confirm('确认仲裁完结该争议订单？系统将结算租金、退还剩余押金并释放物品。', '争议仲裁确认', { type: 'warning' })
    await request.put('/admin/orders/' + order.value.id + '/resolve', { remark: resolveRemark.value.trim() })
    ElMessage.success('争议订单已仲裁完结')
    orderDialog.value = false
    await load()
    emitBadgeRefresh()
  } catch {}
}

function quickFilterOrderStatus(statusVal) {
  query.status = query.status === statusVal ? '' : statusVal
  query.page = 1
  load()
}

watch(
  () => [route.path, route.query.status],
  ([, qStatus]) => {
    rows.value = []
    total.value = 0
    query.page = 1
    query.keyword = ''
    query.status = section.value === 'orders' && typeof qStatus === 'string' ? qStatus : ''
    load()
  },
  { immediate: true }
)
</script>

<template>
  <!-- 页面顶栏 -->
  <div class="admin-page-head">
    <div>
      <div class="admin-page-title-row">
        <h1>{{ pageMeta[section]?.title || '平台管理' }}</h1>
        <span v-if="section === 'stats'" class="live-pill">
          <i />实时同步
        </span>
        <span v-else class="admin-page-count">共 {{ total }} 条</span>
      </div>
      <p class="admin-page-sub">{{ pageMeta[section]?.sub }}</p>
    </div>

    <div class="admin-head-actions">
      <el-button :loading="busy" @click="load()">
        <el-icon style="margin-right: 4px"><Refresh /></el-icon>刷新
      </el-button>
      <el-button v-if="section === 'categories'" type="primary" @click="edit()">
        <el-icon style="margin-right: 4px"><Plus /></el-icon>新增分类
      </el-button>
    </div>
  </div>

  <!-- ═══════════════ 概览工作台（Bento Grid 现代运营驾驶舱） ═══════════════ -->
  <div v-if="section === 'stats'" v-loading="busy" class="bento-overview">
    <div v-if="loadError" class="bento-error-bar">
      <span><el-icon><WarningFilled /></el-icon>{{ loadError }}</span>
      <el-button size="small" type="primary" plain @click="load()">重新加载</el-button>
    </div>
    <!-- Row 1：4 列核心指标 Bento 条 -->
    <section class="bento-kpi-row">
      <!-- 1. 累计结算租金（Hero + 迷你趋势曲线） -->
      <article class="bento-kpi bento-kpi--hero" @click="router.push('/admin/orders')">
        <div class="bento-kpi-head">
          <span class="bento-kpi-label">累计结算租金</span>
          <span class="bento-kpi-badge bento-kpi-badge--brand">已完结</span>
        </div>
        <div class="bento-kpi-hero-body">
          <strong class="bento-kpi-value bento-kpi-value--brand">¥{{ formatMoney(stats.totalRentAmount) }}</strong>
          <svg v-if="heroSparkline.line" viewBox="0 0 116 36" class="kpi-sparkline" aria-hidden="true">
            <defs>
              <linearGradient id="sparkGrad" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stop-color="#fe1251" stop-opacity="0.22" />
                <stop offset="100%" stop-color="#fe1251" stop-opacity="0" />
              </linearGradient>
            </defs>
            <path :d="heroSparkline.area" fill="url(#sparkGrad)" />
            <path :d="heroSparkline.line" fill="none" stroke="#fe1251" stroke-width="2" stroke-linecap="round" />
          </svg>
        </div>
        <div class="bento-kpi-foot">
          <span>在租租金 <b>¥{{ formatMoney(stats.activeRentAmount) }}</b></span>
          <span class="foot-dot">·</span>
          <span>托管押金 <b>¥{{ formatMoney(stats.frozenDepositTotal) }}</b></span>
        </div>
      </article>

      <!-- 2. 租借订单履约 -->
      <article class="bento-kpi" @click="router.push('/admin/orders')">
        <div class="bento-kpi-head">
          <span class="bento-kpi-label">租借订单履约</span>
          <span class="bento-kpi-badge bento-kpi-badge--blue">进行中 {{ stats.activeOrderCount ?? 0 }}</span>
        </div>
        <div class="bento-kpi-metric-line">
          <strong class="bento-kpi-value">{{ stats.orderCount ?? 0 }}</strong>
          <span class="bento-kpi-unit">笔</span>
        </div>
        <div class="bento-kpi-meter">
          <div class="bento-meter-meta">
            <span>履约完成率</span>
            <b>{{ completionRate }}%</b>
          </div>
          <div class="bento-meter-track">
            <i class="bento-meter-fill bento-meter-fill--blue" :style="{ width: completionRate + '%' }" />
          </div>
        </div>
      </article>

      <!-- 3. 平台在架物品 -->
      <article class="bento-kpi" @click="router.push('/admin/items')">
        <div class="bento-kpi-head">
          <span class="bento-kpi-label">平台在架物品</span>
          <span class="bento-kpi-badge" :class="(stats.pendingItemCount || pendingCounts.items) > 0 ? 'bento-kpi-badge--amber' : 'bento-kpi-badge--slate'">
            待审 {{ stats.pendingItemCount ?? pendingCounts.items }}
          </span>
        </div>
        <div class="bento-kpi-metric-line">
          <strong class="bento-kpi-value">{{ stats.onShelfItemCount ?? 0 }}</strong>
          <span class="bento-kpi-unit">/ {{ stats.itemCount ?? 0 }} 总库</span>
        </div>
        <div class="bento-kpi-meter">
          <div class="bento-meter-meta">
            <span>在架可租率</span>
            <b>{{ onShelfRate }}%</b>
          </div>
          <div class="bento-meter-track">
            <i class="bento-meter-fill bento-meter-fill--emerald" :style="{ width: onShelfRate + '%' }" />
          </div>
        </div>
      </article>

      <!-- 4. 实名信用用户 -->
      <article class="bento-kpi" @click="router.push('/admin/users')">
        <div class="bento-kpi-head">
          <span class="bento-kpi-label">实名信用用户</span>
          <span class="bento-kpi-badge bento-kpi-badge--indigo">均分 {{ avgCreditDisplay }}</span>
        </div>
        <div class="bento-kpi-metric-line">
          <strong class="bento-kpi-value">{{ stats.userCount ?? 0 }}</strong>
          <span class="bento-kpi-unit">人（已实名 {{ stats.verifiedUserCount ?? 0 }}）</span>
        </div>
        <div class="bento-kpi-meter">
          <div class="bento-meter-meta">
            <span>实名认证覆盖</span>
            <b>{{ verifiedRate }}%</b>
          </div>
          <div class="bento-meter-track">
            <i class="bento-meter-fill bento-meter-fill--indigo" :style="{ width: verifiedRate + '%' }" />
          </div>
        </div>
      </article>
    </section>

    <!-- Row 2：非对称 12 列主控区（8 列 14 天趋势图 + 4 列风控待办中心） -->
    <section class="bento-grid-12">
      <!-- 左 8 列：近 14 天交易趋势交互面积图 -->
      <article class="bento-card bento-span-8">
        <div class="bento-card-head">
          <div>
            <h2>近 14 天交易趋势</h2>
            <p>按自然日聚合平台新增租借订单与租金走势，悬浮查看每日明细</p>
          </div>
          <div class="seg-control" role="tablist" aria-label="趋势指标切换">
            <button
              type="button"
              class="seg-btn"
              :class="{ 'is-active': trendMetric === 'orders' }"
              @click="trendMetric = 'orders'"
            >订单量</button>
            <button
              type="button"
              class="seg-btn"
              :class="{ 'is-active': trendMetric === 'amount' }"
              @click="trendMetric = 'amount'"
            >租金收入</button>
          </div>
        </div>

        <div class="trend-summary-bar">
          <div class="trend-stat">
            <span>14 天累计订单</span>
            <strong>{{ trendSummary.totalOrders }} 笔</strong>
          </div>
          <div class="trend-stat">
            <span>14 天新增租金</span>
            <strong>¥{{ formatMoney(trendSummary.totalAmount) }}</strong>
          </div>
          <div class="trend-stat">
            <span>{{ trendMetric === 'orders' ? '日均订单' : '日均租金' }}</span>
            <strong>{{ trendMetric === 'orders' ? `${trendSummary.avgOrders} 笔` : `¥${formatMoney(trendSummary.avgAmount)}` }}</strong>
          </div>
          <div class="trend-stat">
            <span>{{ trendMetric === 'orders' ? '单日峰值' : '单日峰值租金' }}</span>
            <strong>{{ trendMetric === 'orders' ? `${trendSummary.peakOrders} 笔` : `¥${formatMoney(trendSummary.peakAmount)}` }}</strong>
          </div>
        </div>

        <div class="trend-stage" @mouseleave="hoveredTrendIdx = -1">
          <!-- 悬浮 Tooltip -->
          <div
            v-if="activeTrendPoint"
            class="trend-tooltip"
            :style="{ left: activeTrendPoint.leftPct + '%' }"
          >
            <span class="trend-tooltip-date">{{ activeTrendPoint.date }}</span>
            <div class="trend-tooltip-row">
              <i style="background: #fe1251" />
              <span>新增订单</span>
              <strong>{{ activeTrendPoint.orders }} 笔</strong>
            </div>
            <div class="trend-tooltip-row">
              <i style="background: #6366f1" />
              <span>租金金额</span>
              <strong>¥{{ formatMoney(activeTrendPoint.amount) }}</strong>
            </div>
          </div>

          <svg :viewBox="`0 0 ${TREND_W} ${TREND_H}`" class="trend-svg" aria-label="近14天交易趋势图">
            <defs>
              <linearGradient id="trendGradBrand" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stop-color="#fe1251" stop-opacity="0.22" />
                <stop offset="100%" stop-color="#fe1251" stop-opacity="0.01" />
              </linearGradient>
              <linearGradient id="trendGradIndigo" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stop-color="#6366f1" stop-opacity="0.22" />
                <stop offset="100%" stop-color="#6366f1" stop-opacity="0.01" />
              </linearGradient>
            </defs>

            <!-- 水平网格线 & Y 轴刻度 -->
            <g v-for="(tk, idx) in trendChart.yTicks" :key="idx">
              <line
                :x1="TREND_PAD.left"
                :x2="TREND_W - TREND_PAD.right"
                :y1="tk.y"
                :y2="tk.y"
                stroke="#edf0f5"
                :stroke-dasharray="idx === 0 ? '' : '4 4'"
              />
              <text
                :x="TREND_PAD.left - 8"
                :y="tk.y + 4"
                text-anchor="end"
                class="chart-axis-text"
              >{{ tk.text }}</text>
            </g>

            <!-- 渐变填充与平滑折线 -->
            <path v-if="trendChart.areaPath" :d="trendChart.areaPath" :fill="`url(#${trendChart.gradId})`" />
            <path
              v-if="trendChart.linePath"
              :d="trendChart.linePath"
              fill="none"
              :stroke="trendChart.stroke"
              stroke-width="2.5"
              stroke-linecap="round"
              stroke-linejoin="round"
            />

            <!-- 悬浮准星线 -->
            <line
              v-if="activeTrendPoint"
              :x1="activeTrendPoint.x"
              :x2="activeTrendPoint.x"
              :y1="TREND_PAD.top"
              :y2="trendChart.baseY"
              stroke="#cbd5e1"
              stroke-dasharray="3 3"
              stroke-width="1.2"
            />

            <!-- 数据点与 X 轴标签 -->
            <g v-for="pt in trendChart.points" :key="pt.date">
              <circle
                v-if="pt.val > 0 || hoveredTrendIdx === pt.idx"
                :cx="pt.x"
                :cy="pt.y"
                :r="hoveredTrendIdx === pt.idx ? 5 : 3"
                :fill="hoveredTrendIdx === pt.idx ? trendChart.stroke : '#fff'"
                :stroke="trendChart.stroke"
                :stroke-width="hoveredTrendIdx === pt.idx ? 2.5 : 2"
              />
              <text
                v-if="pt.showTick"
                :x="pt.x"
                :y="TREND_H - 7"
                text-anchor="middle"
                class="chart-axis-text"
                :class="{ 'is-active': hoveredTrendIdx === pt.idx }"
              >{{ pt.label }}</text>
              <!-- 透明交互热区 -->
              <rect
                :x="pt.x - trendChart.hitWidth / 2"
                :y="TREND_PAD.top"
                :width="trendChart.hitWidth"
                :height="trendChart.baseY - TREND_PAD.top"
                fill="transparent"
                style="cursor: crosshair"
                @mouseenter="hoveredTrendIdx = pt.idx"
              />
            </g>
          </svg>

          <div v-if="!trendChart.hasData" class="trend-empty-badge">近 14 天暂无新增交易记录</div>
        </div>
      </article>

      <!-- 右 4 列：风控待办中心 Action Queue -->
      <article class="bento-card bento-span-4 bento-queue-card">
        <div class="bento-card-head">
          <div>
            <h2>风控待办中心</h2>
            <p>需要管理员优先处理的审核与异常</p>
          </div>
          <span class="queue-status-pill" :class="totalPendingCount > 0 ? 'is-pending' : 'is-clear'">
            <i />{{ totalPendingCount > 0 ? `待处理 ${totalPendingCount}` : '全部清零' }}
          </span>
        </div>

        <div class="queue-list">
          <button
            v-for="q in queueItems"
            :key="q.key"
            type="button"
            class="queue-row"
            :class="{ 'has-count': q.count > 0, [`queue-row--${q.tone}`]: q.count > 0 }"
            @click="router.push(q.route)"
          >
            <span class="queue-icon" :class="`queue-icon--${q.tone}`">
              <el-icon :size="16"><component :is="q.icon" /></el-icon>
            </span>
            <span class="queue-body">
              <strong>{{ q.title }}</strong>
              <span>{{ q.desc }}</span>
            </span>
            <span class="queue-count" :class="{ 'is-zero': q.count === 0 }">{{ q.count }}</span>
            <el-icon class="queue-chevron"><ArrowRight /></el-icon>
          </button>
        </div>

        <div class="queue-shortcuts">
          <button type="button" class="shortcut-btn" @click="router.push('/admin/audits')">
            <el-icon><Checked /></el-icon>进入审核中心
          </button>
          <button type="button" class="shortcut-btn" @click="router.push('/admin/disputes')">
            <el-icon><Warning /></el-icon>进入争议仲裁
          </button>
        </div>
      </article>
    </section>

    <!-- Row 3：非对称 12 列分析区（5 列品类/状态双视角 + 7 列实时订单动态） -->
    <section class="bento-grid-12">
      <!-- 左 5 列：品类库存分布 / 订单状态分布 切换卡 -->
      <article class="bento-card bento-span-5">
        <div class="bento-card-head">
          <div>
            <h2>{{ distTab === 'category' ? '品类库存分布' : '订单状态分布' }}</h2>
            <p>{{ distTab === 'category' ? '各分类在架物品与历史订单活跃度' : '悬浮查看单项占比，点击直达筛选列表' }}</p>
          </div>
          <div class="seg-control" role="tablist" aria-label="分布视图切换">
            <button
              type="button"
              class="seg-btn"
              :class="{ 'is-active': distTab === 'category' }"
              @click="distTab = 'category'"
            >品类</button>
            <button
              type="button"
              class="seg-btn"
              :class="{ 'is-active': distTab === 'status' }"
              @click="distTab = 'status'"
            >状态</button>
          </div>
        </div>

        <!-- 视图 A：品类水平条形图 -->
        <div v-if="distTab === 'category'">
          <div v-if="categoryChartRows.length" class="cat-bar-list">
            <div
              v-for="cat in categoryChartRows"
              :key="cat.id"
              class="cat-bar-row"
              @click="router.push('/admin/items')"
            >
              <div class="cat-bar-top">
                <span class="cat-bar-name">
                  <i :style="{ background: cat.color }" />{{ cat.name }}
                </span>
                <span class="cat-bar-nums">
                  <b>{{ cat.onShelfCount }}</b> 在架 / {{ cat.itemCount }} 件 · {{ cat.orderCount }} 单
                </span>
              </div>
              <div class="cat-bar-track">
                <span class="cat-bar-total" :style="{ width: cat.totalWidth + '%' }" />
                <span class="cat-bar-active" :style="{ width: cat.onShelfWidth + '%', background: cat.color }" />
              </div>
            </div>
          </div>
          <el-empty v-else description="暂无品类统计数据" :image-size="68" />
        </div>

        <!-- 视图 B：订单状态交互环形图 -->
        <div v-else>
          <div v-if="statusChartRows.length" class="donut-layout" @mouseleave="hoveredStatus = ''">
            <div class="donut-box">
              <svg viewBox="0 0 156 156" class="donut-svg" aria-label="订单状态环形图">
                <circle cx="78" cy="78" :r="DONUT_R" fill="none" stroke="#eef1f6" stroke-width="16" />
                <circle
                  v-for="seg in statusChartRows"
                  :key="seg.status"
                  cx="78"
                  cy="78"
                  :r="DONUT_R"
                  fill="none"
                  :stroke="seg.color"
                  :stroke-width="hoveredStatus === seg.status ? 19 : 16"
                  stroke-linecap="butt"
                  :stroke-dasharray="seg.dashArray"
                  :stroke-dashoffset="seg.dashOffset"
                  :opacity="hoveredStatus && hoveredStatus !== seg.status ? 0.28 : 1"
                  transform="rotate(-90 78 78)"
                  style="cursor: pointer; transition: opacity 0.16s ease, stroke-width 0.16s ease"
                  @mouseenter="hoveredStatus = seg.status"
                  @click="router.push({ path: '/admin/orders', query: { status: seg.status } })"
                />
              </svg>
              <div class="donut-center">
                <strong :style="donutCenterInfo.color ? { color: donutCenterInfo.color } : undefined">
                  {{ donutCenterInfo.value }}
                </strong>
                <span>{{ donutCenterInfo.label }}</span>
              </div>
            </div>

            <div class="status-legend">
              <div
                v-for="row in statusChartRows"
                :key="row.status"
                class="legend-row"
                :class="{ 'is-highlighted': hoveredStatus === row.status }"
                @mouseenter="hoveredStatus = row.status"
                @click="router.push({ path: '/admin/orders', query: { status: row.status } })"
              >
                <span class="legend-dot" :style="{ background: row.color }" />
                <span class="legend-name">{{ row.label }}</span>
                <span class="legend-track">
                  <i :style="{ width: Math.max(row.percent, 4) + '%', background: row.color }" />
                </span>
                <span class="legend-count">{{ row.count }}</span>
                <span class="legend-pct">{{ row.percent }}%</span>
              </div>
            </div>
          </div>
          <el-empty v-else description="暂无订单统计数据" :image-size="68" />
        </div>
      </article>

      <!-- 右 7 列：实时订单动态（带快捷筛选胶囊） -->
      <article class="bento-card bento-span-7">
        <div class="bento-card-head">
          <div>
            <h2>实时订单动态</h2>
            <p>点击任意订单行可直接查看详情、扣减押金或仲裁结单</p>
          </div>
          <div class="orders-head-right">
            <div class="seg-control seg-control--compact" role="tablist" aria-label="订单快捷筛选">
              <button type="button" class="seg-btn" :class="{ 'is-active': recentFilter === 'ALL' }" @click="setRecentFilter('ALL')">全部</button>
              <button type="button" class="seg-btn" :class="{ 'is-active': recentFilter === 'ACTIVE' }" @click="setRecentFilter('ACTIVE')">进行中</button>
              <button type="button" class="seg-btn" :class="{ 'is-active': recentFilter === 'DISPUTED' }" @click="setRecentFilter('DISPUTED')">争议</button>
              <button type="button" class="seg-btn" :class="{ 'is-active': recentFilter === 'FINISHED' }" @click="setRecentFilter('FINISHED')">已完成</button>
            </div>
            <router-link class="panel-link" to="/admin/orders">全部 →</router-link>
          </div>
        </div>

        <div v-if="filteredRecentOrders.length" v-loading="recentBusy" class="recent-list">
          <div
            v-for="o in filteredRecentOrders"
            :key="o.id"
            class="recent-row"
            @click="o.status === 'DISPUTED' ? router.push({ path: '/admin/disputes', query: { orderId: o.id } }) : showOrder(o)"
          >
            <img v-if="thumbOf(o)" class="recent-thumb" :src="thumbOf(o)" :alt="o.itemTitle" />
            <div v-else class="recent-thumb recent-thumb--empty"><el-icon><Goods /></el-icon></div>
            <div class="recent-main">
              <div class="recent-title-line">
                <strong>{{ o.itemTitle }}</strong>
                <el-tag
                  class="status-tag"
                  size="small"
                  effect="light"
                  :type="ORDER_STATUS_META[o.status]?.type || 'info'"
                >{{ ORDER_STATUS_META[o.status]?.label || o.status }}</el-tag>
              </div>
              <div class="recent-meta">
                <span>{{ o.renterNickname }} → {{ o.ownerNickname }}</span>
                <span>·</span>
                <span>{{ formatShortDate(o.startDate) }} 至 {{ formatShortDate(o.endDate) }}</span>
              </div>
            </div>
            <div class="recent-amount">
              <strong>¥{{ formatMoney(o.totalAmount) }}</strong>
              <span>租金 ¥{{ o.rentAmount }}</span>
            </div>
            <el-icon class="recent-chevron"><ArrowRight /></el-icon>
          </div>
        </div>
        <el-empty v-else description="当前筛选条件下暂无订单" :image-size="68" />
      </article>
    </section>
  </div>

  <!-- ═══════════════ 业务数据表格 ═══════════════ -->
  <el-card v-else class="table-card">
    <div class="toolbar">
      <div class="toolbar-left">
        <el-input
          v-if="section === 'users' || section === 'items' || section === 'orders'"
          v-model="query.keyword"
          :placeholder="section === 'orders' ? '搜索物品标题或订单号…' : section === 'users' ? '搜索用户名或昵称…' : '搜索物品标题或地点…'"
          prefix-icon="Search"
          clearable
          @keyup.enter="query.page = 1; load()"
          @clear="query.page = 1; load()"
        />
        <el-select
          v-if="section === 'orders'"
          v-model="query.status"
          placeholder="全部订单状态"
          clearable
          class="status-filter"
          @change="query.page = 1; load()"
        >
          <el-option v-for="key in ACTIVE_ORDER_STATUS_KEYS" :key="key" :value="key" :label="ORDER_STATUS_META[key]?.label || key" />
        </el-select>
        <button
          v-if="section === 'orders'"
          type="button"
          class="quick-chip"
          :class="{ 'is-active': query.status === 'DISPUTED' }"
          @click="quickFilterOrderStatus('DISPUTED')"
        >仅看争议单</button>
      </div>

      <div class="toolbar-right">
        <el-button v-if="section !== 'categories'" type="primary" plain @click="query.page = 1; load()">查询</el-button>
      </div>
    </div>

    <el-table v-loading="busy" :data="rows" empty-text="暂无符合条件的数据">
      <el-table-column prop="id" label="ID" width="68">
        <template #default="{ row }">
          <span class="mono-id">#{{ row.id }}</span>
        </template>
      </el-table-column>

      <!-- 用户管理 -->
      <template v-if="section === 'users'">
        <el-table-column label="用户" min-width="210">
          <template #default="{ row }">
            <div class="entity-cell">
              <img
                class="user-avatar-img"
                :class="{ 'user-avatar-img--admin': row.role === 'ADMIN' }"
                :src="avatarUrl(row.avatar)"
                :alt="row.nickname || row.username"
                @error="onAvatarError"
              />
              <div class="entity-meta">
                <strong>{{ row.nickname || row.username }}</strong>
                <span>@{{ row.username }}<template v-if="row.phone"> · {{ row.phone }}</template></span>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="角色" width="108">
          <template #default="{ row }">
            <span class="role-pill" :class="row.role === 'ADMIN' ? 'role-pill--admin' : 'role-pill--user'">
              {{ row.role === 'ADMIN' ? '管理员' : '普通用户' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="钱包余额 / 冻结" min-width="165">
          <template #default="{ row }">
            <div class="money-cell">
              <strong>¥{{ formatMoney(row.balance) }}</strong>
              <span v-if="Number(row.frozenBalance) > 0" class="frozen-sub">冻结 ¥{{ formatMoney(row.frozenBalance) }}</span>
              <span v-else class="muted-sub">无冻结押金</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="信用分" width="140">
          <template #default="{ row }">
            <div class="credit-cell">
              <span class="credit-score" :class="`credit-score--${creditTone(row.creditScore)}`">{{ row.creditScore ?? 100 }}</span>
              <span class="credit-bar">
                <i :class="`credit-fill--${creditTone(row.creditScore)}`" :style="{ width: Math.min(100, Math.max(0, Number(row.creditScore ?? 100))) + '%' }" />
              </span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="注册时间" width="155">
          <template #default="{ row }">
            <span class="date-cell">{{ formatDateTime(row.createdAt) }}</span>
          </template>
        </el-table-column>
      </template>

      <!-- 物品管理 -->
      <template v-if="section === 'items'">
        <el-table-column label="物品信息" min-width="220">
          <template #default="{ row }">
            <div class="entity-cell">
              <el-image
                v-if="thumbOf(row)"
                class="item-thumb-img"
                :src="thumbOf(row)"
                :preview-src-list="[thumbOf(row)]"
                preview-teleported
                fit="cover"
              />
              <div v-else class="item-thumb-img item-thumb-img--empty"><el-icon><Goods /></el-icon></div>
              <div class="entity-meta">
                <strong>{{ row.title }}</strong>
                <div class="sub-badges">
                  <span class="soft-pill">{{ row.categoryName || '未分类' }}</span>
                  <span v-if="row.city" class="soft-pill soft-pill--muted">{{ row.city }}</span>
                </div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="ownerNickname" label="出租人" width="115" />
        <el-table-column label="租金 / 押金" width="150">
          <template #default="{ row }">
            <div class="money-cell">
              <strong>¥{{ formatMoney(row.dailyPrice) }}<small>/天</small></strong>
              <span class="muted-sub">押金 ¥{{ formatMoney(row.deposit) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="热度" width="115">
          <template #default="{ row }">
            <div class="heat-cell">
              <span>浏览 {{ row.viewCount ?? 0 }}</span>
              <span>收藏 {{ row.favoriteCount ?? 0 }}</span>
            </div>
          </template>
        </el-table-column>
      </template>

      <!-- 订单管理 -->
      <template v-if="section === 'orders'">
        <el-table-column label="订单与物品" min-width="210">
          <template #default="{ row }">
            <div class="entity-cell">
              <img v-if="thumbOf(row)" class="order-thumb-img" :src="thumbOf(row)" :alt="row.itemTitle" />
              <div v-else class="order-thumb-img item-thumb-img--empty"><el-icon><Tickets /></el-icon></div>
              <div class="entity-meta">
                <strong>{{ row.itemTitle }}</strong>
                <span class="mono-sub">{{ row.orderNo }}</span>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="交易双方" width="125">
          <template #default="{ row }">
            <div class="party-cell">
              <span><b>租</b> {{ row.renterNickname }}</span>
              <span><b>出</b> {{ row.ownerNickname }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="租期" width="142">
          <template #default="{ row }">
            <div class="money-cell">
              <strong>{{ formatShortDate(row.startDate) }} ~ {{ formatShortDate(row.endDate) }}</strong>
              <span class="muted-sub">共 {{ row.days || '—' }} 天</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="金额构成" width="145">
          <template #default="{ row }">
            <div class="money-cell">
              <strong>¥{{ formatMoney(row.totalAmount) }}</strong>
              <span class="muted-sub">租 ¥{{ row.rentAmount }} · 押 ¥{{ row.depositAmount }}</span>
            </div>
          </template>
        </el-table-column>
      </template>

      <!-- 分类管理 -->
      <template v-if="section === 'categories'">
        <el-table-column label="分类" min-width="200">
          <template #default="{ row }">
            <div class="entity-cell">
              <span class="cat-icon-badge">
                <el-icon :size="18"><component :is="row.icon || 'Goods'" /></el-icon>
              </span>
              <div class="entity-meta">
                <strong>{{ row.name }}</strong>
                <span class="mono-sub">{{ row.icon || '未设置图标' }}</span>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="排序权重" width="120">
          <template #default="{ row }">
            <span class="sort-pill">{{ row.sort }}</span>
          </template>
        </el-table-column>
      </template>

      <!-- 通用状态列 -->
      <el-table-column label="状态" width="115">
        <template #default="{ row }">
          <el-tag
            class="status-tag"
            :type="
              ORDER_STATUS_META[row.status]?.type ||
              ITEM_STATUS_META[row.status]?.type ||
              USER_STATUS_META[row.status]?.type ||
              (row.status === 'ENABLED' ? 'success' : 'info')
            "
            effect="light"
            size="small"
          >
            {{
              ORDER_STATUS_META[row.status]?.label ||
              ITEM_STATUS_META[row.status]?.label ||
              USER_STATUS_META[row.status]?.label ||
              (row.status === 'ENABLED' ? '启用' : '停用')
            }}
          </el-tag>
        </template>
      </el-table-column>

      <!-- 通用操作列 -->
      <el-table-column label="操作" width="124" align="right">
        <template #default="{ row }">
          <el-button
            v-if="section === 'users'"
            size="small"
            :type="row.status === 'BANNED' ? 'success' : 'danger'"
            plain
            :disabled="!canBanUser(row)"
            @click="toggle(row)"
          >{{ row.status === 'BANNED' ? '解封' : '封禁' }}</el-button>

          <el-button
            v-else-if="section === 'items'"
            size="small"
            :type="row.status === 'DELISTED' ? 'success' : 'warning'"
            plain
            @click="toggle(row)"
          >{{ row.status === 'DELISTED' ? '恢复上架' : '违规下架' }}</el-button>

          <div v-else-if="section === 'categories'" class="row-actions">
            <el-button size="small" plain @click="edit(row)">编辑</el-button>
            <el-button size="small" type="danger" plain @click="remove(row)">删除</el-button>
          </div>

          <el-button
            v-else-if="section === 'orders'"
            size="small"
            :type="row.status === 'DISPUTED' ? 'danger' : canDeduct(row.status) ? 'primary' : 'default'"
            :plain="row.status !== 'DISPUTED'"
            @click="row.status === 'DISPUTED' ? router.push({ path: '/admin/disputes', query: { orderId: row.id } }) : showOrder(row)"
          >{{ row.status === 'DISPUTED' ? '去仲裁' : canDeduct(row.status) ? '押金处理' : '查看详情' }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-if="section !== 'categories' && total > query.size"
      v-model:current-page="query.page"
      :total="total"
      :page-size="query.size"
      layout="total, prev, pager, next"
      @current-change="load"
    />
  </el-card>

  <!-- ═══════════════ 分类编辑弹窗 ═══════════════ -->
  <el-dialog v-model="dialog" :title="form.id ? '编辑分类' : '新增分类'" width="min(520px, 95vw)" class="admin-dialog">
    <el-form label-position="top">
      <el-form-item label="分类名称">
        <el-input v-model="form.name" maxlength="50" placeholder="请输入分类名称，如：摄影器材" />
      </el-form-item>

      <el-form-item label="选择图标">
        <div class="icon-picker-grid">
          <button
            v-for="ic in ICON_PRESETS"
            :key="ic"
            type="button"
            class="icon-pick-btn"
            :class="{ 'is-active': form.icon === ic }"
            :title="ic"
            @click="form.icon = ic"
          >
            <el-icon :size="18"><component :is="ic" /></el-icon>
            <span>{{ ic }}</span>
          </button>
        </div>
        <el-input v-model="form.icon" maxlength="50" placeholder="或手动输入 Element Plus 图标名" style="margin-top: 10px" />
      </el-form-item>

      <div class="dialog-two-col">
        <el-form-item label="排序权重（越小越靠前）">
          <el-input-number v-model="form.sort" :min="0" :max="9999" style="width: 100%" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="form.status" style="width: 100%">
            <el-option value="ENABLED" label="启用" />
            <el-option value="DISABLED" label="停用" />
          </el-select>
        </el-form-item>
      </div>

      <div class="dialog-footer-bar">
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存分类</el-button>
      </div>
    </el-form>
  </el-dialog>

  <!-- ═══════════════ 订单详情与争议仲裁弹窗 ═══════════════ -->
  <el-dialog v-model="orderDialog" title="订单详情与风控处理" width="min(660px, 95vw)" class="admin-dialog">
    <template v-if="order">
      <div class="order-sheet-head">
        <img v-if="thumbOf(order)" class="sheet-thumb" :src="thumbOf(order)" :alt="order.itemTitle" />
        <div class="sheet-head-body">
          <div class="sheet-title-row">
            <strong>{{ order.itemTitle }}</strong>
            <el-tag class="status-tag" size="small" :type="ORDER_STATUS_META[order.status]?.type || 'info'">
              {{ ORDER_STATUS_META[order.status]?.label || order.status }}
            </el-tag>
          </div>
          <span class="mono-sub">订单编号：{{ order.orderNo }}</span>
        </div>
      </div>

      <div class="sheet-metrics">
        <div class="sheet-metric">
          <span>租金</span>
          <strong>¥{{ formatMoney(order.rentAmount) }}</strong>
        </div>
        <div class="sheet-metric">
          <span>可扣押金</span>
          <strong>¥{{ formatMoney(order.depositAmount) }}</strong>
        </div>
        <div class="sheet-metric sheet-metric--accent">
          <span>订单总额</span>
          <strong>¥{{ formatMoney(order.totalAmount) }}</strong>
        </div>
      </div>

      <div class="sheet-info-grid">
        <div class="sheet-info-item">
          <label>租用周期</label>
          <span>{{ order.startDate }} 至 {{ order.endDate }}（共 {{ order.days }} 天）</span>
        </div>
        <div class="sheet-info-item">
          <label>交易双方</label>
          <span>租客 {{ order.renterNickname || '—' }} · 出租人 {{ order.ownerNickname || '—' }}</span>
        </div>
        <div class="sheet-info-item sheet-info-item--full">
          <label>交接 / 收货地址</label>
          <span>
            {{
              [
                order.deliveryReceiver,
                order.deliveryPhone,
                order.deliveryFullAddress || formatFullAddress(order.deliveryRegion, order.deliveryAddress) || order.itemAddress || order.itemLocation
              ]
                .filter(Boolean)
                .join(' · ') || '—'
            }}
          </span>
        </div>
      </div>

      <div v-if="order.disputeReason" class="dispute-callout">
        <el-icon :size="18"><WarningFilled /></el-icon>
        <div>
          <strong>争议说明</strong>
          <p>{{ order.disputeReason }}</p>
        </div>
      </div>

      <div v-if="canDeduct(order.status) && maxDeposit > 0" class="action-panel action-panel--danger">
        <div class="action-panel-title">押金扣款赔付</div>
        <el-form label-position="top">
          <el-form-item label="扣款金额（不超过剩余可扣押金）">
            <el-input-number v-model="deduction.amount" :min="0.01" :max="maxDeposit" :precision="2" />
          </el-form-item>
          <el-form-item label="扣款原因（必填，最多 240 字）">
            <el-input v-model="deduction.reason" type="textarea" :rows="2" maxlength="240" show-word-limit placeholder="请说明定损依据或赔付理由" />
          </el-form-item>
          <el-button type="danger" @click="deduct">确认扣款赔付出租人</el-button>
        </el-form>
      </div>
      <p v-else-if="canDeduct(order.status)" class="sheet-note">该订单押金为 0，无需扣款。</p>
      <p v-else class="sheet-note">仅租用中、待验收、已逾期或争议中的订单允许押金扣款。</p>

      <div v-if="order.status === 'DISPUTED'" class="action-panel action-panel--resolve">
        <div class="action-panel-title">争议仲裁结单</div>
        <el-form label-position="top">
          <el-form-item label="仲裁结单说明（选填）">
            <el-input
              v-model="resolveRemark"
              type="textarea"
              :rows="2"
              maxlength="240"
              show-word-limit
              placeholder="如：已扣赔 80 元，退还剩余押金并完结订单"
            />
          </el-form-item>
          <el-button type="primary" @click="resolveDispute">仲裁结单（结算并释放物品）</el-button>
        </el-form>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
/* ── 实时状态标签 ── */
.live-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 24px;
  padding: 0 10px;
  border-radius: 999px;
  background: var(--tone-emerald-bg);
  color: #059669;
  font-size: 11.5px;
  font-weight: 700;
}

.live-pill i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--tone-emerald);
  box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.22);
}

/* ── Bento Grid 现代运营驾驶舱 ── */
.bento-overview {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.bento-error-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 16px;
  border-radius: 12px;
  background: #fff5f5;
  border: 1px solid #fecaca;
  color: #b91c1c;
  font-size: 13px;
  font-weight: 600;
}

.bento-error-bar > span {
  display: inline-flex;
  align-items: center;
  gap: 7px;
}

.bento-kpi-row {
  display: grid;
  grid-template-columns: 1.25fr repeat(3, minmax(0, 1fr));
  gap: 14px;
}

.bento-kpi {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 12px;
  padding: 18px 20px;
  border-radius: 16px;
  background: #fff;
  border: 1px solid #eaedf3;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03);
  cursor: pointer;
  transition: transform 0.16s ease, border-color 0.16s ease, box-shadow 0.16s ease;
}

.bento-kpi:hover {
  transform: translateY(-2px);
  border-color: #d5dce8;
  box-shadow: 0 8px 20px rgba(15, 23, 42, 0.05);
}

.bento-kpi--hero {
  background: linear-gradient(145deg, #fff6f9 0%, #ffffff 62%);
  border-color: #ffd8e4;
}

.bento-kpi--hero:hover {
  border-color: #fda4bd;
}

.bento-kpi-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.bento-kpi-label {
  font-size: 12.5px;
  font-weight: 700;
  color: var(--muted);
}

.bento-kpi-badge {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.bento-kpi-badge--brand { background: #ffe4ec; color: #d60d43; }
.bento-kpi-badge--blue { background: #eff6ff; color: #2563eb; }
.bento-kpi-badge--amber { background: #fffbeb; color: #d97706; }
.bento-kpi-badge--indigo { background: #eef2ff; color: #4f46e5; }
.bento-kpi-badge--slate { background: #f1f5f9; color: #64748b; }

.bento-kpi-hero-body {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
}

.bento-kpi-metric-line {
  display: flex;
  align-items: baseline;
  gap: 6px;
}

.bento-kpi-value {
  font-family: var(--font-display);
  font-size: 28px;
  font-weight: 900;
  letter-spacing: -0.03em;
  line-height: 1.1;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.bento-kpi-value--brand {
  color: var(--brand);
}

.bento-kpi-unit {
  font-size: 12px;
  font-weight: 600;
  color: var(--subtle);
  font-variant-numeric: tabular-nums;
}

.kpi-sparkline {
  width: 112px;
  height: 36px;
  flex: none;
  overflow: visible;
}

.bento-kpi-foot {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12px;
  color: var(--subtle);
  font-variant-numeric: tabular-nums;
}

.bento-kpi-foot b {
  color: var(--ink);
  font-weight: 700;
}

.foot-dot {
  color: #cbd5e1;
}

.bento-kpi-meter {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.bento-meter-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 11.5px;
  color: var(--subtle);
}

.bento-meter-meta b {
  color: var(--ink);
  font-weight: 800;
  font-variant-numeric: tabular-nums;
}

.bento-meter-track {
  height: 6px;
  border-radius: 999px;
  background: #eff2f7;
  overflow: hidden;
}

.bento-meter-fill {
  display: block;
  height: 100%;
  border-radius: 999px;
  transition: width 0.35s ease;
}

.bento-meter-fill--blue { background: linear-gradient(90deg, #3b82f6, #60a5fa); }
.bento-meter-fill--emerald { background: linear-gradient(90deg, #10b981, #34d399); }
.bento-meter-fill--indigo { background: linear-gradient(90deg, #6366f1, #818cf8); }

/* ── 12 列非对称 Bento 网格 ── */
.bento-grid-12 {
  display: grid;
  grid-template-columns: repeat(12, minmax(0, 1fr));
  gap: 16px;
  align-items: stretch;
}

.bento-span-8 { grid-column: span 8; }
.bento-span-7 { grid-column: span 7; }
.bento-span-5 { grid-column: span 5; }
.bento-span-4 { grid-column: span 4; }

.bento-card {
  display: flex;
  flex-direction: column;
  padding: 20px 22px;
  border-radius: 16px;
  background: #fff;
  border: 1px solid #eaedf3;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03);
}

.bento-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.bento-card-head h2 {
  margin: 0;
  font-size: 15.5px;
  font-weight: 800;
  color: var(--ink);
  letter-spacing: -0.01em;
}

.bento-card-head p {
  margin: 3px 0 0;
  font-size: 12px;
  color: var(--subtle);
}

/* ── 分段胶囊切换器（Linear/Shadcn 风格） ── */
.seg-control {
  display: inline-flex;
  align-items: center;
  padding: 3px;
  border-radius: 10px;
  background: #f3f5f9;
  border: 1px solid #e9edf4;
  flex: none;
}

.seg-btn {
  height: 26px;
  padding: 0 11px;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: var(--muted);
  font-family: inherit;
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.14s ease;
  white-space: nowrap;
}

.seg-btn:hover {
  color: var(--ink);
}

.seg-btn.is-active {
  background: #fff;
  color: var(--ink);
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.08);
}

.seg-control--compact .seg-btn {
  height: 24px;
  padding: 0 9px;
  font-size: 11.5px;
}

/* ── 近 14 天趋势面积图 ── */
.trend-summary-bar {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  padding: 10px 14px;
  border-radius: 12px;
  background: #f8f9fc;
  border: 1px solid #eef1f6;
  margin-bottom: 14px;
}

.trend-stat {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.trend-stat span {
  font-size: 11px;
  font-weight: 600;
  color: var(--subtle);
}

.trend-stat strong {
  font-size: 14px;
  font-weight: 800;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.trend-stage {
  position: relative;
  flex: 1;
  min-height: 210px;
}

.trend-svg {
  width: 100%;
  height: auto;
  display: block;
  overflow: visible;
}

.chart-axis-text {
  fill: #94a3b8;
  font-size: 11px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.chart-axis-text.is-active {
  fill: var(--ink);
  font-weight: 800;
}

.trend-tooltip {
  position: absolute;
  top: 4px;
  transform: translateX(-50%);
  z-index: 4;
  min-width: 152px;
  padding: 9px 12px;
  border-radius: 11px;
  background: rgba(17, 24, 39, 0.94);
  color: #fff;
  box-shadow: 0 10px 24px rgba(15, 23, 42, 0.22);
  pointer-events: none;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.trend-tooltip-date {
  font-size: 11px;
  font-weight: 700;
  color: #cbd5e1;
  font-variant-numeric: tabular-nums;
}

.trend-tooltip-row {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
}

.trend-tooltip-row i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex: none;
}

.trend-tooltip-row span {
  color: #e2e8f0;
  flex: 1;
}

.trend-tooltip-row strong {
  font-weight: 800;
  font-variant-numeric: tabular-nums;
}

.trend-empty-badge {
  position: absolute;
  left: 50%;
  top: 44%;
  transform: translate(-50%, -50%);
  padding: 5px 12px;
  border-radius: 999px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  font-size: 12px;
  color: var(--subtle);
  pointer-events: none;
}

/* ── 风控待办中心 Action Queue ── */
.bento-queue-card {
  justify-content: space-between;
}

.queue-status-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 24px;
  padding: 0 10px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 700;
  white-space: nowrap;
}

.queue-status-pill i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.queue-status-pill.is-pending {
  background: #fff1f5;
  color: #d60d43;
}

.queue-status-pill.is-pending i {
  background: #fe1251;
}

.queue-status-pill.is-clear {
  background: #ecfdf5;
  color: #059669;
}

.queue-status-pill.is-clear i {
  background: #10b981;
}

.queue-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex: 1;
}

.queue-row {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 11px 12px;
  border-radius: 12px;
  border: 1px solid #edf0f5;
  background: #fafbfd;
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.15s ease;
}

.queue-row:hover {
  background: #fff;
  border-color: #cbd5e1;
  transform: translateX(2px);
}

.queue-row.has-count.queue-row--amber { background: #fffdf5; border-color: #fde68a; }
.queue-row.has-count.queue-row--indigo { background: #f8f9ff; border-color: #c7d2fe; }
.queue-row.has-count.queue-row--rose,
.queue-row.has-count.queue-row--red { background: #fff7f7; border-color: #fecaca; }

.queue-icon {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: grid;
  place-items: center;
  flex: none;
}

.queue-icon--amber { background: #fef3c7; color: #d97706; }
.queue-icon--indigo { background: #e0e7ff; color: #4f46e5; }
.queue-icon--rose { background: #ffe4e6; color: #e11d48; }
.queue-icon--red { background: #fee2e2; color: #dc2626; }

.queue-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.queue-body strong {
  font-size: 13px;
  font-weight: 700;
  color: var(--ink);
}

.queue-body span {
  font-size: 11.5px;
  color: var(--subtle);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.queue-count {
  min-width: 26px;
  height: 24px;
  padding: 0 8px;
  border-radius: 999px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12.5px;
  font-weight: 800;
  background: #1e293b;
  color: #fff;
  font-variant-numeric: tabular-nums;
}

.queue-row--amber.has-count .queue-count { background: #d97706; }
.queue-row--indigo.has-count .queue-count { background: #4f46e5; }
.queue-row--rose.has-count .queue-count,
.queue-row--red.has-count .queue-count { background: #dc2626; }

.queue-count.is-zero {
  background: #eef1f6;
  color: #94a3b8;
}

.queue-chevron {
  color: #b6c0d2;
  transition: transform 0.15s ease, color 0.15s ease;
}

.queue-row:hover .queue-chevron {
  transform: translateX(2px);
  color: var(--ink);
}

.queue-shortcuts {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px dashed #eaedf3;
}

.shortcut-btn {
  height: 34px;
  border-radius: 10px;
  border: 1px solid #e5e9f2;
  background: #fff;
  color: var(--muted);
  font-family: inherit;
  font-size: 12px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  cursor: pointer;
  transition: all 0.14s ease;
}

.shortcut-btn:hover {
  border-color: var(--brand);
  color: var(--brand);
  background: #fff5f8;
}

/* ── 品类水平条形分布图 ── */
.cat-bar-list {
  display: flex;
  flex-direction: column;
  gap: 13px;
}

.cat-bar-row {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 5px 7px;
  margin: -5px -7px;
  border-radius: 10px;
  cursor: pointer;
  transition: background-color 0.14s ease;
}

.cat-bar-row:hover {
  background: #f8f9fc;
}

.cat-bar-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12.5px;
}

.cat-bar-name {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-weight: 700;
  color: var(--ink);
}

.cat-bar-name i {
  width: 8px;
  height: 8px;
  border-radius: 3px;
  flex: none;
}

.cat-bar-nums {
  font-size: 11.5px;
  color: var(--subtle);
  font-variant-numeric: tabular-nums;
}

.cat-bar-nums b {
  color: var(--ink);
  font-weight: 800;
}

.cat-bar-track {
  position: relative;
  height: 8px;
  border-radius: 999px;
  background: #eff2f7;
  overflow: hidden;
}

.cat-bar-total,
.cat-bar-active {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  border-radius: 999px;
}

.cat-bar-total {
  background: #dce3ee;
}

.cat-bar-active {
  transition: width 0.3s ease;
}

/* ── 环形图与图例 ── */
.panel-link {
  font-size: 12.5px;
  font-weight: 700;
  color: var(--brand);
  text-decoration: none;
  white-space: nowrap;
}

.panel-link:hover {
  text-decoration: underline;
}

.donut-layout {
  display: flex;
  align-items: center;
  gap: 20px;
}

.donut-box {
  position: relative;
  width: 156px;
  height: 156px;
  flex: none;
}

.donut-svg {
  width: 100%;
  height: 100%;
  display: block;
}

.donut-center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  pointer-events: none;
  text-align: center;
  padding: 0 14px;
}

.donut-center strong {
  font-family: var(--font-display);
  font-size: 26px;
  font-weight: 900;
  line-height: 1.1;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.donut-center span {
  font-size: 11px;
  font-weight: 700;
  color: var(--subtle);
  margin-top: 3px;
}

.status-legend {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.legend-row {
  display: grid;
  grid-template-columns: 9px 70px 1fr 24px 34px;
  align-items: center;
  gap: 7px;
  font-size: 12.5px;
  padding: 4px 6px;
  border-radius: 8px;
  cursor: pointer;
  transition: background-color 0.14s ease;
}

.legend-row:hover,
.legend-row.is-highlighted {
  background: #f4f6fa;
}

.legend-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.legend-name {
  font-weight: 600;
  color: var(--ink);
  white-space: nowrap;
}

.legend-track {
  height: 6px;
  border-radius: 999px;
  background: #eef1f6;
  overflow: hidden;
}

.legend-track i {
  display: block;
  height: 100%;
  border-radius: 999px;
}

.legend-count {
  font-weight: 800;
  text-align: right;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.legend-pct {
  font-size: 11px;
  color: var(--subtle);
  text-align: right;
  font-variant-numeric: tabular-nums;
}

/* ── 实时订单列表 ── */
.orders-head-right {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.recent-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.recent-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 9px 10px;
  border-radius: 12px;
  border: 1px solid transparent;
  cursor: pointer;
  transition: all 0.14s ease;
}

.recent-row:hover {
  background: #f8f9fc;
  border-color: #e8ecf4;
}

.recent-thumb {
  width: 42px;
  height: 42px;
  border-radius: 10px;
  object-fit: cover;
  background: #f3f5f8;
  border: 1px solid var(--line);
  flex: none;
}

.recent-thumb--empty {
  display: grid;
  place-items: center;
  color: var(--subtle);
}

.recent-main {
  flex: 1;
  min-width: 0;
}

.recent-title-line {
  display: flex;
  align-items: center;
  gap: 8px;
}

.recent-title-line strong {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.recent-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 3px;
  font-size: 12px;
  color: var(--subtle);
}

.recent-amount {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  flex: none;
}

.recent-amount strong {
  font-size: 13.5px;
  font-weight: 800;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.recent-amount span {
  font-size: 11.5px;
  color: var(--subtle);
}

.recent-chevron {
  color: #cbd5e1;
  flex: none;
  transition: transform 0.14s ease, color 0.14s ease;
}

.recent-row:hover .recent-chevron {
  transform: translateX(2px);
  color: var(--ink);
}

/* ── 表格单元格增强 ── */
.quick-chip {
  height: 32px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid #fecaca;
  background: #fff5f5;
  color: #dc2626;
  font-family: inherit;
  font-size: 12.5px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.15s ease;
}

.quick-chip:hover {
  background: #fee2e2;
}

.quick-chip.is-active {
  background: #dc2626;
  border-color: #dc2626;
  color: #fff;
}

.mono-id {
  font-family: var(--font-mono);
  font-size: 12px;
  font-weight: 700;
  color: var(--subtle);
}

.mono-sub {
  font-family: var(--font-mono);
  font-size: 11.5px;
  color: var(--subtle);
}

.entity-cell {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.entity-meta {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.entity-meta strong {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.entity-meta > span {
  font-size: 12px;
  color: var(--subtle);
}

.user-avatar-img {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  object-fit: cover;
  background: #fff;
  border: 1.5px solid var(--line);
  display: block;
  flex: none;
}

.user-avatar-img--admin {
  border-color: #fda4bd;
}

.role-pill {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 9px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 700;
}

.role-pill--admin { background: var(--tone-indigo-bg); color: #4f46e5; }
.role-pill--user { background: var(--tone-slate-bg); color: var(--tone-slate); }

.money-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-variant-numeric: tabular-nums;
}

.money-cell strong {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink);
}

.money-cell strong small {
  font-size: 11px;
  font-weight: 500;
  color: var(--subtle);
}

.frozen-sub {
  font-size: 11.5px;
  color: #d97706;
  font-weight: 600;
}

.muted-sub {
  font-size: 11.5px;
  color: var(--subtle);
}

.credit-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}

.credit-score {
  font-size: 13px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
  min-width: 26px;
}

.credit-score--high { color: #059669; }
.credit-score--mid { color: #d97706; }
.credit-score--low { color: #dc2626; }

.credit-bar {
  flex: 1;
  height: 6px;
  border-radius: 999px;
  background: #edf0f5;
  overflow: hidden;
  max-width: 68px;
}

.credit-bar i {
  display: block;
  height: 100%;
  border-radius: 999px;
}

.credit-fill--high { background: #10b981; }
.credit-fill--mid { background: #f59e0b; }
.credit-fill--low { background: #ef4444; }

.date-cell {
  font-size: 12.5px;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
}

.item-thumb-img {
  width: 48px;
  height: 48px;
  border-radius: 10px;
  border: 1px solid var(--line);
  background: #f4f6f9;
  flex: none;
  overflow: hidden;
}

.order-thumb-img {
  width: 44px;
  height: 44px;
  border-radius: 10px;
  object-fit: cover;
  border: 1px solid var(--line);
  background: #f4f6f9;
  flex: none;
}

.item-thumb-img--empty {
  display: grid;
  place-items: center;
  color: var(--subtle);
}

.sub-badges {
  display: flex;
  align-items: center;
  gap: 5px;
  flex-wrap: wrap;
}

.soft-pill {
  display: inline-flex;
  align-items: center;
  height: 19px;
  padding: 0 7px;
  border-radius: 5px;
  background: var(--brand-soft);
  color: var(--brand-deep);
  font-size: 11px;
  font-weight: 600;
}

.soft-pill--muted {
  background: #f1f4f9;
  color: var(--muted);
}

.heat-cell,
.party-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 12px;
  color: var(--muted);
}

.party-cell b {
  display: inline-grid;
  place-items: center;
  width: 17px;
  height: 17px;
  border-radius: 4px;
  background: #eef2f7;
  color: #465066;
  font-size: 10.5px;
  margin-right: 4px;
}

.cat-icon-badge {
  width: 38px;
  height: 38px;
  border-radius: 11px;
  background: linear-gradient(135deg, #fff1f5, #eef2ff);
  border: 1px solid var(--line);
  color: var(--brand);
  display: grid;
  place-items: center;
  flex: none;
}

.sort-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 34px;
  height: 24px;
  padding: 0 8px;
  border-radius: 7px;
  background: #f1f4f9;
  color: var(--ink);
  font-size: 12.5px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.row-actions {
  display: inline-flex;
  gap: 6px;
}

/* ── 分类弹窗图标选择器 ── */
.icon-picker-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  width: 100%;
}

.icon-pick-btn {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 9px 4px;
  border-radius: 10px;
  border: 1px solid #e2e7f0;
  background: #f8fafc;
  color: #475569;
  font-family: inherit;
  font-size: 10.5px;
  cursor: pointer;
  transition: all 0.14s ease;
}

.icon-pick-btn:hover {
  border-color: #cbd5e1;
  background: #fff;
  color: #181c25;
}

.icon-pick-btn.is-active {
  border-color: #fe1251;
  background: #fff1f5;
  color: #fe1251;
  font-weight: 700;
}

.dialog-two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

.dialog-footer-bar {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 8px;
}

/* ── 订单详情弹窗 ── */
.order-sheet-head {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px;
  border-radius: 14px;
  background: #f8f9fc;
  border: 1px solid #eaedf2;
  margin-bottom: 14px;
}

.sheet-thumb {
  width: 56px;
  height: 56px;
  border-radius: 12px;
  object-fit: cover;
  border: 1px solid #e2e7f0;
  background: #fff;
  flex: none;
}

.sheet-head-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.sheet-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.sheet-title-row strong {
  font-size: 15px;
  font-weight: 800;
  color: #181c25;
}

.sheet-metrics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 14px;
}

.sheet-metric {
  padding: 12px 14px;
  border-radius: 12px;
  border: 1px solid #eaedf2;
  background: #fff;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.sheet-metric span {
  font-size: 12px;
  color: #6b7488;
}

.sheet-metric strong {
  font-size: 18px;
  font-weight: 800;
  color: #181c25;
  font-variant-numeric: tabular-nums;
}

.sheet-metric--accent {
  background: #fff1f5;
  border-color: #ffd6e2;
}

.sheet-metric--accent strong {
  color: #d60d43;
}

.sheet-info-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px 16px;
  padding: 14px 16px;
  border-radius: 12px;
  background: #f8f9fc;
  margin-bottom: 16px;
}

.sheet-info-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.sheet-info-item--full {
  grid-column: 1 / -1;
}

.sheet-info-item label {
  font-size: 11.5px;
  font-weight: 700;
  color: #8892a6;
}

.sheet-info-item span {
  font-size: 13px;
  color: #181c25;
  line-height: 1.5;
}

.dispute-callout {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 12px 14px;
  border-radius: 12px;
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #b91c1c;
  margin-bottom: 16px;
}

.dispute-callout strong {
  font-size: 13px;
  display: block;
  margin-bottom: 2px;
}

.dispute-callout p {
  margin: 0;
  font-size: 13px;
  line-height: 1.55;
}

.action-panel {
  padding: 16px;
  border-radius: 14px;
  border: 1px solid #eaedf2;
  background: #fafbfd;
  margin-top: 14px;
}

.action-panel--danger {
  border-color: #fee2e2;
  background: #fffafa;
}

.action-panel--resolve {
  border-color: #dbeafe;
  background: #f8fbff;
}

.action-panel-title {
  font-size: 14px;
  font-weight: 800;
  color: #181c25;
  margin-bottom: 12px;
}

.sheet-note {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: #8892a6;
}

@media (max-width: 1080px) {
  .bento-kpi-row {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .bento-span-8,
  .bento-span-7,
  .bento-span-5,
  .bento-span-4 {
    grid-column: span 12;
  }
}

@media (max-width: 780px) {
  .bento-kpi-row,
  .trend-summary-bar,
  .sheet-metrics,
  .sheet-info-grid,
  .dialog-two-col {
    grid-template-columns: 1fr;
  }
  .bento-card-head {
    flex-direction: column;
    align-items: stretch;
  }
  .donut-layout {
    flex-direction: column;
    align-items: stretch;
  }
  .donut-box {
    margin: 0 auto;
  }
}
</style>
