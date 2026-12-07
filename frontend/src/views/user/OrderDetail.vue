<script setup>
/**
 * 独立订单详情页（/orders/:id）。
 *
 * 采用顶部进度条 + 65/35 双栏布局：
 * - 顶部：返回订单中心、订单编号（一键复制）、状态徽标与操作按钮；
 * - 横向进度条：已下单 → 已支付 → 已送达 → 已归还 → 已完成（含逾期/争议/取消提示）；
 * - 左栏：租赁物品与租期、取货地址与互动小地图、订单评价区；
 * - 右栏（吸顶）：费用明细汇总、对方信息卡、时间节点记录。
 */
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '@/api/request'
import { chatApi } from '@/api/chat'
import { createStream } from '@/api/stream'
import MiniMap from '@/components/MiniMap.vue'
import OrderActionDialog from '@/components/OrderActionDialog.vue'
import { useUserStore } from '@/stores/user'
import { useFollowsStore } from '@/stores/follows'
import { ORDER_STATUS_META, ORDER_ACTION_LABEL, orderTone, avatarUrl, formatFullAddress } from '@/utils/constants'
import { orderActions } from '@/utils/rental'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const follows = useFollowsStore()

const order = ref(null)
const loading = ref(false)
const loadError = ref('')
const acting = ref(false)
const actionDialog = reactive({
  open: false,
  action: '',
  payload: {}
})
const contactBusy = ref(false)
const thumbFailed = ref(false)
const review = reactive({ score: 5, content: '' })

let loadSeq = 0
let unmounted = false
let stream = null

const orderId = computed(() => {
  const n = Number(route.params.id)
  return Number.isSafeInteger(n) && n > 0 ? n : null
})

const isOwner = computed(() => order.value && Number(order.value.ownerId) === Number(user.userInfo?.id))
const backRoleType = computed(() => (isOwner.value ? 'lent' : 'rented'))

const counterpart = computed(() => {
  const o = order.value
  if (!o) return { id: null, name: '租租侠用户', avatar: avatarUrl(''), roleLabel: '对方' }
  return {
    id: isOwner.value ? o.renterId : o.ownerId,
    name: (isOwner.value ? o.renterNickname : o.ownerNickname) || '租租侠用户',
    avatar: avatarUrl(isOwner.value ? o.renterAvatar : o.ownerAvatar),
    roleLabel: isOwner.value ? '租用人' : '出租人'
  }
})

const itemThumb = computed(() => {
  const o = order.value
  if (!o) return ''
  const stub = {
    id: o.itemId,
    title: o.itemTitle,
    coverImage: o.itemFirstImage || o.coverImage,
    categoryId: o.itemCategoryId,
    categoryName: o.itemCategoryName
  }
  if (thumbFailed.value) return itemFallbackArt(stub)
  return itemArt(stub) || itemFallbackArt(stub)
})

const addressText = computed(() => {
  const o = order.value
  if (!o) return ''
  return (
    o.deliveryFullAddress ||
    formatFullAddress(o.deliveryRegion, o.deliveryAddress) ||
    o.itemAddress ||
    o.itemLocation ||
    ''
  )
})

const availableActions = computed(() => (order.value ? orderActions(order.value, user.userInfo?.id) : []))
const PRIMARY_ACTIONS = new Set(['pay', 'deliver', 'return', 'finish'])

const ACTION_SUCCESS_TEXT = {
  pay: '支付成功，电子租赁合同已发送，等待出租人及时交付',
  deliver: '已确认送达，订单进入「租用中」',
  return: '已确认归还，等待出租方检查物品状态',
  finish: '已确认物品完好，费用与押金已自动结算',
  cancel: '订单已取消',
  dispute: '已登记损坏争议，等待平台介入处理'
}

const statusHint = computed(() => {
  const o = order.value
  if (!o) return ''
  switch (o.status) {
    case 'RESERVED':
      return isOwner.value
        ? '对方已下单并冻结押金，等待对方在 2 小时内支付租金'
        : '押金已冻结，请在 2 小时内完成支付，支付后电子租赁合同立即生效'
    case 'PAID':
      if (Number(o.liveDeliveryOverdueDays) > 0) {
        return isOwner.value
          ? `已超过约定起租日 ${o.liveDeliveryOverdueDays} 天，请尽快送达并点击「已送达」`
          : `出租方已逾期 ${o.liveDeliveryOverdueDays} 天未送达，平台已发送警告`
      }
      return isOwner.value
        ? '对方已完成支付，电子合同已生效，请及时交付并点击「已送达」'
        : '已完成支付，电子合同已生效，等待出租人按约定日期交付'
    case 'RENTING':
      return isOwner.value ? '物品正在租用中，归还后等待租用人点击「已归还」' : '物品使用中，归还物品后请点击「已归还」（提前归还不退租金）'
    case 'RETURNING':
      if (Number(o.returnOverdueDays) > 0) {
        return isOwner.value
          ? `对方已确认逾期 ${o.returnOverdueDays} 天归还，请检查物品状态；确认完好后将自动追加逾期费用 ¥${Number(o.returnOverdueFee || 0).toFixed(2)}`
          : `您已确认逾期 ${o.returnOverdueDays} 天归还，出租方确认物品完好后将自动追加费用 ¥${Number(o.returnOverdueFee || 0).toFixed(2)}`
      }
      return isOwner.value
        ? '租用人已确认归还，请在 48 小时内检查物品状态并点击「确认完好」或「登记损坏」'
        : '您已确认归还，等待出租方检查物品状态并原额退还押金'
    case 'OVERDUE':
      return isOwner.value ? '已超过约定归还日期，请提醒对方尽快归还' : '已超过约定归还日期，请尽快归还并点击「已归还」'
    case 'DISPUTED':
      return deductedAmountValue.value > 0
        ? `平台争议仲裁处理中，已定损扣赔押金 ¥${formatMoney(deductedAmountValue.value)}，等待管理员最终结单`
        : '订单争议仲裁处理中，平台管理员正在核查并向双方同步进展'
    case 'FINISHED':
      if (o.disputeReason) {
        return o.finishRemark ? `争议订单已由平台仲裁结单：${o.finishRemark}` : '争议订单已由平台仲裁结单，费用与押金已清算'
      }
      return o.reviewed ? '交易已完成，双方可随时查看订单与评价记录' : '交易已完成，快给对方写一条评价吧'
    case 'CANCELLED':
      return o.cancelReason ? `取消原因：${o.cancelReason}` : '订单已取消'
    case 'REJECTED':
      return o.rejectReason ? `关闭原因：${o.rejectReason}` : '订单已关闭'
    default:
      return ''
  }
})

