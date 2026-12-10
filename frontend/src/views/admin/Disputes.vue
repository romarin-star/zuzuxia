<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/api/request'
import { ORDER_STATUS_META, avatarUrl, formatFullAddress } from '@/utils/constants'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const route = useRoute()
const router = useRouter()

/** 队列筛选：pending=待仲裁 | resolved=已结单 | all=全部 */
const tab = ref('pending')
const keyword = ref('')
const page = ref(1)
const size = 12

const list = ref([])
const total = ref(0)
const listBusy = ref(false)
const counts = ref({ pending: 0, resolved: 0, all: 0 })

const selectedId = ref(null)
const detail = ref(null)
const detailBusy = ref(false)
const acting = ref('')

/** 右侧常驻裁决台模式：deduct=押金定损赔付 | resolve=最终仲裁结单 */
const actionTab = ref('deduct')
const deduction = reactive({ amount: 0, reason: '' })
const resolveRemark = ref('')

const DEDUCT_PRESETS = [
  '外观划痕定损赔付',
  '随机配件遗失赔付',
  '功能损坏维修费用',
  '污损清洁处理费'
]

const RESOLVE_PRESETS = [
  '已完成押金定损赔付，退还剩余押金并完结订单',
  '核实无实质损坏，全额退还押金并完结订单',
  '双方协商达成一致，按约定完成结算并释放物品'
]

let listSeq = 0
let detailSeq = 0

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

function thumbOf(row) {
  const raw = row?.coverImage || row?.itemFirstImage
  if (raw && !String(raw).startsWith('/uploads/demo/')) return raw
  return itemArt(row, []) || itemFallbackArt(row, []) || ''
}

function onAvatarError(e) {
  const img = e?.target
  if (img && !img.dataset.fallbackApplied) {
    img.dataset.fallbackApplied = '1'
    img.src = avatarUrl('')
  }
}

function emitBadgeRefresh() {
  window.dispatchEvent(new CustomEvent('zuzuxia:admin-badge-refresh'))
}

const depositAmount = computed(() => {
  const n = Number(detail.value?.depositAmount || 0)
  return Number.isFinite(n) && n > 0 ? Number(n.toFixed(2)) : 0
})

const remainingDeposit = computed(() => {
  const raw = detail.value?.remainingDeposit ?? detail.value?.depositAmount ?? 0
  const n = Number(raw)
  return Number.isFinite(n) && n > 0 ? Number(n.toFixed(2)) : 0
})

const deductedAmount = computed(() => {
  const n = Number(detail.value?.deductedAmount || 0)
  return Number.isFinite(n) && n > 0 ? Number(n.toFixed(2)) : 0
})

const deductionLogs = computed(() => (Array.isArray(detail.value?.deductionLogs) ? detail.value.deductionLogs : []))

/** 实时押金分配条百分比（含拟扣预览段） */
const depositAllocation = computed(() => {
  const dep = depositAmount.value
  if (dep <= 0) {
    return { deductedPct: 0, previewPct: 0, remainPct: 100, previewAmt: 0, afterRemain: 0 }
  }
  const previewAmt =
    detail.value?.status === 'DISPUTED' && actionTab.value === 'deduct' && remainingDeposit.value > 0
      ? Math.min(remainingDeposit.value, Math.max(0, Number(deduction.amount || 0)))
      : 0
  const afterRemain = Math.max(0, Number((remainingDeposit.value - previewAmt).toFixed(2)))
  const deductedPct = Math.min(100, (deductedAmount.value / dep) * 100)
  const previewPct = Math.min(100 - deductedPct, (previewAmt / dep) * 100)
  const remainPct = Math.max(0, 100 - deductedPct - previewPct)
  return { deductedPct, previewPct, remainPct, previewAmt, afterRemain }
})

const queueDepositSum = computed(() => list.value.reduce((sum, r) => sum + Number(r.depositAmount || 0), 0))

const addressLine = computed(() => {
  const o = detail.value
  if (!o) return '—'
  return (
    [
      o.deliveryReceiver,
      o.deliveryPhone,
      o.deliveryFullAddress || formatFullAddress(o.deliveryRegion, o.deliveryAddress) || o.itemAddress || o.itemLocation
    ]
      .filter(Boolean)
      .join(' · ') || '—'
  )
})

/** 纵向案件时间轴（合并履约节点、争议发起、押金赔付流水与结单结论） */
const caseTimeline = computed(() => {
  const o = detail.value
  if (!o) return []
  const items = []
  if (o.createdAt) {
    items.push({ key: 'created', time: o.createdAt, title: '订单创建并冻结押金', desc: `租用人 ${o.renterNickname} 下单，冻结押金 ¥${formatMoney(o.depositAmount)}`, tone: 'neutral' })
  }
  if (o.paidAt) {
    items.push({ key: 'paid', time: o.paidAt, title: '租金支付成功', desc: `已支付租金 ¥${formatMoney(o.rentAmount)}，租期 ${formatShortDate(o.startDate)} 至 ${formatShortDate(o.endDate)}`, tone: 'neutral' })
  }
  if (o.deliveredAt) {
    items.push({ key: 'delivered', time: o.deliveredAt, title: '出租方确认送达', desc: `出租方 ${o.ownerNickname} 已交付物品`, tone: 'neutral' })
  }
  if (o.returnedAt) {
    items.push({ key: 'returned', time: o.returnedAt, title: '租用人确认归还', desc: Number(o.returnOverdueDays || 0) > 0 ? `逾期 ${o.returnOverdueDays} 天归还` : '按约定日期归还待验收', tone: 'neutral' })
  }
  if (o.disputeAt || o.disputeReason) {
    items.push({ key: 'dispute', time: o.disputeAt || o.updatedAt, title: '出租方登记损坏并申请仲裁', desc: o.disputeReason || '进入平台争议仲裁流程', tone: 'danger' })
  }
  // 扣款流水按时间正序融入时间轴
  const logsAsc = [...deductionLogs.value].reverse()
  for (const log of logsAsc) {
    items.push({
      key: `deduct-${log.id}`,
      time: log.createdAt,
      title: '平台执行押金赔付',
      badge: `-¥${formatMoney(log.amount)}`,
      desc: log.remark || '押金定损赔付给出租方',
      tone: 'warn'
    })
  }
  if (o.status === 'FINISHED' && o.finishedAt) {
    items.push({
      key: 'finished',
      time: o.finishedAt,
      title: '平台仲裁结单并清算资金',
      desc: o.finishRemark || '已完成结算并释放物品',
      tone: 'success'
    })
  }
  return items
})

