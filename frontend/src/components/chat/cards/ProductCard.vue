<script setup>
import { computed, ref } from 'vue'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const props = defineProps({
  payload: { type: Object, required: true },
})

const emit = defineEmits(['click'])
const thumbFailed = ref(false)

const coverSrc = computed(() => {
  const p = props.payload
  const stub = {
    id: p.productId,
    title: p.title,
    coverImage: p.cover,
    categoryName: Array.isArray(p.tags) ? p.tags[0] : '',
  }
  return thumbFailed.value ? itemFallbackArt(stub) : itemArt(stub) || itemFallbackArt(stub)
})

const isSvgArt = computed(() => String(coverSrc.value || '').startsWith('data:image/svg+xml'))

const tags = computed(() => {
  const p = props.payload
  const list = Array.isArray(p.tags) ? [...p.tags] : []
  if (p.stock != null) list.push(`可租 ${p.stock} 台`)
  return list
})
</script>

<template>
  <div
    class="card-msg"
    role="button"
    tabindex="0"
    @click="emit('click')"
    @keydown.enter.prevent="emit('click')"
    @keydown.space.prevent="emit('click')"
  >
    <div v-if="coverSrc" class="card-cover">
      <img :src="coverSrc" :alt="payload.title || '租赁物品'" :class="{ 'is-art': isSvgArt }" @error="thumbFailed = true" />
    </div>
    <div class="card-body">
      <div class="card-title">{{ payload.title || '租赁物品' }}</div>

      <div v-if="tags.length" class="card-tags">
        <span v-for="t in tags" :key="t" class="card-tag">{{ t }}</span>
      </div>

      <div class="card-foot">
        <span class="card-price">
          <small>¥</small>{{ payload.price ?? '--' }}<em>/{{ payload.priceUnit || '天' }}</em>
        </span>
        <span v-if="payload.deposit != null" class="card-stock">押金 ¥{{ payload.deposit }}</span>
      </div>
    </div>
  </div>
</template>