/** 5 步横向进度条状态计算 */
const progressSteps = computed(() => {
  const o = order.value
  if (!o) return []
  const st = o.status
  const stepIndexMap = {
    RESERVED: 0,
    PAID: 1,
    RENTING: 2,
    OVERDUE: 2,
    RETURNING: 3,
    DISPUTED: 3,
    FINISHED: 4
  }
  const isClosed = st === 'CANCELLED' || st === 'REJECTED'
  const currentIdx = isClosed ? -1 : (stepIndexMap[st] ?? 0)
  const raw = [
    { key: 'created', label: '已下单', time: o.createdAt },
    { key: 'paid', label: '已支付', time: o.paidAt },
    { key: 'delivered', label: '已送达', time: o.deliveredAt },
    { key: 'returned', label: '已归还', time: o.returnedAt },
    { key: 'finished', label: '已完成', time: o.finishedAt }
  ]
  return raw.map((s, idx) => {
    let state = 'upcoming'
    if (isClosed) {
      state = s.time ? 'done' : 'upcoming'
    } else if (st === 'FINISHED' || idx < currentIdx) {
      state = 'done'
    } else if (idx === currentIdx) {
      state = 'active'
    }
    return { ...s, state }
  })
})

const timelineEntries = computed(() => {
  const o = order.value
  if (!o) return []
  const fields = [
    ['下单时间', o.createdAt],
    ['支付时间', o.paidAt],
    ['送达时间', o.deliveredAt],
    ['已归还时间', o.returnedAt],
    ['逾期时间', o.overdueAt],
    ['争议时间', o.disputeAt],
    ['完成时间', o.finishedAt],
    ['取消时间', o.cancelledAt]
  ]
  return fields
    .filter(([, val]) => Boolean(val))
    .map(([label, val]) => ({ label, value: formatTime(val) }))
})

const deliveryRefundValue = computed(() => {
  const o = order.value
  if (!o) return 0
  return Number(o.status === 'PAID' ? o.liveDeliveryOverdueRefund : o.deliveryOverdueRefund) || 0
})

const returnOverdueFeeValue = computed(() => {
  const o = order.value
  if (!o) return 0
  return Number(o.status === 'RENTING' || o.status === 'OVERDUE' ? o.liveReturnOverdueFee : o.returnOverdueFee) || 0
})

const hasDisputeRecord = computed(() => {
  const o = order.value
  return Boolean(o && (o.status === 'DISPUTED' || o.disputeReason))
})

const deductedAmountValue = computed(() => {
  const n = Number(order.value?.deductedAmount || 0)
  return Number.isFinite(n) && n > 0 ? n : 0
})

const remainingDepositValue = computed(() => {
  const o = order.value
  if (!o) return 0
  const raw = o.remainingDeposit ?? Math.max(0, Number(o.depositAmount || 0) - deductedAmountValue.value)
  const n = Number(raw)
  return Number.isFinite(n) && n > 0 ? n : 0
})

const deductionLogs = computed(() => (Array.isArray(order.value?.deductionLogs) ? order.value.deductionLogs : []))

function formatTime(raw) {
  if (!raw) return ''
  return String(raw).slice(0, 16).replace('T', ' ')
}

function formatMoney(v) {
  const n = Number(v || 0)
  return Number.isFinite(n) ? n.toFixed(2) : '0.00'
}

