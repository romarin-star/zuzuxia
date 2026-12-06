<script setup>
import { computed, ref } from 'vue'
import { ORDER_STATUS_META } from '@/utils/constants'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const props = defineProps({
  payload: { type: Object, required: true },
})

const emit = defineEmits(['action'])

const expanded = ref(false)
const thumbFailed = ref(false)

const penalties = computed(() => props.payload.penalty || [])
const title = computed(() => props.payload.title || '电子租赁合同')
const statusText = computed(() => {
  const code = String(props.payload.orderStatusCode || '').toUpperCase()
  if (code && ORDER_STATUS_META[code]?.label) {
    return ORDER_STATUS_META[code].label
  }
  return props.payload.status || '待送达'
})

const statusTone = computed(() => {
  const code = String(props.payload.orderStatusCode || '').toUpperCase()
  if (code === 'CANCELLED' || code === 'REJECTED') return 'is-closed'
  if (code === 'OVERDUE' || code === 'DISPUTED' || code === 'PENDING' || code === 'RESERVED' || code === 'RETURNING') {
    return 'is-pending'
  }
  const s = statusText.value
  if (/已取消|已拒绝|已关闭/.test(s)) return 'is-closed'
  if (/待支付|待确认|待验收|逾期|争议/.test(s)) return 'is-pending'
  return 'is-active'
})
const shortContractNo = computed(() => {
  const raw = String(props.payload.contractId || '')
  if (raw.length <= 16) return raw
  return `${raw.slice(0, 8)}…${raw.slice(-6)}`
})

const itemThumb = computed(() => {
  const p = props.payload
  const stub = {
    id: p.itemId,
    title: p.itemTitle,
    coverImage: p.itemCover,
    categoryId: p.categoryId,
    categoryName: p.categoryName,
  }
  return thumbFailed.value ? itemFallbackArt(stub) : (itemArt(stub) || itemFallbackArt(stub))
})
</script>

<template>
  <div class="contract-card">
    <div class="contract-accent" aria-hidden="true" />

    <div class="contract-header">
      <div class="contract-seal" aria-hidden="true">
        <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
          <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z" />
          <polyline points="14 2 14 8 20 8" />
          <path d="m9 15 2 2 4-4" />
        </svg>
      </div>
      <div class="contract-head-copy">
        <div class="contract-title">{{ title }}</div>
        <div class="contract-no" :title="payload.contractId">编号 {{ shortContractNo }}</div>
      </div>
      <span class="contract-status" :class="statusTone">
        <i class="contract-status-dot" />
        {{ statusText }}
      </span>
    </div>

    <div class="contract-content">
      <div class="contract-item">
        <div v-if="itemThumb" class="contract-item-thumb">
          <img :src="itemThumb" :alt="payload.itemTitle" @error="thumbFailed = true" />
        </div>
        <div class="contract-item-info">
          <div class="contract-item-name">{{ payload.itemTitle || '租赁物品' }}</div>
          <div class="contract-item-tags">
            <span class="contract-chip is-muted">平台押金托管</span>
          </div>
        </div>
      </div>

      <div class="contract-metrics">
        <div class="contract-metric">
          <span class="metric-label">租期</span>
          <strong class="metric-val">{{ payload.startDate || '--' }} ~ {{ payload.endDate || '--' }}</strong>
          <span v-if="payload.days" class="metric-sub">共 {{ payload.days }} 天</span>
        </div>
        <div class="contract-metric">
          <span class="metric-label">租金</span>
          <strong class="metric-val is-price">¥{{ payload.rentAmount ?? '--' }}</strong>
          <span class="metric-sub">已托管</span>
        </div>
        <div class="contract-metric">
          <span class="metric-label">押金</span>
          <strong class="metric-val">¥{{ payload.deposit ?? '--' }}</strong>
          <span class="metric-sub">验收后原退</span>
        </div>
      </div>

      <div v-if="penalties.length" class="contract-terms">
        <button type="button" class="terms-toggle" @click.stop="expanded = !expanded">
          <span>履约与违约保障条款（{{ penalties.length }} 项）</span>
          <span class="terms-toggle-act">{{ expanded ? '收起' : '展开' }}</span>
        </button>
        <div v-if="expanded" class="terms-list">
          <div v-for="(p, i) in penalties" :key="i" class="term-row">
            <span class="term-tag">{{ p.label }}</span>
            <span class="term-desc">{{ p.text }}</span>
          </div>
        </div>
      </div>
    </div>

    <div class="contract-footer">
      <button v-if="penalties.length" type="button" class="contract-btn contract-btn--ghost" @click.stop="expanded = !expanded">
        {{ expanded ? '收起条款' : '查看条款' }}
      </button>
      <button
        type="button"
        class="contract-btn contract-btn--primary"
        @click.stop="emit('action', { key: 'viewContract', orderDbId: payload.orderDbId, orderId: payload.contractId, label: '查看订单详情' })"
      >
        查看订单详情
      </button>
    </div>
  </div>
</template>
