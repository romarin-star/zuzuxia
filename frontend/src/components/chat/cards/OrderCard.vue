<script setup>
import { computed, ref } from 'vue'
import { ORDER_STATUS_META } from '@/utils/constants'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const props = defineProps({
  payload: { type: Object, required: true },
  context: { type: Object, default: null },
  paidOrders: { type: Object, default: null },
  isMine: { type: Boolean, default: false },
  currentUserId: { type: [Number, String], default: null },
})

const emit = defineEmits(['action'])

const thumbFailed = ref(false)

const items = computed(() => (Array.isArray(props.payload.items) ? props.payload.items : []))
const primaryItem = computed(() => items.value[0] || null)
const totalQty = computed(() => {
  if (!items.value.length) return 1
  return items.value.reduce((sum, it) => sum + Number(it?.qty ?? 1), 0) || 1
})

const PAID_STATUS_CODES = new Set(['PAID', 'RENTING', 'RETURNING', 'OVERDUE', 'DISPUTED', 'FINISHED'])

const sameOrderContext = computed(() => {
  if (!props.context) return false
  if (props.payload.orderDbId != null && props.context.orderDbId != null) {
    return Number(props.payload.orderDbId) === Number(props.context.orderDbId)
  }
  if (!props.payload.orderId || !props.context.orderId) return false
  return String(props.payload.orderId) === String(props.context.orderId)
})

const liveStatusCode = computed(() => {
  const fromPayload = props.payload.orderStatusCode
  if (fromPayload) return String(fromPayload).toUpperCase()
  if (sameOrderContext.value && props.context?.orderStatusCode) {
    return String(props.context.orderStatusCode).toUpperCase()
  }
  return ''
})

const isPaid = computed(() => {
  if (props.payload.paid === true) return true
  if (PAID_STATUS_CODES.has(liveStatusCode.value)) return true
  if (props.paidOrders) {
    if (props.payload.orderId && props.paidOrders.has(String(props.payload.orderId))) return true
    if (props.payload.orderDbId != null && props.paidOrders.has(`id:${props.payload.orderDbId}`)) return true
  }
  return /已支付/.test(String(props.payload.status || ''))
})

const isClosed = computed(() => {
  if (liveStatusCode.value === 'CANCELLED' || liveStatusCode.value === 'REJECTED') return true
  return /已取消|已拒绝|已关闭/.test(String(props.payload.status || ''))
})

const title = computed(() => props.payload.title || '租赁信息')
const statusText = computed(() => {
  if (liveStatusCode.value && ORDER_STATUS_META[liveStatusCode.value]?.label) {
    return ORDER_STATUS_META[liveStatusCode.value].label
  }
  if (isPaid.value) return ORDER_STATUS_META.PAID.label
  return props.payload.status || '处理中'
})

const statusTone = computed(() => {
  if (isClosed.value) return 'is-closed'
  if (isPaid.value) return 'is-active'
  const s = statusText.value
  if (/待支付|待确认|待处理|处理中|待审核|逾期|争议/.test(s)) return 'is-pending'
  return 'is-active'
})

const shortOrderNo = computed(() => {
  const raw = String(props.payload.orderId || '')
  if (raw.length <= 16) return raw
  return `${raw.slice(0, 8)}…${raw.slice(-6)}`
})

const itemTitle = computed(() => {
  return (
    props.payload.itemTitle ||
    primaryItem.value?.title ||
    (sameOrderContext.value ? props.context?.productTitle : '') ||
    '租赁物品'
  )
})

const itemThumb = computed(() => {
  const p = props.payload
  const ctx = sameOrderContext.value ? props.context : null
  const stub = {
    id: p.itemId ?? ctx?.productId,
    title: itemTitle.value,
    coverImage: p.itemCover || ctx?.productCover,
    categoryId: p.categoryId ?? ctx?.categoryId,
    categoryName: p.categoryName || ctx?.categoryName,
  }
  if (!stub.id && !stub.coverImage && !stub.categoryId && !stub.categoryName) return ''
  return thumbFailed.value ? itemFallbackArt(stub) : itemArt(stub) || itemFallbackArt(stub)
})

const periodParts = computed(() => {
  const raw = String(props.payload.rentPeriod || '').trim()
  if (!raw) return { range: '--', sub: '租期待定' }
  const parts = raw.split(/\s*·\s*/).filter(Boolean)
  const range = (parts[0] || raw).replace(/\s*-\s*/, ' ~ ')
  const subRaw = parts[1] || ''
  const sub = subRaw ? (subRaw.startsWith('共') ? subRaw : `共 ${subRaw}`) : '预计租期'
  return { range, sub }
})

