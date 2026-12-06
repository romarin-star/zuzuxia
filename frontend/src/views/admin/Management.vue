<script setup>
import { ref, reactive, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import request from '@/api/request'
import { useUserStore } from '@/stores/user'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ORDER_STATUS_META, ACTIVE_ORDER_STATUS_KEYS, ITEM_STATUS_META, USER_STATUS_META, formatFullAddress } from '@/utils/constants'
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

function userInitial(row) {
  const name = (row?.nickname || row?.username || '?').trim()
  return name.slice(0, 1).toUpperCase()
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

/** 概览 SVG 环形图切片计算 */
const DONUT_R = 66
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

const kpiCards = computed(() => [
  {
    key: 'totalRentAmount',
    label: '已结算租金',
    value: `¥${formatMoney(stats.value.totalRentAmount)}`,
    sub: '已完成订单累计结算',
    icon: 'Wallet',
    tone: 'hero'
  },
  {
    key: 'userCount',
    label: '注册用户',
    value: stats.value.userCount ?? '—',
    sub: '平台实名信用用户',
    icon: 'User',
    tone: 'indigo',
    to: '/admin/users'
  },
  {
    key: 'itemCount',
    label: '物品总数',
    value: stats.value.itemCount ?? '—',
    sub: '全品类在库与待审',
    icon: 'Goods',
    tone: 'violet',
    to: '/admin/items'
  },
  {
    key: 'orderCount',
    label: '累计订单',
    value: stats.value.orderCount ?? '—',
    sub: '历史及当前租借单',
    icon: 'Tickets',
    tone: 'blue',
    to: '/admin/orders'
  },
  {
    key: 'activeOrderCount',
    label: '进行中订单',
    value: stats.value.activeOrderCount ?? '—',
    sub: '履约中与待处理单',
    icon: 'Clock',
    tone: 'amber',
    to: '/admin/orders'
  }
])

async function load() {
  const target = section.value
  const seq = ++loadSeq
  busy.value = true
  try {
    if (target === 'stats') {
      const [s, recent, pendingItems, pendingReals, disputed] = await Promise.all([
        request.get('/admin/stats'),
        request.get('/admin/orders', { params: { page: 1, size: 6 }, silent: true }).catch(() => ({ list: [] })),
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
  } catch {} finally {
    if (seq === loadSeq) busy.value = false
  }
}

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

  <!-- ═══════════════ 概览工作台 ═══════════════ -->
  <template v-if="section === 'stats'">
    <!-- 5 张语义化 KPI 卡 -->
    <section v-loading="busy" class="kpi-grid">
      <div
        v-for="card in kpiCards"
        :key="card.key"
        class="kpi-card"
        :class="[`kpi-card--${card.tone}`, { 'is-clickable': !!card.to }]"
        @click="card.to && router.push(card.to)"
      >
        <div class="kpi-top">
          <span class="kpi-label">{{ card.label }}</span>
          <span class="kpi-icon" :class="`kpi-icon--${card.tone}`">
            <el-icon :size="18"><component :is="card.icon" /></el-icon>
          </span>
        </div>
        <strong class="kpi-value">{{ card.value }}</strong>
        <span class="kpi-sub">{{ card.sub }}</span>
      </div>
    </section>

    <!-- 3 项待办快捷入口 -->
    <section class="todo-strip">
      <button type="button" class="todo-tile" :class="{ 'has-alert': pendingCounts.items > 0 }" @click="router.push({ path: '/admin/audits', query: { tab: 'items' } })">
        <span class="todo-icon todo-icon--amber"><el-icon :size="18"><Box /></el-icon></span>
        <span class="todo-body">
          <strong>待审核物品</strong>
          <span>新发布待核验上架</span>
        </span>
        <strong class="todo-num">{{ pendingCounts.items }}</strong>
        <el-icon class="todo-arrow"><ArrowRight /></el-icon>
      </button>

      <button type="button" class="todo-tile" :class="{ 'has-alert': pendingCounts.realnames > 0 }" @click="router.push({ path: '/admin/audits', query: { tab: 'realnames' } })">
        <span class="todo-icon todo-icon--indigo"><el-icon :size="18"><Postcard /></el-icon></span>
        <span class="todo-body">
          <strong>待审实名认证</strong>
          <span>身份资料等待核验</span>
        </span>
        <strong class="todo-num">{{ pendingCounts.realnames }}</strong>
        <el-icon class="todo-arrow"><ArrowRight /></el-icon>
      </button>

      <button type="button" class="todo-tile" :class="{ 'has-danger': pendingCounts.disputed > 0 }" @click="router.push({ path: '/admin/orders', query: { status: 'DISPUTED' } })">
        <span class="todo-icon todo-icon--rose"><el-icon :size="18"><Warning /></el-icon></span>
        <span class="todo-body">
          <strong>争议待仲裁订单</strong>
          <span>需要介入定损或结单</span>
        </span>
        <strong class="todo-num">{{ pendingCounts.disputed }}</strong>
        <el-icon class="todo-arrow"><ArrowRight /></el-icon>
      </button>
    </section>

    <!-- 双栏分析面板：左 环形分布图 / 右 最新订单动态 -->
    <section class="dashboard-grid">
      <el-card class="panel-card">
        <div class="panel-head">
          <div>
            <h2>订单状态分布</h2>
            <p>按当前全部订单状态实时统计占比</p>
          </div>
          <span class="panel-tag">共 {{ stats.orderCount ?? 0 }} 笔</span>
        </div>

        <div v-if="statusChartRows.length" class="donut-layout">
          <div class="donut-box">
            <svg viewBox="0 0 168 168" class="donut-svg" aria-label="订单状态环形图">
              <circle cx="84" cy="84" :r="DONUT_R" fill="none" stroke="#eef1f6" stroke-width="18" />
              <circle
                v-for="seg in statusChartRows"
                :key="seg.status"
                cx="84"
                cy="84"
                :r="DONUT_R"
                fill="none"
                :stroke="seg.color"
                stroke-width="18"
                stroke-linecap="butt"
                :stroke-dasharray="seg.dashArray"
                :stroke-dashoffset="seg.dashOffset"
                transform="rotate(-90 84 84)"
              />
            </svg>
            <div class="donut-center">
              <strong>{{ stats.orderCount ?? 0 }}</strong>
              <span>总订单</span>
            </div>
          </div>

          <div class="status-legend">
            <div
              v-for="row in statusChartRows"
              :key="row.status"
              class="legend-row"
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
        <el-empty v-else description="暂无订单统计数据" :image-size="72" />
      </el-card>

      <el-card class="panel-card">
        <div class="panel-head">
          <div>
            <h2>最新订单动态</h2>
            <p>点击任意订单可直接查看详情或处理押金</p>
          </div>
          <router-link class="panel-link" to="/admin/orders">查看全部 →</router-link>
        </div>

        <div v-if="recentOrders.length" class="recent-list">
          <div
            v-for="o in recentOrders"
            :key="o.id"
            class="recent-row"
            @click="showOrder(o)"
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
          </div>
        </div>
        <el-empty v-else description="暂无最新订单" :image-size="72" />
      </el-card>
    </section>
  </template>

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
              <span class="avatar-chip" :class="{ 'avatar-chip--admin': row.role === 'ADMIN' }">{{ userInitial(row) }}</span>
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
      <el-table-column label="操作" width="132" align="right" fixed="right">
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
            @click="showOrder(row)"
          >{{ row.status === 'DISPUTED' ? '争议仲裁' : canDeduct(row.status) ? '押金处理' : '查看详情' }}</el-button>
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

/* ── KPI 网格 ── */
.kpi-grid {
  display: grid;
  grid-template-columns: 1.35fr repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}

.kpi-card {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 20px 22px;
  border-radius: 16px;
  background: #fff;
  border: 1px solid var(--line);
  box-shadow: var(--shadow-card);
  transition: transform 0.16s ease, box-shadow 0.16s ease, border-color 0.16s ease;
}

.kpi-card.is-clickable {
  cursor: pointer;
}

.kpi-card.is-clickable:hover {
  transform: translateY(-2px);
  box-shadow: var(--shadow-card-hover);
  border-color: #d0d7e5;
}

.kpi-card--hero {
  background: linear-gradient(135deg, #fff5f8 0%, #ffffff 68%);
  border-color: #ffd4e0;
  color: var(--ink);
}

.kpi-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.kpi-label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--muted);
}

.kpi-card--hero .kpi-label {
  color: var(--brand-deep);
}

.kpi-icon {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: grid;
  place-items: center;
  flex: none;
}

.kpi-icon--hero { background: var(--brand-soft); color: var(--brand); }
.kpi-icon--indigo { background: var(--tone-indigo-bg); color: var(--tone-indigo); }
.kpi-icon--violet { background: var(--tone-violet-bg); color: var(--tone-violet); }
.kpi-icon--blue { background: var(--tone-blue-bg); color: var(--tone-blue); }
.kpi-icon--amber { background: var(--tone-amber-bg); color: #d97706; }

.kpi-value {
  font-family: var(--font-display);
  font-size: 28px;
  font-weight: 900;
  letter-spacing: -0.03em;
  line-height: 1.15;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.kpi-card--hero .kpi-value {
  color: var(--brand);
}

.kpi-sub {
  font-size: 12px;
  color: var(--subtle);
}

.kpi-card--hero .kpi-sub {
  color: var(--muted);
}

/* ── 待办快捷条 ── */
.todo-strip {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 14px;
  margin-bottom: 18px;
}

.todo-tile {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 15px 18px;
  border-radius: 14px;
  border: 1px solid var(--line);
  background: #fff;
  box-shadow: var(--shadow-card);
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.16s ease;
}

.todo-tile:hover {
  transform: translateY(-1px);
  border-color: #cbd4e3;
  box-shadow: var(--shadow-card-hover);
}

.todo-tile.has-alert {
  border-color: #fde68a;
  background: linear-gradient(90deg, #fffdf5 0%, #ffffff 60%);
}

.todo-tile.has-danger {
  border-color: #fecaca;
  background: linear-gradient(90deg, #fff7f7 0%, #ffffff 60%);
}

.todo-icon {
  width: 38px;
  height: 38px;
  border-radius: 11px;
  display: grid;
  place-items: center;
  flex: none;
}

.todo-icon--amber { background: var(--tone-amber-bg); color: #d97706; }
.todo-icon--indigo { background: var(--tone-indigo-bg); color: var(--tone-indigo); }
.todo-icon--rose { background: var(--tone-rose-bg); color: var(--tone-rose); }

.todo-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.todo-body strong {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink);
}

.todo-body span {
  font-size: 12px;
  color: var(--subtle);
}

.todo-num {
  font-family: var(--font-display);
  font-size: 22px;
  font-weight: 900;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.todo-tile.has-alert .todo-num { color: #d97706; }
.todo-tile.has-danger .todo-num { color: #dc2626; }

.todo-arrow {
  color: #b4bdd0;
  transition: transform 0.16s ease, color 0.16s ease;
}

.todo-tile:hover .todo-arrow {
  transform: translateX(3px);
  color: var(--ink);
}

/* ── 双栏分析区 ── */
.dashboard-grid {
  display: grid;
  grid-template-columns: 1.05fr 1fr;
  gap: 16px;
  align-items: start;
}

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 18px;
}

.panel-head h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 800;
  color: var(--ink);
}

.panel-head p {
  margin: 3px 0 0;
  font-size: 12.5px;
  color: var(--subtle);
}

.panel-tag {
  padding: 3px 10px;
  border-radius: 999px;
  background: #f1f4f9;
  color: var(--muted);
  font-size: 12px;
  font-weight: 700;
  white-space: nowrap;
}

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

/* ── 环形图与图例 ── */
.donut-layout {
  display: flex;
  align-items: center;
  gap: 24px;
}

.donut-box {
  position: relative;
  width: 168px;
  height: 168px;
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
}

.donut-center strong {
  font-family: var(--font-display);
  font-size: 28px;
  font-weight: 900;
  line-height: 1.1;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.donut-center span {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--subtle);
  margin-top: 2px;
}

.status-legend {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.legend-row {
  display: grid;
  grid-template-columns: 10px 76px 1fr 28px 36px;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  padding: 4px 6px;
  border-radius: 8px;
  cursor: pointer;
  transition: background-color 0.14s ease;
}

.legend-row:hover {
  background: #f4f6f9;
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
  height: 7px;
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
  font-size: 11.5px;
  color: var(--subtle);
  text-align: right;
  font-variant-numeric: tabular-nums;
}

/* ── 最新订单列表 ── */
.recent-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.recent-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 9px 10px;
  border-radius: 12px;
  border: 1px solid transparent;
  cursor: pointer;
  transition: all 0.15s ease;
}

.recent-row:hover {
  background: #f8f9fc;
  border-color: var(--line);
}

.recent-thumb {
  width: 44px;
  height: 44px;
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

.avatar-chip {
  width: 36px;
  height: 36px;
  border-radius: 10px;
  background: #eef2ff;
  color: #4f46e5;
  font-size: 14px;
  font-weight: 800;
  display: grid;
  place-items: center;
  flex: none;
}

.avatar-chip--admin {
  background: linear-gradient(135deg, #fe1251, #ff5d88);
  color: #fff;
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

@media (max-width: 1180px) {
  .kpi-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .dashboard-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 780px) {
  .kpi-grid,
  .todo-strip,
  .sheet-metrics,
  .sheet-info-grid,
  .dialog-two-col {
    grid-template-columns: 1fr;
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
