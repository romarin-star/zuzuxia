<script setup>
import { computed, ref, watch } from 'vue'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const props = defineProps({
  conversation: { type: Object, default: null },
})

const emit = defineEmits(['action'])

const ctx = computed(() => props.conversation?.context || {})
const isOrder = computed(() => !!ctx.value.orderId)
const visible = computed(() => !!(ctx.value.productTitle || ctx.value.orderId))
const thumbFailed = ref(false)
watch(() => props.conversation?.id, () => { thumbFailed.value = false })

const thumb = computed(() => {
  const c = ctx.value
  if (!c.productCover && !c.productId) return ''
  const stub = { id: c.productId, title: c.productTitle, coverImage: c.productCover, categoryId: c.categoryId, categoryName: c.categoryName }
  return thumbFailed.value ? itemFallbackArt(stub) : (itemArt(stub) || itemFallbackArt(stub))
})

const meta = computed(() => {
  const c = ctx.value
  const parts = isOrder.value
    ? [c.rentPeriod, c.orderDeposit != null ? `押金 ¥${c.orderDeposit}` : '', c.orderStatus || '归还验收中']
    : [c.productDeposit != null ? `押金 ¥${c.productDeposit}` : '', c.productSku || '档期请咨询']
  return parts.filter(Boolean).join(' · ')
})
</script>

<template>
  <div
    v-if="visible"
    class="context-bar"
    role="button"
    tabindex="0"
    @click="emit('action', { context: ctx })"
    @keydown.enter.prevent="emit('action', { context: ctx })"
    @keydown.space.prevent="emit('action', { context: ctx })"
  >
    <div v-if="thumb" class="cb-thumb">
      <img :src="thumb" alt="" @error="thumbFailed = true" />
    </div>

    <div class="cb-main">
      <div class="cb-title">
        {{ isOrder ? `租借单 ${ctx.orderId}` : ctx.productTitle }}
      </div>
      <div class="cb-meta">{{ meta }}</div>
    </div>

    <div v-if="isOrder ? ctx.orderAmount != null : ctx.productPrice != null" class="cb-price">
      <template v-if="isOrder">
        <small>租金 ¥</small>{{ ctx.orderAmount }}
      </template>
      <template v-else>
        <small>¥</small>{{ ctx.productPrice }}<em>/天</em>
      </template>
    </div>

    <button type="button" class="cb-link" @click.stop="emit('action', { context: ctx })">
      {{ isOrder ? '查看租借单' : '查看物品' }}
    </button>
  </div>
</template>
