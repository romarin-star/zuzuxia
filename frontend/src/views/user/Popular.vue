<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import request from '@/api/request'
import HotRankingBoard from '@/components/HotRankingBoard.vue'
import { useUserStore } from '@/stores/user'

const user = useUserStore()

const categories = ref([])
const items = ref([])
const activeCategoryId = ref(null)
const busy = ref(true)
const error = ref('')

const categoryCounts = computed(() => {
  const map = new Map()
  for (const item of items.value) {
    const cid = Number(item.categoryId)
    map.set(cid, (map.get(cid) || 0) + 1)
  }
  return map
})

const visibleCategories = computed(() =>
  categories.value
    .map((c) => ({ ...c, count: categoryCounts.value.get(Number(c.id)) || 0 }))
    .filter((c) => c.count > 0)
)

const filteredItems = computed(() => {
  if (!activeCategoryId.value) return items.value
  return items.value.filter((i) => Number(i.categoryId) === Number(activeCategoryId.value))
})

async function load() {
  busy.value = true
  error.value = ''
  const [catsRes, itemsRes] = await Promise.allSettled([
    request.get('/categories'),
    request.get('/items', { params: { sort: 'hot', size: 50 } })
  ])
  if (catsRes.status === 'fulfilled') {
    categories.value = Array.isArray(catsRes.value) ? catsRes.value : []
  }
  if (itemsRes.status === 'fulfilled') {
    items.value = itemsRes.value?.list || []
  } else {
    error.value = itemsRes.reason?.message || '高人气好物加载失败，请稍后重试'
  }
  busy.value = false
}

onMounted(() => {
  load()
  window.addEventListener('zuzuxia:address-updated', load)
})
onUnmounted(() => {
  window.removeEventListener('zuzuxia:address-updated', load)
})
watch(() => user.token, load)
</script>

<template>
  <div class="popular-page">
    <el-alert
      v-if="error"
      :title="error"
      type="error"
      :closable="false"
      show-icon
      style="margin-bottom: 16px"
    >
      <template #default>
        <el-button link type="primary" size="small" @click="load()">重试</el-button>
      </template>
    </el-alert>

    <HotRankingBoard :items="filteredItems" :busy="busy" standalone>
      <template #filters>
        <div v-if="!busy && visibleCategories.length" class="cat-filter-bar" role="navigation" aria-label="按品类筛选高人气好物">
          <button
            type="button"
            class="cat-pill"
            :class="{ 'is-active': activeCategoryId === null }"
            @click="activeCategoryId = null"
          >
            全部可约
            <i>{{ items.length }}</i>
          </button>
          <button
            v-for="cat in visibleCategories"
            :key="cat.id"
            type="button"
            class="cat-pill"
            :class="{ 'is-active': Number(activeCategoryId) === Number(cat.id) }"
            @click="activeCategoryId = cat.id"
          >
            {{ cat.name }}
            <i>{{ cat.count }}</i>
          </button>
        </div>
      </template>
    </HotRankingBoard>

    <div class="popular-foot">
      <router-link class="all-items-link" to="/items">
        逛逛全部在租物品
        <el-icon :size="14"><ArrowRight /></el-icon>
      </router-link>
    </div>
  </div>
</template>

<style scoped>
.popular-page {
  padding: 6px 0 40px;
}

.cat-filter-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 20px;
}

.cat-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 14px;
  border-radius: 999px;
  border: 1px solid var(--line-strong, #e2e2e2);
  background: #fff;
  color: var(--ink, #333);
  font-family: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.16s ease;
}

.cat-pill:hover {
  border-color: var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
}

.cat-pill.is-active {
  background: var(--brand-soft, #fff0f4);
  border-color: var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
}

.cat-pill i {
  font-style: normal;
  font-size: 11.5px;
  color: var(--subtle, #6f6f6f);
  font-variant-numeric: tabular-nums;
}

.cat-pill.is-active i {
  color: var(--brand-deep, #cf0d40);
}

.popular-foot {
  display: flex;
  justify-content: center;
  margin-top: 28px;
}

.all-items-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 40px;
  padding: 0 22px;
  border-radius: 999px;
  border: 1.5px solid var(--line-strong, #e2e2e2);
  background: #fff;
  color: var(--ink-strong, #1d1d1d);
  font-size: 13.5px;
  font-weight: 700;
  text-decoration: none;
  transition: all 0.16s ease;
}

.all-items-link:hover {
  background: var(--ink-strong, #1d1d1d);
  border-color: var(--ink-strong, #1d1d1d);
  color: #fff;
}
</style>