const rentSub = computed(() => {
  if (isClosed.value) return '已取消'
  if (isPaid.value) return '已支付'
  return statusTone.value === 'is-pending' ? '待支付' : '租金合计'
})
const depositSub = computed(() => {
  if (isClosed.value) return '已解冻退回'
  if (isPaid.value) return '验收后原退'
  return statusTone.value === 'is-pending' ? '已冻结' : '验收后原退'
})

/** 只有消息接收方（租用方）在待支付状态下才展示「去支付」按钮，出租方（自动消息发起方）不显示支付按钮 */
const canShowPay = computed(() => {
  if (isPaid.value || isClosed.value) return false
  if (props.isMine) return false
  if (props.payload.renterId != null && props.currentUserId != null) {
    return Number(props.currentUserId) === Number(props.payload.renterId)
  }
  return true
})

/** 保持与电子租赁合同一致的按钮节奏：次按钮在左（线框），主按钮在右（品牌粉实心） */
const orderedActions = computed(() => {
  const raw = Array.isArray(props.payload.actions) ? props.payload.actions : []
  const list = !canShowPay.value
    ? raw.filter((a) => a?.key !== 'pay' && !/去支付/.test(String(a?.label || '')))
    : raw
  if (list.length <= 1) return list.map((a) => ({ ...a, isPrimary: true }))
  const [primary, ...rest] = list
  return [
    ...rest.map((a) => ({ ...a, isPrimary: false })),
    { ...primary, isPrimary: true },
  ]
})

function handleAction(action) {
  emit('action', {
    ...action,
    orderDbId: props.payload.orderDbId,
    orderId: props.payload.orderId,
  })
}
</script>

<template>
  <div class="contract-card order-card">
    <div class="contract-accent" aria-hidden="true" />

    <div class="contract-header">
      <div class="contract-seal" aria-hidden="true">
        <svg
          viewBox="0 0 24 24"
          width="18"
          height="18"
          fill="none"
          stroke="currentColor"
          stroke-width="1.8"
          stroke-linecap="round"
          stroke-linejoin="round"
        >
          <path d="M9 5H7a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2" />
          <rect x="9" y="3" width="6" height="4" rx="1" />
          <path d="M9 12h6" />
          <path d="M9 16h4" />
        </svg>
      </div>
      <div class="contract-head-copy">
        <div class="contract-title">{{ title }}</div>
        <div v-if="shortOrderNo" class="contract-no" :title="payload.orderId">编号 {{ shortOrderNo }}</div>
      </div>
      <span class="contract-status" :class="statusTone">
        <i class="contract-status-dot" />
        {{ statusText }}
      </span>
    </div>

    <div class="contract-content">
      <div class="contract-item">
        <div v-if="itemThumb" class="contract-item-thumb">
          <img :src="itemThumb" :alt="itemTitle" @error="thumbFailed = true" />
        </div>
        <div class="contract-item-info">
          <div class="contract-item-name">
            {{ itemTitle }}
            <span v-if="items.length > 1" class="order-item-more">等 {{ items.length }} 件</span>
          </div>
          <div class="contract-item-tags">
            <span v-if="payload.deposit != null" class="contract-chip is-muted">平台押金托管</span>
            <span v-if="totalQty > 1" class="contract-chip is-muted">共 {{ totalQty }} 件</span>
          </div>
        </div>
      </div>

      <div class="contract-metrics">
        <div class="contract-metric">
          <span class="metric-label">租期</span>
          <strong class="metric-val">{{ periodParts.range }}</strong>
          <span class="metric-sub">{{ periodParts.sub }}</span>
        </div>
        <div class="contract-metric">
          <span class="metric-label">租金</span>
          <strong class="metric-val is-price">¥{{ payload.amount ?? '--' }}</strong>
          <span class="metric-sub">{{ rentSub }}</span>
        </div>
        <div class="contract-metric">
          <span class="metric-label">押金</span>
          <strong class="metric-val">¥{{ payload.deposit ?? '--' }}</strong>
          <span class="metric-sub">{{ depositSub }}</span>
        </div>
      </div>
    </div>

    <div v-if="orderedActions.length" class="contract-footer">
      <button
        v-for="a in orderedActions"
        :key="a.key"
        type="button"
        class="contract-btn"
        :class="a.isPrimary ? 'contract-btn--primary' : 'contract-btn--ghost'"
        @click.stop="handleAction(a)"
      >
        {{ a.label }}
      </button>
    </div>
  </div>
</template>
