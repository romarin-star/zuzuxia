<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { useAuthModalStore } from '@/stores/authModal'
import { useFavoritesStore } from '@/stores/favorites'
import { useFollowsStore } from '@/stores/follows'
import { itemArt, itemFallbackArt } from '@/utils/storefront'
import { itemRentalStatusMeta } from '@/utils/constants'

const props = defineProps({
  item: { type: Object, required: true },
  showRentalStatus: { type: Boolean, default: false }
})
const emit = defineEmits(['favorite-change'])

const coverFailed = ref(false)
const fallbackFailed = ref(false)
const user = useUserStore()
const authModal = useAuthModalStore()
const favorites = useFavoritesStore()
const follows = useFollowsStore()

const rentalBadge = computed(() => itemRentalStatusMeta(props.item))
const saved = computed(() => favorites.state.ids.has(Number(props.item.id)))
const ownerFollowed = computed(() => follows.isFollowing(props.item.ownerId, props.item.ownerFollowed))
const primaryArt = computed(() => itemArt(props.item))
const fallbackArt = computed(() => itemFallbackArt(props.item))
const art = computed(() => (coverFailed.value ? fallbackArt.value : primaryArt.value))
const showArt = computed(() => Boolean(art.value) && !fallbackFailed.value)

function onArtError() {
  if (!coverFailed.value && fallbackArt.value && fallbackArt.value !== primaryArt.value) {
    coverFailed.value = true
  } else {
    fallbackFailed.value = true
  }
}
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
    authModal.open({ reason: '请先登录后再收藏物品' })
    return
  }
  try {
    const added = await favorites.toggle(props.item.id)
    if (typeof added === 'boolean') {
      ElMessage.success(added ? '已加入收藏' : '已取消收藏')
      emit('favorite-change', added)
    }
  } catch {}
}

watch(
  () => [props.item.id, props.item.coverImage],
  () => {
    coverFailed.value = false
    fallbackFailed.value = false
  }
)
</script>

<template>
  <article class="goods-card">
    <!-- 整卡一个链接：整卡可点，Tab 只停一次 -->
    <router-link
      :to="'/items/' + item.id"
      target="_blank"
      rel="noopener noreferrer"
      class="goods-link"
      :aria-label="'查看 ' + item.title + '（日租 ¥' + price + '）'"
    />

    <div class="goods-media">
      <img v-if="showArt" :src="art" :alt="item.title" loading="lazy" @error="onArtError" />
      <span v-else class="goods-media-empty">{{ item.categoryName || '闲置好物' }}</span>
    </div>

    <div class="goods-corner-badges">
      <span v-if="showRentalStatus" class="goods-rental-status" :class="'tone-' + rentalBadge.tone">
        {{ rentalBadge.label }}
      </span>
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
          <!-- 五角星：与顶栏「我的收藏」图标同款，收藏后填充黄色 -->
          <path
            d="M12 2.5 14.47 8.6 21.03 9.06 15.99 13.3 17.58 19.69 12 16.2 6.42 19.69 8.01 13.3 2.97 9.06 9.53 8.6Z"
            :fill="saved ? 'currentColor' : 'none'"
            stroke="currentColor"
            stroke-width="1.7"
            stroke-linejoin="round"
            stroke-linecap="round"
          />
        </svg>
      </button>
    </div>

    <div class="goods-body">
      <h3 class="goods-title">{{ item.title }}</h3>

      <p class="goods-price">
        <strong>¥{{ price }}</strong>
        <span>/ 天</span>
      </p>

      <div class="goods-tags">
        <span class="goods-tag">押金 ¥{{ deposit }}</span>
        <span class="goods-tag goods-tag--light" :title="item.location || '地点协商'">{{ item.location || '地点协商' }}</span>
      </div>

      <div class="goods-meta">
        <span class="goods-owner">
          <span class="goods-owner-name">{{ item.ownerNickname || '出租人' }}</span>
          <span v-if="ownerFollowed" class="followed-badge">已关注</span>
        </span>
        <span class="goods-views">{{ item.viewCount || 0 }} 次浏览</span>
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
  transition:
    transform 0.32s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)),
    box-shadow 0.32s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)),
    border-color 0.2s ease;
}

.goods-card:hover {
  transform: translateY(-5px);
  border-color: #e2e2e6;
  box-shadow: 0 16px 34px -18px rgba(15, 23, 42, 0.22), 0 4px 12px -4px rgba(15, 23, 42, 0.06);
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

/* 图片区：16:9 全幅实拍展示，无多余灰边 */
.goods-media {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  aspect-ratio: 16 / 9;
  padding: 0;
  background: var(--surface);
  overflow: hidden;
}

.goods-media img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  transition: transform 0.45s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1));
}

.goods-card:hover .goods-media img {
  transform: scale(1.055);
}

.goods-media-empty {
  font-size: 12px;
  color: var(--subtle);
}

.goods-corner-badges {
  position: absolute;
  top: 10px;
  right: 10px;
  z-index: 2;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  pointer-events: none;
}

.goods-heart {
  position: relative;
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
  pointer-events: auto;
  transition:
    color 0.16s ease,
    background-color 0.16s ease,
    transform 0.22s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)),
    box-shadow 0.2s ease;
}

.goods-heart:hover {
  color: var(--ink-strong, #1d1d1d);
  transform: scale(1.1);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.12);
}

.goods-heart:active {
  transform: scale(0.92);
}

.goods-heart.is-saved {
  color: var(--star, #ffb300);
}

.goods-heart.is-saved svg {
  animation: zzx-star-pop 0.36s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1));
}

.goods-heart:disabled {
  opacity: 0.5;
  cursor: wait;
}

.goods-rental-status {
  display: inline-flex;
  align-items: center;
  height: 26px;
  padding: 0 9px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.94);
  border: 1px solid var(--line-strong, #e2e2e2);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.08);
  font-size: 11.5px;
  font-weight: 700;
  line-height: 1;
  white-space: nowrap;
  user-select: none;
}

.goods-rental-status.tone-green {
  color: #1f8b4c;
  border-color: #b7eb8f;
}

.goods-rental-status.tone-blue {
  color: #1677ff;
  border-color: #91caff;
}

.goods-rental-status.tone-amber {
  color: #d46b08;
  border-color: #ffd591;
}

.goods-rental-status.tone-red {
  color: var(--brand, #fe1251);
  border-color: var(--brand-line, #ffd3de);
}

.goods-rental-status.tone-gray {
  color: var(--muted, #6b6b6b);
  border-color: var(--line-strong, #e2e2e2);
}

.goods-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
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
  flex-wrap: nowrap;
  align-items: center;
  gap: 6px;
  margin-top: 10px;
  min-width: 0;
  overflow: hidden;
}

.goods-tag {
  flex-shrink: 0;
  padding: 3px 9px;
  border-radius: var(--radius-pill);
  background: var(--surface);
  font-size: 11px;
  font-weight: 600;
  color: var(--ink);
  white-space: nowrap;
}

.goods-tag--light {
  flex: 0 1 auto;
  min-width: 0;
  background: #fff;
  border: 1px solid var(--line);
  color: var(--muted);
  font-weight: 500;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.goods-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin: 12px 0 14px;
  font-size: 12px;
  color: #6b6b6b;
}

.goods-owner {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-width: 0;
}

.goods-owner-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.followed-badge {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
  font-size: 11px;
  font-weight: 600;
  line-height: 1.4;
}

.goods-views {
  flex-shrink: 0;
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