async function copyText(text, successMsg = '已复制') {
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(successMsg)
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

function copyOrderNo() {
  if (order.value?.orderNo) copyText(order.value.orderNo, '订单编号已复制')
}

function copyAddress() {
  if (!order.value) return
  const parts = [
    order.value.deliveryReceiver || order.value.ownerNickname,
    order.value.deliveryPhone,
    addressText.value
  ].filter(Boolean)
  copyText(parts.join(' '), '地址已复制')
}

async function load({ silent = false, preserveReview = false } = {}) {
  const id = orderId.value
  if (!id) {
    loadError.value = '无效的订单编号'
    return
  }
  const seq = ++loadSeq
  if (!silent) {
    loading.value = true
    loadError.value = ''
  }
  try {
    const data = await request.get('/orders/' + id, { silent })
    if (seq !== loadSeq || unmounted) return
    order.value = data
    thumbFailed.value = false
    if (!preserveReview) {
      review.score = 5
      review.content = ''
    }
    loadError.value = ''
  } catch (e) {
    if (seq === loadSeq && !silent) {
      loadError.value = e?.message || '订单详情加载失败'
    }
  } finally {
    if (seq === loadSeq && !silent) loading.value = false
  }
}

function act(action) {
  if (!order.value || acting.value) return
  actionDialog.action = action
  actionDialog.payload = {
    ...order.value,
    itemThumb: itemThumb.value,
    peerName: counterpart.value.name,
    peerRole: counterpart.value.roleLabel
  }
  actionDialog.open = true
}

async function confirmOrderAction({ reason = '' } = {}) {
  if (!order.value || !actionDialog.action || acting.value) return
  const action = actionDialog.action
  acting.value = true
  try {
    await request.put(`/orders/${order.value.id}/${action}`, null, { params: { reason } })
    actionDialog.open = false
    ElMessage.success(ACTION_SUCCESS_TEXT[action] || '操作成功')
    await Promise.all([load({ preserveReview: true }), user.fetchMe().catch(() => {})])
  } catch {} finally {
    acting.value = false
  }
}

async function contactPeer() {
  if (!order.value || contactBusy.value) return
  const peer = counterpart.value
  if (!peer.id || Number(peer.id) === Number(user.userInfo?.id)) return
  contactBusy.value = true
  try {
    const conv = await chatApi.openConversation(peer.id, order.value.itemId)
    router.push({ path: '/messages', query: { convId: conv.id } })
  } catch {} finally {
    contactBusy.value = false
  }
}

async function submitReview() {
  if (!order.value || acting.value) return
  if (!(Number(review.score) >= 1)) {
    ElMessage.warning('请先选择评分')
    return
  }
  acting.value = true
  try {
    await request.post('/reviews', { orderId: order.value.id, ...review })
    ElMessage.success('评价已提交')
    await load()
  } catch {} finally {
    acting.value = false
  }
}

function onFocusRefresh() {
  load({ silent: true, preserveReview: true })
  user.fetchMe().catch(() => {})
}

function onVisibilityChange() {
  if (!document.hidden) onFocusRefresh()
}

onMounted(async () => {
  await load()
  if (unmounted) return

  if (route.hash === '#review') {
    setTimeout(() => {
      document.getElementById('review')?.scrollIntoView({ behavior: 'smooth', block: 'center' })
    }, 150)
  }

  stream = createStream({
    onEvent(name, data) {
      if (name !== 'order') return
      if (orderId.value && Number(data?.orderId) === orderId.value) {
        load({ silent: true, preserveReview: true })
        user.fetchMe().catch(() => {})
      }
    }
  })

  window.addEventListener('focus', onFocusRefresh)
  document.addEventListener('visibilitychange', onVisibilityChange)
})

onBeforeUnmount(() => {
  unmounted = true
  if (stream) {
    stream.close()
    stream = null
  }
  window.removeEventListener('focus', onFocusRefresh)
  document.removeEventListener('visibilitychange', onVisibilityChange)
})

watch(() => route.params.id, () => {
  order.value = null
  load()
})
</script>

<template>
  <div class="od-page">
    <!-- 返回栏 -->
    <nav class="od-crumb" aria-label="返回导航">
      <button type="button" class="od-back" @click="router.push({ path: '/orders', query: { type: backRoleType } })">
        <el-icon :size="14"><ArrowLeft /></el-icon>
        <span>返回订单中心</span>
      </button>
    </nav>

    <el-alert v-if="loadError" :title="loadError" type="error" show-icon :closable="false" style="margin-bottom: 18px">
      <template #default>
        <div style="display:flex;gap:12px;margin-top:6px">
          <el-button link type="primary" size="small" @click="load()">重试</el-button>
          <el-button link size="small" @click="router.push('/orders')">返回订单中心</el-button>
        </div>
      </template>
    </el-alert>

    <el-skeleton v-if="loading && !order" :rows="8" animated class="od-skeleton" />

    <template v-else-if="order">
      <!-- 顶部栏：标题 + 单号 + 状态 + 快捷动作 -->
      <header class="od-head">
        <div class="od-head-left">
          <div class="od-title-row">
            <h1>订单详情</h1>
            <span class="od-status-pill" :class="'tone-' + orderTone(order.status)">
              {{ ORDER_STATUS_META[order.status]?.label || order.status }}
            </span>
          </div>
          <div class="od-no-row">
            <span class="tabular-nums">订单编号 {{ order.orderNo }}</span>
            <button type="button" class="od-inline-link" @click="copyOrderNo">复制</button>
            <span class="od-dot">·</span>
            <span class="tabular-nums">下单于 {{ formatTime(order.createdAt) }}</span>
          </div>
        </div>

        <div class="od-head-actions">
          <button type="button" class="od-btn od-btn--ghost" :disabled="contactBusy" @click="contactPeer">
            <el-icon :size="14"><ChatDotRound /></el-icon>
            <span>联系{{ counterpart.roleLabel }}</span>
          </button>
          <button
            v-for="a in availableActions"
            :key="a"
            type="button"
            class="od-btn"
            :class="PRIMARY_ACTIONS.has(a) ? 'od-btn--primary' : 'od-btn--subtle'"
            :disabled="acting"
            @click="act(a)"
          >{{ ORDER_ACTION_LABEL[a] }}</button>
        </div>
      </header>

      <!-- 横向进度条卡片 -->
      <section class="od-card od-progress-card">
        <ol class="od-stepper" aria-label="订单进度">
          <li
            v-for="(st, idx) in progressSteps"
            :key="st.key"
            class="od-step"
            :class="'is-' + st.state"
          >
            <div class="od-step-line-wrap">
              <span class="od-step-node">
                <el-icon v-if="st.state === 'done'" :size="13"><Check /></el-icon>
                <span v-else>{{ idx + 1 }}</span>
              </span>
              <span v-if="idx < progressSteps.length - 1" class="od-step-line" />
            </div>
            <div class="od-step-copy">
              <strong>{{ st.label }}</strong>
              <span class="tabular-nums">{{ st.time ? formatTime(st.time) : '待完成' }}</span>
            </div>
          </li>
        </ol>

        <div class="od-hint-bar">
          <el-icon :size="15"><InfoFilled /></el-icon>
          <span>{{ statusHint }}</span>
        </div>

        <!-- 异常 / 逾期 / 取消说明条 -->
        <div
          v-if="order.status === 'PAID' && Number(order.liveDeliveryOverdueDays) > 0"
          class="od-alert is-danger"
        >
          <strong>【平台逾期交货警告】</strong>
          出租方已超过约定起租日（{{ order.startDate }}）{{ order.liveDeliveryOverdueDays }} 天仍未送达；送达后将自动顺延起租日并在验收后退还逾期费用 ¥{{ formatMoney(order.liveDeliveryOverdueRefund) }}。
        </div>
        <div v-else-if="Number(order.deliveryOverdueDays) > 0" class="od-alert is-amber">
          <strong>【逾期交货费用调整】</strong>
          出租方逾期交货 {{ order.deliveryOverdueDays }} 天，起租日已顺延至 {{ order.actualStartDate || order.startDate }}，{{ order.status === 'FINISHED' ? '已自动退还' : '归还结算后将自动退还' }}租用人 ¥{{ formatMoney(order.deliveryOverdueRefund) }}。
        </div>

        <div
          v-if="(order.status === 'RENTING' || order.status === 'OVERDUE') && Number(order.liveReturnOverdueDays) > 0"
          class="od-alert is-danger"
        >
          <strong>【平台逾期归还警告】</strong>
          已超过约定归还日（{{ order.effectiveDueDate || order.endDate }}）{{ order.liveReturnOverdueDays }} 天未归还，当前累计追加逾期费用 ¥{{ formatMoney(order.liveReturnOverdueFee) }}，出租方确认物品完好后将自动扣收。
        </div>
        <div v-else-if="Number(order.returnOverdueDays) > 0" class="od-alert is-danger">
          <strong>【逾期归还追加费用】</strong>
          租用人逾期归还 {{ order.returnOverdueDays }} 天，{{ order.status === 'FINISHED' ? '已自动追加逾期费用' : '出租方确认物品完好后将自动追加费用' }} ¥{{ formatMoney(order.returnOverdueFee) }}。
        </div>

        <div v-if="order.disputeReason" class="od-alert is-danger">
          <strong>【争议 / 损坏说明】</strong>{{ order.disputeReason }}
        </div>
        <div v-if="order.cancelReason" class="od-alert is-muted">
          <strong>【取消说明】</strong>{{ order.cancelReason }}
        </div>
        <div v-if="order.finishRemark" class="od-alert is-ok">
          <strong>【完成说明】</strong>{{ order.finishRemark }}
        </div>
      </section>

      <!-- 主体双栏（65% 主信息 / 35% 侧边汇总） -->
      <div class="od-grid">
        <!-- 左栏 -->
        <div class="od-main">
          <!-- 争议仲裁进度与结果（存在争议记录时醒目展示） -->
          <section v-if="hasDisputeRecord" class="od-card od-dispute-card" :class="order.status === 'DISPUTED' ? 'is-active' : 'is-resolved'">
            <div class="od-card-head">
              <div class="od-dispute-head-left">
                <h2 class="od-card-title" style="margin: 0">争议仲裁进度与结果</h2>
                <span class="od-dispute-badge" :class="order.status === 'DISPUTED' ? 'is-danger' : 'is-ok'">
                  {{ order.status === 'DISPUTED' ? '平台仲裁处理中' : '平台已仲裁结单' }}
                </span>
              </div>
              <button
                v-if="user.isAdmin"
                type="button"
                class="od-inline-btn"
                @click="router.push({ path: '/admin/disputes', query: { orderId: String(order.id) } })"
              >前往仲裁台 →</button>
            </div>

            <ol class="od-arb-steps">
              <li class="is-done">
                <span class="od-arb-dot">1</span>
                <div>
                  <strong>发起损坏争议</strong>
                  <span>{{ order.disputeAt ? formatTime(order.disputeAt) : '已提交' }}</span>
                </div>
              </li>
              <li :class="deductionLogs.length || order.status === 'FINISHED' ? 'is-done' : 'is-current'">
                <span class="od-arb-dot">2</span>
                <div>
                  <strong>平台定损赔付</strong>
                  <span>{{ deductionLogs.length ? `已扣赔 ¥${formatMoney(deductedAmountValue)}（${deductionLogs.length} 笔）` : (order.status === 'FINISHED' ? '无押金扣款' : '管理员核查中') }}</span>
                </div>
              </li>
              <li :class="order.status === 'FINISHED' ? 'is-done' : ''">
                <span class="od-arb-dot">3</span>
                <div>
                  <strong>仲裁结单清算</strong>
                  <span>{{ order.status === 'FINISHED' ? (order.finishedAt ? formatTime(order.finishedAt) : '已结单') : '待结单' }}</span>
                </div>
              </li>
            </ol>

            <div class="od-arb-box is-danger">
              <strong>出租方登记的争议说明</strong>
              <p>{{ order.disputeReason || '出租方已登记物品损坏并申请平台仲裁' }}</p>
            </div>

            <div v-if="deductionLogs.length" class="od-arb-logs">
              <div class="od-arb-logs-head">
                <strong>押金定损赔付流水</strong>
                <span>累计扣赔 ¥{{ formatMoney(deductedAmountValue) }} · 剩余押金 ¥{{ formatMoney(remainingDepositValue) }}</span>
              </div>
              <div v-for="log in deductionLogs" :key="log.id" class="od-arb-log-row">
                <span class="od-arb-log-amt tabular-nums">-¥{{ formatMoney(log.amount) }}</span>
                <span class="od-arb-log-remark">{{ log.remark || '平台仲裁定损赔付' }}</span>
                <span class="od-arb-log-time tabular-nums">{{ formatTime(log.createdAt) }}</span>
              </div>
            </div>

            <div v-if="order.status === 'FINISHED'" class="od-arb-box is-ok">
              <strong>平台仲裁结单结论</strong>
              <p>
                {{ order.finishRemark || '平台已完成争议仲裁结单' }}
                （{{ deductedAmountValue > 0 ? `累计赔付押金 ¥${formatMoney(deductedAmountValue)}，退还租用人剩余押金 ¥${formatMoney(remainingDepositValue)}` : `无押金扣款，全额退还租用人押金 ¥${formatMoney(order.depositAmount)}` }}）
              </p>
            </div>
          </section>

          <!-- 租赁物品与租期 -->
          <section class="od-card">
            <h2 class="od-card-title">租赁物品与租期</h2>
            <div class="od-item-box">
              <router-link :to="'/items/' + order.itemId" class="od-item-thumb">
                <img :src="itemThumb" :alt="order.itemTitle" @error="thumbFailed = true" />
              </router-link>
              <div class="od-item-info">
                <router-link :to="'/items/' + order.itemId" class="od-item-title">{{ order.itemTitle }}</router-link>
                <div class="od-item-tags">
                  <span v-if="order.itemCategoryName" class="od-chip">{{ order.itemCategoryName }}</span>
                  <span v-if="order.itemLocation" class="od-chip is-muted">{{ order.itemLocation }}</span>
                </div>
                <div class="od-period-grid">
                  <div class="od-period-cell">
                    <span>约定租期</span>
                    <strong class="tabular-nums">{{ order.startDate }} 至 {{ order.endDate }}</strong>
                  </div>
                  <div class="od-period-cell">
                    <span>租借天数</span>
                    <strong class="tabular-nums">共 {{ order.days }} 天</strong>
                  </div>
                  <div v-if="order.actualStartDate && order.actualStartDate !== order.startDate" class="od-period-cell is-warn">
                    <span>实际起租日（已顺延）</span>
                    <strong class="tabular-nums">{{ order.actualStartDate }}</strong>
                  </div>
                </div>
              </div>
            </div>

            <div v-if="order.applyRemark" class="od-remark-box">
              <span>租用备注</span>
              <p>{{ order.applyRemark }}</p>
            </div>
          </section>

          <!-- 取货地址与地图 -->
          <section class="od-card">
            <div class="od-card-head">
              <h2 class="od-card-title">取货与交接地址</h2>
              <button v-if="addressText" type="button" class="od-inline-btn" @click="copyAddress">复制地址</button>
            </div>

            <div class="od-addr-summary">
              <span class="od-addr-pin"><el-icon :size="18"><Location /></el-icon></span>
              <div class="od-addr-copy">
                <div class="od-addr-contact">
                  <strong>{{ order.deliveryReceiver || order.ownerNickname || '联系人' }}</strong>
                  <span v-if="order.deliveryPhone" class="tabular-nums">{{ order.deliveryPhone }}</span>
                  <span class="od-chip is-brand">出租方默认地址</span>
                </div>
                <p class="od-addr-detail">{{ addressText || '双方协商取货地点' }}</p>
              </div>
            </div>

            <div class="od-map-wrap">
              <MiniMap
                v-if="order.itemLatitude != null && order.itemLongitude != null"
                :latitude="order.itemLatitude"
                :longitude="order.itemLongitude"
                :name="order.itemLocation || order.itemTitle"
                :height="240"
              />
              <p v-else class="od-map-empty">该物品未设置地图坐标，请按上述出租方默认地址当面交接。</p>
            </div>
          </section>

          <!-- 订单评价 -->
          <section id="review" class="od-card">
            <h2 class="od-card-title">订单评价</h2>

            <div v-if="order.reviews?.length" class="od-reviews">
              <div v-for="r in order.reviews" :key="r.id" class="od-review-item">
                <img class="od-review-avatar" :src="avatarUrl(r.reviewerAvatar)" :alt="r.reviewerNickname" />
                <div class="od-review-body">
                  <div class="od-review-head">
                    <strong>{{ r.reviewerNickname }}</strong>
                    <el-tag size="small" effect="light" type="primary">{{ r.score }} 分</el-tag>
                    <span v-if="r.createdAt" class="od-review-time tabular-nums">{{ formatTime(r.createdAt) }}</span>
                  </div>
                  <p>{{ r.content || '默认好评' }}</p>
                </div>
              </div>
            </div>
            <el-empty v-else-if="order.status !== 'FINISHED'" description="订单完成后双方可进行互评" :image-size="64" />
            <p v-else-if="order.reviewed" class="muted" style="margin: 0">暂无对方评价。</p>

            <el-form
              v-if="order.status === 'FINISHED' && !order.reviewed"
              label-position="top"
              class="od-review-form"
            >
              <el-form-item label="为对方评分">
                <el-rate v-model="review.score" />
              </el-form-item>
              <el-form-item label="评价内容">
                <el-input
                  v-model="review.content"
                  type="textarea"
                  :rows="3"
                  maxlength="500"
                  show-word-limit
                  placeholder="说说这次租赁体验吧"
                />
              </el-form-item>
              <el-button type="primary" :loading="acting" @click="submitReview">提交评价</el-button>
            </el-form>
          </section>
        </div>

        <!-- 右栏（吸顶） -->
        <aside class="od-side">
          <!-- 费用明细汇总 -->
          <section class="od-card">
            <h2 class="od-card-title">费用明细</h2>
            <div class="od-fee-list">
              <div class="od-fee-row">
                <span>日租金</span>
                <span class="tabular-nums">¥{{ formatMoney(order.dailyPrice) }} / 天</span>
              </div>
              <div class="od-fee-row">
                <span>租金小计（{{ order.days }} 天）</span>
                <strong class="tabular-nums">¥{{ formatMoney(order.rentAmount) }}</strong>
              </div>
              <div class="od-fee-row">
                <span>可退押金（验收完好后原退）</span>
                <strong class="tabular-nums">¥{{ formatMoney(order.depositAmount) }}</strong>
              </div>
              <div v-if="deliveryRefundValue > 0" class="od-fee-row is-ok">
                <span>逾期交货退费</span>
                <strong class="tabular-nums">-¥{{ formatMoney(deliveryRefundValue) }}</strong>
              </div>
              <div v-if="returnOverdueFeeValue > 0" class="od-fee-row is-danger">
                <span>逾期归还追加费用</span>
                <strong class="tabular-nums">+¥{{ formatMoney(returnOverdueFeeValue) }}</strong>
              </div>
              <div v-if="deductedAmountValue > 0" class="od-fee-row is-danger">
                <span>平台仲裁押金扣赔</span>
                <strong class="tabular-nums">-¥{{ formatMoney(deductedAmountValue) }}</strong>
              </div>
              <div v-if="hasDisputeRecord" class="od-fee-row is-ok">
                <span>{{ order.status === 'FINISHED' ? '已退还剩余押金' : '当前剩余可退押金' }}</span>
                <strong class="tabular-nums">¥{{ formatMoney(remainingDepositValue) }}</strong>
              </div>
              <div class="od-fee-total">
                <span>订单合计</span>
                <strong class="tabular-nums">¥{{ formatMoney(order.totalAmount) }}</strong>
              </div>
            </div>

            <div v-if="availableActions.length" class="od-side-actions">
              <button
                v-for="a in availableActions"
                :key="'side-' + a"
                type="button"
                class="od-btn od-btn--full"
                :class="PRIMARY_ACTIONS.has(a) ? 'od-btn--primary' : 'od-btn--subtle'"
                :disabled="acting"
                @click="act(a)"
              >{{ ORDER_ACTION_LABEL[a] }}</button>
            </div>
          </section>

          <!-- 交易对方信息 -->
          <section class="od-card">
            <h2 class="od-card-title">{{ counterpart.roleLabel }}信息</h2>
            <div class="od-peer-box">
              <img class="od-peer-avatar" :src="counterpart.avatar" :alt="counterpart.name" />
              <div class="od-peer-copy">
                <div class="od-peer-name-row">
                  <strong>{{ counterpart.name }}</strong>
                  <span v-if="follows.isFollowing(counterpart.id)" class="od-chip is-brand">已关注</span>
                </div>
                <span class="od-peer-sub">租租侠实名认证用户</span>
              </div>
            </div>
            <div class="od-peer-actions">
              <button type="button" class="od-btn od-btn--ghost" :disabled="contactBusy" @click="contactPeer">发消息</button>
              <button
                v-if="counterpart.id"
                type="button"
                class="od-btn od-btn--ghost"
                @click="router.push('/credit/' + counterpart.id)"
              >TA 的主页</button>
            </div>
          </section>

          <!-- 时间节点记录 -->
          <section v-if="timelineEntries.length" class="od-card">
            <h2 class="od-card-title">时间记录</h2>
            <ul class="od-time-list">
              <li v-for="t in timelineEntries" :key="t.label">
                <span>{{ t.label }}</span>
                <strong class="tabular-nums">{{ t.value }}</strong>
              </li>
            </ul>
          </section>
        </aside>
      </div>
    </template>

    <OrderActionDialog
      v-model="actionDialog.open"
      :action="actionDialog.action"
      :payload="actionDialog.payload"
      :loading="acting"
      @confirm="confirmOrderAction"
    />
  </div>
</template>

<style scoped>
.od-page {
  max-width: 1180px;
  margin-inline: auto;
  padding-bottom: 48px;
}

.od-crumb {
  margin: 4px 0 8px;
}

.od-back {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px 6px 8px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--muted, #595959);
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.od-back:hover {
  background: var(--surface, #f7f7f7);
  color: var(--brand, #fe1251);
}

.od-skeleton {
  background: #fff;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: 18px;
  padding: 28px;
}

/* 顶部栏 */
.od-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 18px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}

.od-title-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.od-head h1 {
  margin: 0;
  font-family: var(--font-display);
  font-size: 30px;
  font-weight: 800;
  letter-spacing: -0.025em;
  color: var(--ink-strong, #1d1d1d);
}

.od-status-pill {
  display: inline-flex;
  align-items: center;
  height: 28px;
  padding: 0 12px;
  border-radius: 999px;
  font-size: 12.5px;
  font-weight: 700;
}
.od-status-pill.tone-amber { background: #fff5e6; color: #c77100; }
.od-status-pill.tone-blue { background: #ebf4ff; color: #1d6ce0; }
.od-status-pill.tone-green { background: #ebf9f1; color: #1d8a4b; }
.od-status-pill.tone-red { background: #fff0f1; color: #d92d38; }
.od-status-pill.tone-gray { background: #f2f3f5; color: #7a828f; }

.od-no-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 6px;
  font-size: 13px;
  color: var(--subtle, #6f6f6f);
}

.od-dot {
  color: var(--line-strong, #e2e2e2);
}

.od-inline-link {
  border: 0;
  background: none;
  padding: 0;
  font: inherit;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--brand, #fe1251);
  cursor: pointer;
}

.od-inline-link:hover {
  text-decoration: underline;
}

.od-head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

/* 通用卡片 */
.od-card {
  background: #fff;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: 18px;
  padding: 22px 24px;
}

.od-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.od-card-head .od-card-title {
  margin-bottom: 0;
}

.od-card-title {
  margin: 0 0 16px;
  font-family: var(--font-display);
  font-size: 16px;
  font-weight: 800;
  letter-spacing: -0.015em;
  color: var(--ink-strong, #1d1d1d);
}

/* 进度条 */
.od-progress-card {
  margin-bottom: 20px;
}

.od-stepper {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 8px;
}

.od-step {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.od-step-line-wrap {
  display: flex;
  align-items: center;
}

.od-step-node {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 12px;
  font-weight: 700;
  flex: none;
  background: var(--surface, #f7f7f7);
  border: 1.5px solid var(--line-strong, #e2e2e2);
  color: var(--subtle, #6f6f6f);
}

.od-step.is-done .od-step-node {
  background: var(--brand, #fe1251);
  border-color: var(--brand, #fe1251);
  color: #fff;
}

.od-step.is-active .od-step-node {
  background: #fff;
  border-color: var(--brand, #fe1251);
  color: var(--brand, #fe1251);
  box-shadow: 0 0 0 4px rgba(254, 18, 81, 0.14);
}

.od-step-line {
  flex: 1;
  height: 2px;
  margin: 0 8px;
  border-radius: 2px;
  background: var(--line, #f1f1f1);
}

.od-step.is-done .od-step-line {
  background: var(--brand, #fe1251);
}

.od-step-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.od-step-copy strong {
  font-size: 13.5px;
  color: var(--ink-strong, #1d1d1d);
}

.od-step.is-upcoming .od-step-copy strong {
  color: var(--subtle, #6f6f6f);
  font-weight: 600;
}

.od-step.is-active .od-step-copy strong {
  color: var(--brand, #fe1251);
}

.od-step-copy span {
  font-size: 11.5px;
  color: var(--subtle, #6f6f6f);
}

.od-hint-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 18px;
  padding: 11px 14px;
  border-radius: 12px;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line, #f1f1f1);
  font-size: 13px;
  color: var(--ink, #333);
}

.od-hint-bar .el-icon {
  color: var(--brand, #fe1251);
  flex: none;
}

.od-alert {
  margin-top: 10px;
  padding: 10px 14px;
  border-radius: 12px;
  font-size: 12.5px;
  line-height: 1.55;
}
.od-alert.is-danger { background: #fff2f3; border: 1px solid #ffc9ce; color: #b4232d; }
.od-alert.is-amber { background: #fff7e8; border: 1px solid #f7d9a4; color: #9b5b00; }
.od-alert.is-ok { background: #edf9f1; border: 1px solid #c6ebd3; color: #1f8b4c; }
.od-alert.is-muted { background: var(--surface, #f7f7f7); border: 1px solid var(--line-strong, #e2e2e2); color: var(--muted, #595959); }

/* 双栏布局 */
.od-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.65fr) minmax(300px, 1fr);
  gap: 20px;
  align-items: start;
}

.od-main,
.od-side {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.od-side {
  position: sticky;
  top: 96px;
}

/* 物品与租期 */
.od-item-box {
  display: flex;
  align-items: flex-start;
  gap: 18px;
}

.od-item-thumb {
  width: 112px;
  height: 112px;
  border-radius: 14px;
  overflow: hidden;
  border: 1px solid var(--line, #f1f1f1);
  background: var(--surface, #f7f7f7);
  flex: none;
  display: block;
}

.od-item-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.od-item-info {
  flex: 1;
  min-width: 0;
}

.od-item-title {
  font-size: 17px;
  font-weight: 800;
  color: var(--ink-strong, #1d1d1d);
  line-height: 1.4;
  display: inline-block;
  margin-bottom: 8px;
}

.od-item-title:hover {
  color: var(--brand, #fe1251);
}

.od-item-tags {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.od-chip {
  display: inline-flex;
  align-items: center;
  padding: 2px 9px;
  border-radius: 999px;
  background: var(--surface, #f7f7f7);
  color: var(--muted, #595959);
  font-size: 11.5px;
  font-weight: 600;
}

.od-chip.is-brand {
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
}

.od-chip.is-muted {
  background: #fff;
  border: 1px solid var(--line-strong, #e2e2e2);
}

.od-period-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: 10px;
}

.od-period-cell {
  padding: 10px 12px;
  border-radius: 12px;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line, #f1f1f1);
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.od-period-cell span {
  font-size: 11.5px;
  color: var(--subtle, #6f6f6f);
}

.od-period-cell strong {
  font-size: 13.5px;
  color: var(--ink-strong, #1d1d1d);
}

.od-period-cell.is-warn {
  background: #fff7e8;
  border-color: #f7d9a4;
}

.od-period-cell.is-warn strong {
  color: #9b5b00;
}

.od-remark-box {
  margin-top: 16px;
  padding: 12px 14px;
  border-radius: 12px;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line, #f1f1f1);
}

.od-remark-box span {
  display: block;
  font-size: 11.5px;
  font-weight: 600;
  color: var(--subtle, #6f6f6f);
  margin-bottom: 4px;
}

.od-remark-box p {
  margin: 0;
  font-size: 13.5px;
  color: var(--ink, #333);
  line-height: 1.6;
  white-space: pre-wrap;
}

/* 地址与地图 */
.od-inline-btn {
  height: 28px;
  padding: 0 12px;
  border: 1px solid var(--line-strong, #e2e2e2);
  border-radius: 999px;
  background: #fff;
  color: var(--muted, #595959);
  font: inherit;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s ease;
}

.od-inline-btn:hover {
  border-color: var(--brand, #fe1251);
  color: var(--brand, #fe1251);
  background: var(--brand-soft, #fff0f4);
}

.od-addr-summary {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 14px 16px;
  border-radius: 14px;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line, #f1f1f1);
}

.od-addr-pin {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
  display: grid;
  place-items: center;
  flex: none;
}

.od-addr-copy {
  flex: 1;
  min-width: 0;
}

.od-addr-contact {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 14px;
  color: var(--ink-strong, #1d1d1d);
}

.od-addr-contact span.tabular-nums {
  font-size: 13px;
  color: var(--muted, #595959);
}

.od-addr-detail {
  margin: 6px 0 0;
  font-size: 13.5px;
  color: var(--ink, #333);
  line-height: 1.6;
}

.od-map-wrap {
  margin-top: 14px;
}

.od-map-empty {
  margin: 0;
  font-size: 13px;
  color: var(--subtle, #6f6f6f);
}

/* 评价 */
.od-reviews {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.od-review-item {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 14px;
  border-radius: 14px;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line, #f1f1f1);
}

.od-review-avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  object-fit: cover;
  border: 1px solid var(--line, #f1f1f1);
  flex: none;
}

.od-review-body {
  flex: 1;
  min-width: 0;
}

.od-review-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 5px;
}

.od-review-head strong {
  font-size: 13.5px;
  color: var(--ink-strong, #1d1d1d);
}

.od-review-time {
  margin-left: auto;
  font-size: 11.5px;
  color: var(--subtle, #6f6f6f);
}

.od-review-body p {
  margin: 0;
  font-size: 13.5px;
  color: var(--muted, #595959);
  line-height: 1.6;
}

.od-review-form {
  margin-top: 16px;
  padding-top: 16px;
  border-top: 1px dashed var(--line, #f1f1f1);
}

/* 右栏：费用汇总 */
.od-fee-list {
  display: flex;
  flex-direction: column;
  gap: 11px;
}

.od-fee-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 13.5px;
  color: var(--muted, #595959);
}

.od-fee-row strong {
  color: var(--ink-strong, #1d1d1d);
  font-weight: 700;
}

.od-fee-row.is-ok,
.od-fee-row.is-ok strong {
  color: #1f8b4c;
}

.od-fee-row.is-danger,
.od-fee-row.is-danger strong {
  color: #d92d38;
}

.od-fee-total {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-top: 6px;
  padding-top: 14px;
  border-top: 1px solid var(--line, #f1f1f1);
  font-size: 14.5px;
  font-weight: 700;
  color: var(--ink-strong, #1d1d1d);
}

.od-fee-total strong {
  font-family: var(--font-display);
  font-size: 24px;
  font-weight: 800;
  color: var(--brand, #fe1251);
}

.od-side-actions {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px dashed var(--line, #f1f1f1);
}

/* 对方信息 */
.od-peer-box {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.od-peer-avatar {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  object-fit: cover;
  border: 1.5px solid var(--line, #f1f1f1);
  flex: none;
}

.od-peer-copy {
  flex: 1;
  min-width: 0;
}

.od-peer-name-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.od-peer-name-row strong {
  font-size: 15px;
  color: var(--ink-strong, #1d1d1d);
}

.od-peer-sub {
  display: block;
  margin-top: 2px;
  font-size: 12px;
  color: var(--subtle, #6f6f6f);
}

.od-peer-actions {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

/* 时间记录 */
.od-time-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.od-time-list li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 12.5px;
}

.od-time-list span {
  color: var(--subtle, #6f6f6f);
}

.od-time-list strong {
  color: var(--ink, #333);
  font-weight: 600;
}

/* 按钮 */
.od-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 36px;
  padding: 0 18px;
  border-radius: 999px;
  font: inherit;
  font-size: 13px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.16s ease;
}

.od-btn--full {
  width: 100%;
  height: 40px;
}

.od-btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.od-btn--primary {
  border: 1px solid var(--brand, #fe1251);
  background: var(--brand, #fe1251);
  color: #fff;
}

.od-btn--primary:hover:not(:disabled) {
  background: var(--brand-deep, #cf0d40);
  border-color: var(--brand-deep, #cf0d40);
}

.od-btn--ghost {
  border: 1px solid var(--line-strong, #e2e2e2);
  background: #fff;
  color: var(--ink, #333);
}

.od-btn--ghost:hover:not(:disabled) {
  border-color: var(--brand, #fe1251);
  color: var(--brand, #fe1251);
  background: var(--brand-soft, #fff0f4);
}

.od-btn--subtle {
  border: 1px solid var(--line-strong, #e2e2e2);
  background: var(--surface, #f7f7f7);
  color: var(--muted, #595959);
}

.od-btn--subtle:hover:not(:disabled) {
  border-color: #d0d0d0;
  color: var(--ink-strong, #1d1d1d);
}

/* ── 争议仲裁进度与结果卡 ── */
.od-dispute-card.is-active {
  border-color: #fecaca;
  background: linear-gradient(180deg, #fffafa 0%, #ffffff 36%);
}

.od-dispute-card.is-resolved {
  border-color: #bbf7d0;
  background: linear-gradient(180deg, #f6fef9 0%, #ffffff 36%);
}

.od-dispute-head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.od-dispute-badge {
  display: inline-flex;
  align-items: center;
  height: 24px;
  padding: 0 10px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 700;
}

.od-dispute-badge.is-danger {
  background: #fee2e2;
  color: #dc2626;
}

.od-dispute-badge.is-ok {
  background: #dcfce7;
  color: #059669;
}

.od-arb-steps {
  list-style: none;
  margin: 14px 0;
  padding: 12px 14px;
  border-radius: 12px;
  background: #f8f9fc;
  border: 1px solid #eef1f6;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.od-arb-steps li {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}

.od-arb-dot {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: #e2e8f0;
  color: #64748b;
  font-size: 11.5px;
  font-weight: 800;
  display: grid;
  place-items: center;
  flex: none;
}

.od-arb-steps li.is-done .od-arb-dot {
  background: #10b981;
  color: #fff;
}

.od-arb-steps li.is-current .od-arb-dot {
  background: #fe1251;
  color: #fff;
}

.od-arb-steps li strong {
  display: block;
  font-size: 12.5px;
  color: var(--ink-strong, #1d1d1d);
}

.od-arb-steps li span {
  font-size: 11.5px;
  color: var(--subtle, #7a7a7a);
}

.od-arb-box {
  padding: 12px 14px;
  border-radius: 10px;
  margin-top: 10px;
}

.od-arb-box strong {
  display: block;
  font-size: 12.5px;
  margin-bottom: 4px;
}

.od-arb-box p {
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
}

.od-arb-box.is-danger {
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #991b1b;
}

.od-arb-box.is-ok {
  background: #ecfdf5;
  border: 1px solid #a7f3d0;
  color: #065f46;
}

.od-arb-logs {
  margin-top: 12px;
  padding: 12px 14px;
  border-radius: 10px;
  background: #fffbeb;
  border: 1px solid #fde68a;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.od-arb-logs-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: #92400e;
}

.od-arb-log-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 10px;
  border-radius: 8px;
  background: #fff;
  border: 1px solid #fef3c7;
  font-size: 12.5px;
}

.od-arb-log-amt {
  font-weight: 800;
  color: #dc2626;
  white-space: nowrap;
}

.od-arb-log-remark {
  flex: 1;
  color: #1d1d1d;
}

.od-arb-log-time {
  font-size: 11.5px;
  color: #7a7a7a;
  white-space: nowrap;
}

@media (max-width: 920px) {
  .od-arb-steps {
    grid-template-columns: 1fr;
  }
  .od-grid {
    grid-template-columns: 1fr;
  }
  .od-side {
    position: static;
  }
  .od-stepper {
    grid-template-columns: 1fr;
    gap: 12px;
  }
  .od-step {
    flex-direction: row;
    align-items: center;
  }
  .od-step-line {
    display: none;
  }
}

@media (max-width: 600px) {
  .od-card {
    padding: 18px;
  }
  .od-item-box {
    flex-direction: column;
  }
}
</style>
