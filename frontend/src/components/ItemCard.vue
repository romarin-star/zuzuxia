<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { useFavoritesStore } from '@/stores/favorites'
import { itemArt } from '@/utils/storefront'

const props = defineProps({ item: { type: Object, required: true } })
const emit = defineEmits(['favorite-change'])

const failed = ref(false)
const user = useUserStore()
const favorites = useFavoritesStore()
const router = useRouter()
const route = useRoute()

const saved = computed(() => favorites.state.ids.has(Number(props.item.id)))
const art = computed(() => itemArt(props.item))
const price = computed(() => {
  const n = Number(props.item.dailyPrice)
  return Number.isFinite(n) ? n.toFixed(n % 1 === 0 ? 0 : 2) : '--'
})
const deposit = computed(() => {
  const n = Number(props.item.deposit)
  return Number.isFinite(n) ? n.toFixed(0) : '--'
})

async function favorite() {
  if (!user.isLogin) {
    ElMessage.info('登录后即可收藏心仪物品')
    return router.push({ path: '/login', query: { redirect: route.fullPath } })
  }
  try {
    const added = await favorites.toggle(props.item.id)
    if (typeof added === 'boolean') {
      ElMessage.success(added ? '已加入收藏' : '已取消收藏')
      emit('favorite-change', added)
    }
  } catch {}
}

watch(() => props.item.coverImage, () => (failed.value = false))
</script>

<template>
  <article class="goods-card">
    <!-- 整卡一个链接：整卡可点，Tab 只停一次 -->
    <router-link
      :to="'/items/' + item.id"
      class="goods-link"
      :aria-label="'查看 ' + item.title + '（日租 ¥' + price + '）'"
    />

    <div class="goods-media">
      <img v-if="art && !failed" :src="art" :alt="item.title" loading="lazy" @error="failed = true" />
      <span v-else class="goods-media-empty">{{ item.categoryName || '闲置好物' }}</span>
    </div>

    <button
      type="button"
      class="goods-heart"
      :class="{ 'is-saved': saved }"
      :aria-pressed="saved"
      :aria-label="(saved ? '取消收藏：' : '收藏：') + item.title"
      :disabled="favorites.state.loading || favorites.state.pending.has(Number(item.id))"
      @click.prevent.stop="favorite"
    >
      <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
        <!-- Lucide heart（ISC 许可） -->
        <path
          d="M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z"
          :fill="saved ? 'currentColor' : 'none'"
          stroke="currentColor"
          stroke-width="1.7"
          stroke-linejoin="round"
        />
      </svg>
    </button>

    <div class="goods-body">
      <h3 class="goods-title">{{ item.title }}</h3>

      <p class="goods-price">
        <strong>¥{{ price }}</strong>
        <span>/ 天</span>
      </p>

      <div class="goods-tags">
        <span class="goods-tag">押金 ¥{{ deposit }}</span>
        <span class="goods-tag goods-tag--light">{{ item.location || '地点协商' }}</span>
      </div>

      <div class="goods-meta">
        <span>{{ item.ownerNickname || '出租人' }}</span>
        <span>{{ item.viewCount || 0 }} 次浏览</span>
      </div>

      <span class="goods-cta" aria-hidden="true">查看详情</span>
      <div v-if="$slots.default" class="goods-slot"><slot /></div>
    </div>
  </article>
</template>

<style scoped>
.goods-card {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  background: #fff;
  border: 2px solid var(--line);
  border-radius: var(--radius-card);
  overflow: hidden;
  transition: border-color 0.18s ease;
}

.goods-card:hover {
  border-color: #dedede;
}

.goods-card:focus-within {
  border-color: var(--ink);
}

.goods-link {
  position: absolute;
  inset: 0;
  z-index: 1;
  border-radius: var(--radius-card);
}

.goods-link:focus-visible {
  outline: 2px solid var(--ink);
  outline-offset: -4px;
}

/* 图片区：浅灰底 + 居中商品，和参考站的商品卡一致 */
.goods-media {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 182px;
  padding: 22px 10px;
  background: var(--surface);
  overflow: hidden;
}

.goods-media img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
  transition: transform 0.2s ease-in;
}

.goods-card:hover .goods-media img {
  transform: scale(1.06);
}

.goods-media-empty {
  font-size: 12px;
  color: var(--subtle);
}

.goods-heart {
  position: absolute;
  top: 10px;
  right: 10px;
  z-index: 2;
  width: 32px;
  height: 32px;
  display: grid;
  place-items: center;
  border: 0;
  border-radius: 50%;
  background: #fff;
  color: #6d6d6d;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.08);
  cursor: pointer;
  transition: color 0.16s ease, background-color 0.16s ease;
}

.goods-heart:hover {
  color: var(--ink-strong);
}

.goods-heart.is-saved {
  color: var(--brand);
}

.goods-heart:disabled {
  opacity: 0.5;
  cursor: wait;
}

.goods-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  padding: 14px 16px 16px;
}

.goods-title {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow: hidden;
  min-height: 42px;
  margin: 0;
  font-size: 16px;
  font-weight: 800;
  line-height: 21px;
  letter-spacing: -0.01em;
  color: var(--ink);
}

.goods-price {
  display: flex;
  align-items: baseline;
  gap: 5px;
  margin: 8px 0 0;
}

.goods-price strong {
  font-size: 19px;
  font-weight: 800;
  letter-spacing: -0.02em;
  color: var(--brand);
  font-variant-numeric: tabular-nums;
}

.goods-price span {
  font-size: 13px;
  color: var(--muted);
}

.goods-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.goods-tag {
  padding: 3px 9px;
  border-radius: var(--radius-pill);
  background: var(--surface);
  font-size: 11px;
  font-weight: 600;
  color: var(--ink);
  white-space: nowrap;
}

.goods-tag--light {
  background: #fff;
  border: 1px solid var(--line);
  color: var(--muted);
  font-weight: 500;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
}

.goods-meta {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  margin: 12px 0 14px;
  font-size: 12px;
  color: #6b6b6b;
}

.goods-cta {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 38px;
  margin-top: auto;
  border: 1.5px solid var(--ink);
  border-radius: var(--radius-pill);
  font-size: 13px;
  font-weight: 700;
  color: var(--ink);
  transition: background-color 0.18s ease, color 0.18s ease, border-color 0.18s ease;
}

/* 整卡链接盖在按钮之上，悬停卡片时按钮反色作为反馈 */
.goods-card:hover .goods-cta {
  background: var(--ink-strong);
  border-color: var(--ink-strong);
  color: #fff;
}

.goods-slot {
  position: relative;
  z-index: 2;
  margin-top: 10px;
}
</style>