const previewRatioText = computed(() => {
  if (remainingDeposit.value <= 0) return '0%'
  const pct = Math.min(100, Math.max(0, Math.round((Number(deduction.amount || 0) / remainingDeposit.value) * 100)))
  return `占剩余 ${pct}%`
})

function applyDepositRatio(ratio) {
  if (remainingDeposit.value <= 0) return
  deduction.amount = Math.max(0.01, Math.min(remainingDeposit.value, Number((remainingDeposit.value * ratio).toFixed(2))))
}

async function copyOrderNo() {
  const no = detail.value?.orderNo
  if (!no) return
  try {
    await navigator.clipboard.writeText(String(no))
    ElMessage.success('订单号已复制')
  } catch {
    ElMessage.info(`订单号：${no}`)
  }
}

async function loadCounts() {
  try {
    const [p, r, a] = await Promise.all([
      request.get('/admin/orders', { params: { status: 'DISPUTED', page: 1, size: 1 }, silent: true }),
      request.get('/admin/orders', { params: { status: 'FINISHED', disputedOnly: 'true', page: 1, size: 1 }, silent: true }),
      request.get('/admin/orders', { params: { disputedOnly: 'true', page: 1, size: 1 }, silent: true })
    ])
    counts.value = {
      pending: p?.total || 0,
      resolved: r?.total || 0,
      all: a?.total || 0
    }
  } catch {}
}

async function loadDetail(orderId) {
  if (!orderId) {
    detail.value = null
    return
  }
  const seq = ++detailSeq
  selectedId.value = Number(orderId)
  detailBusy.value = true
  try {
    const res = await request.get('/orders/' + orderId)
    if (seq !== detailSeq) return
    detail.value = res || null
    const rem = Number(res?.remainingDeposit ?? res?.depositAmount ?? 0)
    if (rem > 0) {
      deduction.amount = Math.min(Number(rem.toFixed(2)), Math.max(0.01, Number((rem * 0.25).toFixed(2))))
      actionTab.value = 'deduct'
    } else {
      deduction.amount = 0
      actionTab.value = 'resolve'
    }
    deduction.reason = ''
    resolveRemark.value = ''
  } catch {
    if (seq === detailSeq) detail.value = null
  } finally {
    if (seq === detailSeq) detailBusy.value = false
  }
}

async function loadList(preferredOrderId = null) {
  const seq = ++listSeq
  listBusy.value = true
  try {
    const params = { page: page.value, size }
    if (keyword.value.trim()) params.keyword = keyword.value.trim()
    if (tab.value === 'pending') {
      params.status = 'DISPUTED'
    } else if (tab.value === 'resolved') {
      params.status = 'FINISHED'
      params.disputedOnly = 'true'
    } else {
      params.disputedOnly = 'true'
    }

    const res = await request.get('/admin/orders', { params })
    if (seq !== listSeq) return
    list.value = res?.list || []
    total.value = res?.total || 0

    const targetId = preferredOrderId ? Number(preferredOrderId) : selectedId.value
    const inList = targetId && list.value.some((o) => Number(o.id) === targetId)
    if (inList) {
      await loadDetail(targetId)
    } else if (preferredOrderId) {
      await loadDetail(preferredOrderId)
    } else if (list.value.length) {
      await loadDetail(list.value[0].id)
    } else {
      selectedId.value = null
      detail.value = null
    }
  } catch {} finally {
    if (seq === listSeq) listBusy.value = false
  }
}

function switchTab(nextTab) {
  if (tab.value === nextTab) return
  tab.value = nextTab
  page.value = 1
  selectedId.value = null
  loadList()
}

function selectCase(row) {
  if (!row?.id) return
  if (Number(selectedId.value) === Number(row.id) && detail.value) return
  router.replace({ path: '/admin/disputes', query: { orderId: String(row.id) } })
  loadDetail(row.id)
}

async function refreshAll() {
  await Promise.all([loadCounts(), loadList(selectedId.value)])
}

async function handleDeduct() {
  if (!detail.value || acting.value) return
  const amount = Number(deduction.amount)
  const reason = String(deduction.reason || '').trim()
  if (!Number.isFinite(amount) || amount < 0.01 || amount > remainingDeposit.value) {
    ElMessage.warning(`扣款金额需在 0.01 至 ${remainingDeposit.value.toFixed(2)} 元之间`)
    return
  }
  if (!reason) {
    ElMessage.warning('请填写定损扣款原因')
    return
  }
  if (reason.length > 240) {
    ElMessage.warning('扣款原因不能超过 240 字')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认从冻结押金扣除 ¥${amount.toFixed(2)} 并赔付给出租方「${detail.value.ownerNickname}」？双方将实时收到站内通知。`,
      '确认押金定损赔付',
      { type: 'warning', confirmButtonText: '确认扣赔', cancelButtonText: '取消' }
    )
    acting.value = 'deduct'
    await request.put(`/admin/orders/${detail.value.id}/deduct`, { amount, remark: reason })
    ElMessage.success(`已扣赔 ¥${amount.toFixed(2)}，已推送站内通知`)
    deduction.reason = ''
    await loadDetail(detail.value.id)
    emitBadgeRefresh()
  } catch {} finally {
    acting.value = ''
  }
}

async function handleResolve() {
  if (!detail.value || acting.value) return
  const remark = String(resolveRemark.value || '').trim()
  const summaryText =
    remainingDeposit.value > 0
      ? `确认仲裁结单？系统将结算租金 ¥${formatMoney(detail.value.rentAmount)} 给出租方、退还剩余押金 ¥${formatMoney(remainingDeposit.value)} 给租用人，并向双方推送仲裁结果。`
      : `确认仲裁结单？系统将结算租金 ¥${formatMoney(detail.value.rentAmount)} 给出租方（押金已全部赔付完毕），并向双方推送仲裁结果。`
  try {
    await ElMessageBox.confirm(summaryText, '确认争议仲裁结单', {
      type: 'warning',
      confirmButtonText: '确认结单',
      cancelButtonText: '取消'
    })
    acting.value = 'resolve'
    const resolvedId = detail.value.id
    await request.put(`/admin/orders/${resolvedId}/resolve`, { remark })
    ElMessage.success('争议订单已仲裁结单，已通知双方')
    emitBadgeRefresh()
    await loadCounts()
    if (tab.value === 'pending') {
      selectedId.value = null
      router.replace({ path: '/admin/disputes' })
      await loadList()
    } else {
      await loadList(resolvedId)
    }
  } catch {} finally {
    acting.value = ''
  }
}

/** Linear 风格键盘快捷切单（非输入框状态下按 j / k 切换上下案件） */
function handleKeyNav(e) {
  const tag = e.target?.tagName
  if (tag === 'INPUT' || tag === 'TEXTAREA' || e.metaKey || e.ctrlKey || e.altKey) return
  if (!list.value.length) return
  if (e.key !== 'j' && e.key !== 'k') return
  const idx = list.value.findIndex((o) => Number(o.id) === Number(selectedId.value))
  const nextIdx = e.key === 'j' ? Math.min(list.value.length - 1, idx + 1) : Math.max(0, idx - 1)
  if (nextIdx !== idx && list.value[nextIdx]) {
    selectCase(list.value[nextIdx])
  }
}

watch(
  () => route.query.orderId,
  (qid) => {
    const num = Number(qid)
    if (Number.isFinite(num) && num > 0 && num !== Number(selectedId.value)) {
      loadDetail(num)
    }
  }
)

function handleReconnect() {
  refreshAll()
}

onMounted(async () => {
  window.addEventListener('zuzuxia:admin-reconnected', handleReconnect)
  window.addEventListener('zuzuxia:admin-audit-updated', handleReconnect)
  window.addEventListener('keydown', handleKeyNav)
  const qid = Number(route.query.orderId)
  await loadCounts()
  await loadList(Number.isFinite(qid) && qid > 0 ? qid : null)
})

onBeforeUnmount(() => {
  window.removeEventListener('zuzuxia:admin-reconnected', handleReconnect)
  window.removeEventListener('zuzuxia:admin-audit-updated', handleReconnect)
  window.removeEventListener('keydown', handleKeyNav)
})
</script>

<template>
  <!-- 极简顶栏：标题 + 内联状态切换 + 搜索与操作（零冗余 KPI 套娃） -->
  <header class="arb-topbar">
    <div class="arb-topbar-left">
      <h1>争议仲裁</h1>
      <div class="arb-filter-pills" role="tablist" aria-label="争议状态筛选">
        <button type="button" class="filter-pill" :class="{ 'is-active': tab === 'pending' }" @click="switchTab('pending')">
          <span class="pill-dot pill-dot--danger" />
          待仲裁
          <em class="tabular-nums">{{ counts.pending }}</em>
        </button>
        <button type="button" class="filter-pill" :class="{ 'is-active': tab === 'resolved' }" @click="switchTab('resolved')">
          <span class="pill-dot pill-dot--ok" />
          已结单
          <em class="tabular-nums">{{ counts.resolved }}</em>
        </button>
        <button type="button" class="filter-pill" :class="{ 'is-active': tab === 'all' }" @click="switchTab('all')">
          全部
          <em class="tabular-nums">{{ counts.all }}</em>
        </button>
      </div>
    </div>

    <div class="arb-topbar-right">
      <el-input
        v-model="keyword"
        class="arb-search"
        placeholder="搜索物品或订单号…"
        prefix-icon="Search"
        clearable
        @keyup.enter="page = 1; loadList()"
        @clear="page = 1; loadList()"
      />
      <el-button :loading="listBusy || detailBusy" @click="refreshAll">
        <el-icon><Refresh /></el-icon>
      </el-button>
      <el-button plain @click="router.push('/admin/orders')">全部订单</el-button>
    </div>
  </header>

  <!-- 一体化三栏工作台画布（Stripe Disputes × Linear Triage） -->
  <section class="arb-workspace">
    <!-- 左栏：案件队列 -->
    <aside class="ws-queue">
      <div class="ws-queue-meta">
        <span>{{ tab === 'pending' ? '待处理队列' : tab === 'resolved' ? '历史归档' : '全部争议档案' }}</span>
        <span class="kbd-hint" title="支持键盘 J / K 切换上下案件">J / K</span>
      </div>

      <div v-loading="listBusy" class="ws-queue-list">
        <template v-if="list.length">
          <button
            v-for="item in list"
            :key="item.id"
            type="button"
            class="q-item"
            :class="{ 'is-active': Number(selectedId) === Number(item.id) }"
            @click="selectCase(item)"
          >
            <div class="q-item-top">
              <span class="q-dot" :class="item.status === 'DISPUTED' ? 'is-danger' : 'is-ok'" />
              <strong class="q-title">{{ item.itemTitle }}</strong>
              <span class="q-amt tabular-nums">¥{{ formatMoney(item.depositAmount) }}</span>
            </div>
            <p class="q-snippet">{{ item.disputeReason || '出租方登记物品异常进入争议' }}</p>
            <div class="q-item-foot">
              <span>{{ item.renterNickname }} → {{ item.ownerNickname }}</span>
              <span class="tabular-nums">{{ formatShortDate(item.disputeAt || item.createdAt) }}</span>
            </div>
          </button>
        </template>
        <div v-else class="ws-queue-empty">
          <el-icon :size="28" class="empty-ic"><CircleCheck /></el-icon>
          <strong>{{ tab === 'pending' ? '待仲裁队列已清空' : '暂无符合条件的记录' }}</strong>
          <span>{{ tab === 'pending' ? '当前没有待处理的争议案件' : '可切换上方状态或清空关键词查看' }}</span>
        </div>
      </div>

      <div class="ws-queue-guide">
        <strong>仲裁指引</strong>
        <p>可先执行单笔或多笔定损赔付，再点「最终仲裁结单」退还剩余押金并通知双方。</p>
      </div>

      <footer class="ws-queue-foot">
        <span class="tabular-nums">共 {{ total }} 笔 · 涉押 ¥{{ formatMoney(queueDepositSum) }}</span>
        <el-pagination
          v-if="total > size"
          v-model:current-page="page"
          :total="total"
          :page-size="size"
          layout="prev, next"
          small
          @current-change="loadList()"
        />
      </footer>
    </aside>

    <!-- 中栏：案件事实与资金档案（无多余嵌套卡片，纯排版层次） -->
    <main v-loading="detailBusy" class="ws-detail">
      <template v-if="detail">
        <!-- 案件头 -->
        <div class="case-head">
          <img v-if="thumbOf(detail)" class="case-cover" :src="thumbOf(detail)" :alt="detail.itemTitle" />
          <div v-else class="case-cover case-cover--empty"><el-icon :size="20"><Goods /></el-icon></div>

          <div class="case-head-info">
            <div class="case-title-line">
              <h2>{{ detail.itemTitle }}</h2>
              <span class="state-chip" :class="detail.status === 'DISPUTED' ? 'is-danger' : 'is-ok'">
                <i />{{ ORDER_STATUS_META[detail.status]?.label || detail.status }}
              </span>
            </div>
            <div class="case-meta-line">
              <button type="button" class="order-no-chip" title="复制订单号" @click="copyOrderNo">
                <span>#{{ detail.id }} · {{ detail.orderNo }}</span>
                <el-icon :size="12"><CopyDocument /></el-icon>
              </button>
              <span>租期 {{ formatShortDate(detail.startDate) }} 至 {{ formatShortDate(detail.endDate) }}（{{ detail.days || 0 }} 天）</span>
            </div>
          </div>
        </div>

        <!-- 押金分配可视化条 + 3 列关键数字 -->
        <section class="ws-section">
          <div class="ws-sec-head">
            <h3>押金与资金构成</h3>
            <span class="alloc-legend">
              <span><i class="dot-deduct" />已扣赔 ¥{{ formatMoney(deductedAmount) }}</span>
              <span v-if="depositAllocation.previewAmt > 0"><i class="dot-preview" />拟扣 ¥{{ formatMoney(depositAllocation.previewAmt) }}</span>
              <span><i class="dot-remain" />待退 ¥{{ formatMoney(depositAllocation.afterRemain) }}</span>
            </span>
          </div>

          <div class="alloc-bar" aria-label="押金分配比例条">
            <span v-if="depositAllocation.deductedPct > 0" class="alloc-seg alloc-seg--deduct" :style="{ width: depositAllocation.deductedPct + '%' }" />
            <span v-if="depositAllocation.previewPct > 0" class="alloc-seg alloc-seg--preview" :style="{ width: depositAllocation.previewPct + '%' }" />
            <span class="alloc-seg alloc-seg--remain" :style="{ width: depositAllocation.remainPct + '%' }" />
          </div>

          <div class="metric-trio">
            <div class="metric-col">
              <span>订单租金</span>
              <strong class="tabular-nums">¥{{ formatMoney(detail.rentAmount) }}</strong>
            </div>
            <div class="metric-col">
              <span>原始冻结押金</span>
              <strong class="tabular-nums">¥{{ formatMoney(detail.depositAmount) }}</strong>
            </div>
            <div class="metric-col">
              <span>{{ detail.status === 'DISPUTED' ? '当前剩余可扣' : '最终退还押金' }}</span>
              <strong class="tabular-nums" :class="detail.status === 'DISPUTED' ? 'text-brand' : 'text-ok'">
                ¥{{ formatMoney(remainingDeposit) }}
              </strong>
            </div>
          </div>
        </section>

        <!-- 核心争议陈述（极简左竖线引文风格） -->
        <section class="ws-section">
          <div class="ws-sec-head">
            <h3>争议陈述与证据</h3>
            <span v-if="detail.disputeAt" class="muted-ts tabular-nums">{{ formatDateTime(detail.disputeAt) }}</span>
          </div>
          <blockquote class="statement-quote is-danger">
            <span class="quote-author">出租方 · {{ detail.ownerNickname }}</span>
            <p>{{ detail.disputeReason || '未填写具体争议说明' }}</p>
          </blockquote>

          <blockquote v-if="detail.status === 'FINISHED' && detail.finishRemark" class="statement-quote is-ok">
            <span class="quote-author">平台仲裁裁决 · {{ formatDateTime(detail.finishedAt) }}</span>
            <p>{{ detail.finishRemark }}</p>
          </blockquote>
        </section>

        <!-- 双方档案 & 履约信息（平整排版，无套娃边框） -->
        <section class="ws-section">
          <div class="ws-sec-head">
            <h3>交易双方与交接信息</h3>
          </div>
          <div class="party-strip">
            <div class="party-unit">
              <img
                class="u-avatar u-avatar--renter"
                :src="avatarUrl(detail.renterAvatar)"
                :alt="detail.renterNickname || '租用方'"
                @error="onAvatarError"
              />
              <div class="u-copy">
                <span class="u-role">租用方（被索赔方）</span>
                <strong>{{ detail.renterNickname || '—' }}</strong>
                <span class="u-phone tabular-nums">{{ detail.renterPhone || '未留手机号' }}</span>
              </div>
            </div>
            <span class="party-arrow" aria-hidden="true">⇄</span>
            <div class="party-unit">
              <img
                class="u-avatar u-avatar--owner"
                :src="avatarUrl(detail.ownerAvatar)"
                :alt="detail.ownerNickname || '出租方'"
                @error="onAvatarError"
              />
              <div class="u-copy">
                <span class="u-role">出租方（争议发起方）</span>
                <strong>{{ detail.ownerNickname || '—' }}</strong>
                <span class="u-phone tabular-nums">{{ detail.ownerPhone || '未留手机号' }}</span>
              </div>
            </div>
          </div>

          <dl class="kv-list">
            <div>
              <dt>逾期核查</dt>
              <dd>
                <template v-if="Number(detail.returnOverdueDays || detail.liveReturnOverdueDays || 0) > 0">
                  逾期归还 {{ detail.returnOverdueDays || detail.liveReturnOverdueDays }} 天（追加费用 ¥{{ formatMoney(detail.returnOverdueFee || detail.liveReturnOverdueFee) }}）
                </template>
                <template v-else>按期归还，无逾期追加费用</template>
              </dd>
            </div>
            <div>
              <dt>交接地址</dt>
              <dd>{{ addressLine }}</dd>
            </div>
          </dl>
        </section>

        <!-- 纵向案件时间轴（含每一笔扣款赔付流水） -->
        <section class="ws-section ws-section--last">
          <div class="ws-sec-head">
            <h3>案件流转与赔付时间轴</h3>
            <span class="muted-ts">{{ caseTimeline.length }} 条记录</span>
          </div>
          <ol class="timeline">
            <li v-for="node in caseTimeline" :key="node.key" :class="`is-${node.tone}`">
              <span class="tl-dot" />
              <div class="tl-body">
                <div class="tl-head">
                  <span class="tl-title-wrap">
                    <strong>{{ node.title }}</strong>
                    <em v-if="node.badge" class="tl-amt-badge tabular-nums">{{ node.badge }}</em>
                  </span>
                  <span class="tabular-nums">{{ formatDateTime(node.time) }}</span>
                </div>
                <p>{{ node.desc }}</p>
              </div>
            </li>
          </ol>
        </section>
      </template>

      <div v-else class="ws-detail-empty">
        <el-empty
          :description="tab === 'pending' ? '当前所有争议订单均已仲裁完毕' : '请在左侧选择一条争议案件'"
          :image-size="84"
        />
      </div>
    </main>

    <!-- 右栏：常驻裁决操作台（无需向下滚动，决策就在手边） -->
    <aside v-if="detail" class="ws-action">
      <div class="ws-action-sticky">
      <template v-if="detail.status === 'DISPUTED'">
        <div class="action-head">
          <h3>裁决执行台</h3>
          <p>支持先定损扣款再结单，或直接无扣款结单</p>
        </div>

        <div class="action-tabs" role="tablist">
          <button type="button" class="action-tab" :class="{ 'is-active': actionTab === 'deduct' }" @click="actionTab = 'deduct'">
            押金定损赔付
          </button>
          <button type="button" class="action-tab" :class="{ 'is-active': actionTab === 'resolve' }" @click="actionTab = 'resolve'">
            最终仲裁结单
          </button>
        </div>

        <!-- 面板 1：押金定损赔付 -->
        <div v-if="actionTab === 'deduct'" class="action-panel-body">
          <template v-if="remainingDeposit > 0">
            <div class="field-block">
              <div class="field-label-row">
                <label>扣赔金额</label>
                <span class="tabular-nums">上限 ¥{{ formatMoney(remainingDeposit) }}</span>
              </div>

              <div class="big-amount-box">
                <span class="big-yen">¥</span>
                <el-input-number
                  v-model="deduction.amount"
                  :min="0.01"
                  :max="remainingDeposit"
                  :precision="2"
                  :controls="false"
                  class="big-amount-input"
                />
                <span class="big-ratio-tag tabular-nums">{{ previewRatioText }}</span>
              </div>

              <el-slider
                v-model="deduction.amount"
                :min="0.01"
                :max="remainingDeposit"
                :step="remainingDeposit >= 10 ? 1 : 0.01"
                :show-tooltip="false"
                class="arb-slider"
              />

              <div class="ratio-bar">
                <button type="button" @click="applyDepositRatio(0.1)">10%</button>
                <button type="button" @click="applyDepositRatio(0.25)">25%</button>
                <button type="button" @click="applyDepositRatio(0.5)">50%</button>
                <button type="button" @click="applyDepositRatio(1)">全额</button>
              </div>
            </div>

            <div class="field-block">
              <div class="field-label-row">
                <label>定损原因</label>
                <span>必填</span>
              </div>
              <div class="chip-grid">
                <button
                  v-for="txt in DEDUCT_PRESETS"
                  :key="txt"
                  type="button"
                  class="subtle-chip"
                  :class="{ 'is-chosen': deduction.reason === txt }"
                  @click="deduction.reason = txt"
                >{{ txt }}</button>
              </div>
              <el-input
                v-model="deduction.reason"
                type="textarea"
                :rows="3"
                maxlength="240"
                show-word-limit
                placeholder="写明损坏核查依据与赔付金额说明，将同步发送给双方…"
              />
            </div>

            <div class="mini-receipt">
              <div><span>赔付至出租方</span><strong class="text-danger tabular-nums">+¥{{ formatMoney(deduction.amount) }}</strong></div>
              <div><span>扣款后剩余押金</span><strong class="tabular-nums">¥{{ formatMoney(depositAllocation.afterRemain) }}</strong></div>
            </div>

            <button
              type="button"
              class="obsidian-submit-btn"
              :disabled="!!acting"
              @click="handleDeduct"
            >{{ acting === 'deduct' ? '正在执行扣赔…' : `确认扣赔 ¥${formatMoney(deduction.amount)}` }}</button>

            <button type="button" class="text-switch-link" @click="actionTab = 'resolve'">
              无需继续扣款？前往「最终仲裁结单」→
            </button>
          </template>

          <div v-else class="exhausted-note">
            <p>该订单押金已全部赔付完毕，无剩余可扣余额。</p>
            <el-button type="primary" style="width: 100%" @click="actionTab = 'resolve'">前往最终仲裁结单</el-button>
          </div>
        </div>

        <!-- 面板 2：最终仲裁结单 -->
        <div v-else class="action-panel-body">
          <div class="mini-receipt mini-receipt--settlement">
            <div class="receipt-title">结单资金清算预览</div>
            <div><span>结算租金 → 出租方</span><strong class="tabular-nums">¥{{ formatMoney(detail.rentAmount) }}</strong></div>
            <div><span>累计押金赔付 → 出租方</span><strong class="tabular-nums">¥{{ formatMoney(deductedAmount) }}</strong></div>
            <div class="receipt-divider" />
            <div><span>退还剩余押金 → 租用人</span><strong class="text-ok tabular-nums">¥{{ formatMoney(remainingDeposit) }}</strong></div>
            <div><span>物品状态</span><strong>自动释放可租</strong></div>
          </div>

          <div class="field-block">
            <div class="field-label-row">
              <label>仲裁结单说明</label>
              <span>选填 · 同步至站内通知</span>
            </div>
            <div class="chip-grid chip-grid--stack">
              <button
                v-for="txt in RESOLVE_PRESETS"
                :key="txt"
                type="button"
                class="subtle-chip subtle-chip--tpl"
                :class="{ 'is-chosen': resolveRemark === txt }"
                @click="resolveRemark = txt"
              ><i>+</i><span>{{ txt }}</span></button>
            </div>
            <el-input
              v-model="resolveRemark"
              type="textarea"
              :rows="3"
              maxlength="240"
              show-word-limit
              placeholder="输入最终仲裁结单结论，双方将在站内通知和订单详情中看到…"
            />
          </div>

          <el-button
            type="primary"
            size="large"
            class="submit-btn"
            :loading="acting === 'resolve'"
            :disabled="!!acting"
            @click="handleResolve"
          >确认仲裁结单并释放物品</el-button>
        </div>
      </template>

      <!-- 已结单归档凭证 -->
      <div v-else class="archive-receipt">
        <div class="archive-badge">
          <el-icon :size="22"><CircleCheckFilled /></el-icon>
          <div>
            <strong>已完成仲裁结单</strong>
            <span class="tabular-nums">{{ formatDateTime(detail.finishedAt) }}</span>
          </div>
        </div>
        <div class="mini-receipt mini-receipt--settlement">
          <div class="receipt-title">最终资金清算凭证</div>
          <div><span>结算租金 → 出租方</span><strong class="tabular-nums">¥{{ formatMoney(detail.rentAmount) }}</strong></div>
          <div><span>押金定损赔付 → 出租方</span><strong class="tabular-nums">¥{{ formatMoney(deductedAmount) }}</strong></div>
          <div class="receipt-divider" />
          <div><span>退还剩余押金 → 租用人</span><strong class="text-ok tabular-nums">¥{{ formatMoney(remainingDeposit) }}</strong></div>
        </div>
        <p class="archive-note">本案件已完成资金清算与站内通知送达，仅支持归档查阅。</p>
      </div>
      </div>
    </aside>
  </section>
</template>

<style scoped>
/* ── 顶栏：极简一字排开 ── */
.arb-topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}

.arb-topbar-left {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
}

.arb-topbar-left h1 {
  margin: 0;
  font-size: 22px;
  font-weight: 800;
  letter-spacing: -0.02em;
  color: var(--ink);
}

.arb-filter-pills {
  display: inline-flex;
  align-items: center;
  padding: 3px;
  border-radius: 11px;
  background: #eff1f5;
  border: 1px solid #e6e9f0;
  gap: 2px;
}

.filter-pill {
  height: 30px;
  padding: 0 12px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--muted);
  font-family: inherit;
  font-size: 12.5px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  transition: all 0.14s ease;
}

.filter-pill:hover {
  color: var(--ink);
}

.filter-pill.is-active {
  background: #fff;
  color: var(--ink);
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.08);
}

.filter-pill em {
  font-style: normal;
  font-size: 11.5px;
  font-weight: 800;
  color: var(--subtle);
}

.filter-pill.is-active em {
  color: var(--ink);
}

.pill-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.pill-dot--danger { background: #fe1251; }
.pill-dot--ok { background: #10b981; }

.arb-topbar-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

.arb-search {
  width: 220px;
}

/* ── 一体化三栏工作台画布 ── */
.arb-workspace {
  display: grid;
  grid-template-columns: 276px minmax(0, 1fr) 332px;
  background: #fff;
  border: 1px solid #e6e9f0;
  border-radius: 18px;
  box-shadow: 0 2px 12px rgba(15, 23, 42, 0.03);
  overflow: hidden;
  min-height: calc(100vh - 168px);
}

/* ── 左栏：案件队列 ── */
.ws-queue {
  display: flex;
  flex-direction: column;
  background: #fafbfc;
  border-right: 1px solid #eceff4;
  min-width: 0;
}

.ws-queue-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 13px 16px;
  border-bottom: 1px solid #eceff4;
  font-size: 11.5px;
  font-weight: 700;
  color: var(--subtle);
  letter-spacing: 0.02em;
}

.kbd-hint {
  padding: 1px 6px;
  border-radius: 5px;
  border: 1px solid #e2e6ee;
  background: #fff;
  font-family: var(--font-mono);
  font-size: 10.5px;
  color: #94a3b8;
}

.ws-queue-list {
  flex: 1;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  overflow-y: auto;
}

.q-item {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: 11px 12px;
  border-radius: 11px;
  border: 1px solid transparent;
  background: transparent;
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, box-shadow 0.14s ease;
}

.q-item:hover {
  background: #f1f4f8;
}

.q-item.is-active {
  background: #fff;
  border-color: #e4e8f0;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.05), inset 3px 0 0 var(--brand);
}

.q-item-top {
  display: flex;
  align-items: center;
  gap: 7px;
}

.q-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex: none;
}

.q-dot.is-danger { background: #fe1251; }
.q-dot.is-ok { background: #10b981; }

.q-title {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  font-weight: 700;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.q-amt {
  font-size: 12px;
  font-weight: 800;
  color: var(--ink);
  flex: none;
}

.q-snippet {
  margin: 0;
  font-size: 12px;
  color: #525866;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.q-item-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 11px;
  color: #8a93a5;
  margin-top: 2px;
}

.ws-queue-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  padding: 40px 20px;
  gap: 6px;
}

.empty-ic {
  color: #10b981;
  margin-bottom: 4px;
}

.ws-queue-empty strong {
  font-size: 13.5px;
  color: var(--ink);
}

.ws-queue-empty span {
  font-size: 12px;
  color: var(--subtle);
}

.ws-queue-guide {
  margin: 0 10px 10px;
  padding: 11px 12px;
  border-radius: 10px;
  background: #f3f5f9;
  border: 1px solid #e9edf4;
}

.ws-queue-guide strong {
  display: block;
  font-size: 11.5px;
  font-weight: 800;
  color: var(--muted);
  margin-bottom: 3px;
}

.ws-queue-guide p {
  margin: 0;
  font-size: 11.5px;
  line-height: 1.5;
  color: var(--subtle);
}

.ws-queue-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 14px;
  border-top: 1px solid #eceff4;
  font-size: 11.5px;
  font-weight: 600;
  color: var(--subtle);
}

/* ── 中栏：案件档案（纯排版 + 细分割线，零套娃阴影） ── */
.ws-detail {
  padding: 24px 28px;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.case-head {
  display: flex;
  align-items: center;
  gap: 14px;
  padding-bottom: 20px;
  border-bottom: 1px solid #eff1f5;
}

.case-cover {
  width: 54px;
  height: 54px;
  border-radius: 12px;
  object-fit: cover;
  border: 1px solid #e8ecf2;
  background: #f8fafc;
  flex: none;
}

.case-cover--empty {
  display: grid;
  place-items: center;
  color: var(--subtle);
}

.case-head-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.case-title-line {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.case-title-line h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 800;
  letter-spacing: -0.02em;
  color: var(--ink);
}

.state-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 22px;
  padding: 0 9px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 700;
}

.state-chip i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.state-chip.is-danger { background: #fff1f5; color: #d60d43; }
.state-chip.is-danger i { background: #fe1251; }
.state-chip.is-ok { background: #ecfdf5; color: #059669; }
.state-chip.is-ok i { background: #10b981; }

.case-meta-line {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--subtle);
}

.order-no-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 7px;
  border-radius: 6px;
  border: 1px solid #e8ecf2;
  background: #f8f9fc;
  color: var(--muted);
  font-family: var(--font-mono);
  font-size: 11.5px;
  cursor: pointer;
}

.order-no-chip:hover {
  border-color: #cbd5e1;
  color: var(--ink);
}

.ws-section {
  padding: 20px 0;
  border-bottom: 1px solid #eff1f5;
}

.ws-section--last {
  border-bottom: none;
  padding-bottom: 4px;
}

.ws-sec-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
}

.ws-sec-head h3 {
  margin: 0;
  font-size: 12.5px;
  font-weight: 800;
  color: var(--muted);
  letter-spacing: 0.02em;
}

.muted-ts {
  font-size: 11.5px;
  color: var(--subtle);
}

/* ── 押金分配可视化条 ── */
.alloc-legend {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  font-size: 11.5px;
  color: var(--subtle);
  font-variant-numeric: tabular-nums;
}

.alloc-legend span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.alloc-legend i {
  width: 8px;
  height: 8px;
  border-radius: 2px;
}

.dot-deduct { background: #18181b; }
.dot-preview { background: #fe1251; }
.dot-remain { background: #d9e2ec; }

.alloc-bar {
  display: flex;
  height: 10px;
  border-radius: 999px;
  overflow: hidden;
  background: #edf1f7;
  gap: 2px;
  margin-bottom: 16px;
}

.alloc-seg {
  height: 100%;
  transition: width 0.22s ease;
}

.alloc-seg--deduct { background: #18181b; }
.alloc-seg--preview {
  background: repeating-linear-gradient(
    -45deg,
    #fe1251,
    #fe1251 5px,
    #ff4d7d 5px,
    #ff4d7d 10px
  );
}
.alloc-seg--remain { background: #dce5f0; }

.metric-trio {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

.metric-col {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.metric-col span {
  font-size: 11.5px;
  color: var(--subtle);
}

.metric-col strong {
  font-family: var(--font-display);
  font-size: 22px;
  font-weight: 900;
  letter-spacing: -0.03em;
  color: var(--ink);
}

.text-brand { color: var(--brand) !important; }
.text-ok { color: #059669 !important; }
.text-danger { color: #dc2626 !important; }

/* ── 左竖线引文式争议陈述 ── */
.statement-quote {
  margin: 0;
  padding: 12px 16px;
  border-radius: 0 10px 10px 0;
  background: #fafbfd;
  border-left: 3px solid #cbd5e1;
}

.statement-quote + .statement-quote {
  margin-top: 10px;
}

.statement-quote.is-danger {
  border-left-color: #fe1251;
  background: #fff9fb;
}

.statement-quote.is-ok {
  border-left-color: #10b981;
  background: #f5fdf9;
}

.quote-author {
  display: block;
  font-size: 11.5px;
  font-weight: 700;
  color: var(--muted);
  margin-bottom: 5px;
}

.statement-quote p {
  margin: 0;
  font-size: 14px;
  line-height: 1.65;
  color: var(--ink);
}

/* ── 双方对比条 & KV 列表 ── */
.party-strip {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 14px;
}

.party-unit {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 10px;
}

.party-arrow {
  color: #cbd5e1;
  font-size: 14px;
  flex: none;
}

.u-avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  object-fit: cover;
  background: #fff;
  border: 2px solid var(--line);
  display: block;
  flex: none;
}

.u-avatar--renter { border-color: #bfdbfe; }
.u-avatar--owner { border-color: #fda4bd; }

.u-copy {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.u-role {
  font-size: 11px;
  color: var(--subtle);
}

.u-copy strong {
  font-size: 13.5px;
  color: var(--ink);
}

.u-phone {
  font-size: 11.5px;
  color: var(--subtle);
}

.kv-list {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 12px;
  border-top: 1px dashed #edf0f5;
}

.kv-list > div {
  display: grid;
  grid-template-columns: 74px minmax(0, 1fr);
  gap: 10px;
  font-size: 12.5px;
}

.kv-list dt {
  color: var(--subtle);
  font-weight: 600;
}

.kv-list dd {
  margin: 0;
  color: var(--ink);
  line-height: 1.5;
}

/* ── 纵向时间轴 ── */
.timeline {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
}

.timeline li {
  position: relative;
  display: flex;
  gap: 12px;
  padding-bottom: 14px;
}

.timeline li:last-child {
  padding-bottom: 0;
}

.timeline li:not(:last-child)::before {
  content: '';
  position: absolute;
  left: 4.5px;
  top: 14px;
  bottom: 0;
  width: 1px;
  background: #e9edf4;
}

.tl-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  margin-top: 4px;
  background: #cbd5e1;
  flex: none;
  position: relative;
  z-index: 1;
}

.timeline li.is-danger .tl-dot { background: #fe1251; box-shadow: 0 0 0 3px rgba(254, 18, 81, 0.14); }
.timeline li.is-warn .tl-dot { background: #f59e0b; box-shadow: 0 0 0 3px rgba(245, 158, 11, 0.16); }
.timeline li.is-success .tl-dot { background: #10b981; box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.16); }

.tl-body {
  flex: 1;
  min-width: 0;
}

.tl-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}

.tl-title-wrap {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
}

.tl-amt-badge {
  font-style: normal;
  padding: 1px 7px;
  border-radius: 999px;
  background: #fff7ed;
  border: 1px solid #fed7aa;
  color: #c2410c;
  font-size: 11.5px;
  font-weight: 800;
}

.tl-head strong {
  font-size: 13px;
  font-weight: 700;
  color: var(--ink);
}

.tl-head span {
  font-size: 11px;
  color: #94a3b8;
  white-space: nowrap;
}

.tl-body p {
  margin: 3px 0 0;
  font-size: 12.5px;
  color: var(--muted);
  line-height: 1.5;
}

.ws-detail-empty {
  flex: 1;
  display: grid;
  place-items: center;
}

/* ── 右栏：常驻裁决操作台 ── */
.ws-action {
  background: #fbfcfd;
  border-left: 1px solid #eceff4;
  padding: 22px 20px;
}

.ws-action-sticky {
  position: sticky;
  top: 20px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.action-head h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 800;
  color: var(--ink);
}

.action-head p {
  margin: 3px 0 0;
  font-size: 12px;
  color: var(--subtle);
}

.action-tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  padding: 3px;
  border-radius: 10px;
  background: #eef1f6;
  border: 1px solid #e5e9f0;
}

.action-tab {
  height: 32px;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: var(--muted);
  font-family: inherit;
  font-size: 12.5px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.14s ease;
}

.action-tab.is-active {
  background: #fff;
  color: var(--ink);
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.08);
}

.action-panel-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.field-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.field-label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
}

.field-label-row label {
  font-weight: 700;
  color: var(--ink);
}

.field-label-row span {
  color: var(--subtle);
  font-size: 11.5px;
}

.big-amount-box {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 6px 12px;
  border-radius: 11px;
  border: 1.5px solid #e2e6ef;
  background: #fff;
  transition: border-color 0.14s ease;
}

.big-amount-box:focus-within {
  border-color: var(--ink);
}

.big-yen {
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: 800;
  color: var(--subtle);
}

.big-amount-input {
  flex: 1;
}

.big-amount-input :deep(.el-input__wrapper) {
  box-shadow: none !important;
  padding: 0 4px;
  background: transparent;
}

.big-amount-input :deep(.el-input__inner) {
  text-align: left;
  font-family: var(--font-display);
  font-size: 24px;
  font-weight: 900;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.big-ratio-tag {
  padding: 3px 8px;
  border-radius: 999px;
  background: #f3f5f9;
  color: var(--muted);
  font-size: 11px;
  font-weight: 700;
  white-space: nowrap;
}

.arb-slider {
  padding: 0 4px;
  --el-slider-main-bg-color: #18181b;
  --el-slider-runway-bg-color: #e5e9f0;
  --el-slider-button-size: 16px;
}

.ratio-bar {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 6px;
}

.ratio-bar button {
  height: 28px;
  border-radius: 7px;
  border: 1px solid #e4e8f0;
  background: #fff;
  color: var(--muted);
  font-family: inherit;
  font-size: 11.5px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.14s ease;
}

.ratio-bar button:hover {
  border-color: var(--ink);
  color: var(--ink);
}

.chip-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.chip-grid--stack {
  flex-direction: column;
}

.subtle-chip {
  padding: 5px 9px;
  border-radius: 8px;
  border: 1px solid #e6e9f0;
  background: #fff;
  color: var(--muted);
  font-family: inherit;
  font-size: 11.5px;
  text-align: left;
  line-height: 1.35;
  cursor: pointer;
  transition: all 0.14s ease;
}

.subtle-chip:hover {
  border-color: #cbd5e1;
  color: var(--ink);
}

.subtle-chip.is-chosen {
  border-color: var(--ink);
  background: #18181b;
  color: #fff;
}

.mini-receipt {
  padding: 12px 14px;
  border-radius: 11px;
  background: #fff;
  border: 1px solid #eaedf3;
  display: flex;
  flex-direction: column;
  gap: 7px;
  font-size: 12.5px;
}

.receipt-title {
  font-size: 11.5px;
  font-weight: 800;
  color: var(--subtle);
  margin-bottom: 2px;
}

.mini-receipt > div:not(.receipt-title):not(.receipt-divider) {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--muted);
}

.mini-receipt strong {
  font-weight: 800;
  color: var(--ink);
}

.receipt-divider {
  height: 1px;
  background: #eff1f5;
  margin: 2px 0;
}

.subtle-chip--tpl {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  padding: 6px 10px;
}

.subtle-chip--tpl i {
  font-style: normal;
  font-weight: 800;
  color: #94a3b8;
  flex: none;
}

.subtle-chip--tpl.is-chosen i {
  color: #fff;
}

.obsidian-submit-btn {
  width: 100%;
  height: 42px;
  border: none;
  border-radius: 10px;
  background: #18181b;
  color: #fff;
  font-family: inherit;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
  transition: background-color 0.14s ease, transform 0.12s ease;
}

.obsidian-submit-btn:hover:not(:disabled) {
  background: #27272a;
}

.obsidian-submit-btn:active:not(:disabled) {
  transform: translateY(1px);
}

.obsidian-submit-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.submit-btn {
  width: 100%;
  height: 42px;
  font-weight: 700;
  border-radius: 10px;
}

.submit-btn--dark {
  --el-button-bg-color: #18181b;
  --el-button-border-color: #18181b;
  --el-button-hover-bg-color: #27272a;
  --el-button-hover-border-color: #27272a;
  --el-button-active-bg-color: #09090b;
}

.text-switch-link {
  border: none;
  background: transparent;
  padding: 2px 0;
  color: var(--subtle);
  font-family: inherit;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  text-align: center;
}

.text-switch-link:hover {
  color: var(--brand);
}

.exhausted-note {
  padding: 16px;
  border-radius: 11px;
  background: #fff;
  border: 1px dashed #d8dee9;
  font-size: 12.5px;
  color: var(--muted);
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.exhausted-note p {
  margin: 0;
  line-height: 1.5;
}

/* ── 已结单归档凭证 ── */
.archive-receipt {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.archive-badge {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px;
  border-radius: 12px;
  background: #ecfdf5;
  color: #059669;
}

.archive-badge strong {
  display: block;
  font-size: 14px;
}

.archive-badge span {
  font-size: 11.5px;
  opacity: 0.85;
}

.archive-note {
  margin: 0;
  font-size: 12px;
  color: var(--subtle);
  line-height: 1.55;
}

@media (max-width: 1280px) {
  .arb-workspace {
    grid-template-columns: 248px minmax(0, 1fr) 304px;
  }
}

@media (max-width: 1080px) {
  .arb-workspace {
    grid-template-columns: 1fr;
    min-height: 0;
  }
  .ws-queue {
    border-right: none;
    border-bottom: 1px solid #eceff4;
  }
  .ws-queue-list {
    max-height: 240px;
  }
  .ws-action {
    border-left: none;
    border-top: 1px solid #eceff4;
  }
}

@media (max-width: 680px) {
  .metric-trio {
    grid-template-columns: 1fr;
  }
  .party-strip {
    flex-direction: column;
    align-items: stretch;
  }
  .party-arrow {
    display: none;
  }
}
</style>
