<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import ItemCard from '@/components/ItemCard.vue'
import ItemSkeleton from '@/components/ItemSkeleton.vue'
import { useUserStore } from '@/stores/user'
import { useAuthModalStore } from '@/stores/authModal'
import { useFavoritesStore } from '@/stores/favorites'
import { useFollowsStore } from '@/stores/follows'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const props = defineProps({
  items: { type: Array, default: () => [] },
  busy: { type: Boolean, default: false },
  standalone: { type: Boolean, default: false }
})

const user = useUserStore()
const authModal = useAuthModalStore()
const favorites = useFavoritesStore()
const follows = useFollowsStore()

const activeTab = ref('popular')
const failedIds = ref(new Set())

const tabs = [
  { key: 'popular', label: '高人气围观' },
  { key: 'favorite', label: '收藏最多' },
  { key: 'value', label: '低价好捡漏' }
]

const interestScoreOf = (item) => Number(item?.viewCount || 0) + Number(item?.favoriteCount || 0) * 18

const curatedItems = computed(() => {
  const list = Array.isArray(props.items) ? [...props.items] : []
  if (activeTab.value === 'favorite') {
    list.sort((a, b) => Number(b.favoriteCount || 0) - Number(a.favoriteCount || 0) || Number(b.viewCount || 0) - Number(a.viewCount || 0))
  } else if (activeTab.value === 'value') {
    list.sort((a, b) => Number(a.dailyPrice || 99999) - Number(b.dailyPrice || 99999) || interestScoreOf(b) - interestScoreOf(a))
  } else {
    list.sort((a, b) => interestScoreOf(b) - interestScoreOf(a))
  }
  return props.standalone ? list : list.slice(0, 9)
})

const leadItem = computed(() => curatedItems.value[0] || null)
const sideItems = computed(() => curatedItems.value.slice(1, 3))
const gridItems = computed(() => curatedItems.value.slice(3))

function imgOf(item) {
  if (!item) return ''
  if (failedIds.value.has(item.id)) return itemFallbackArt(item) || ''
  return itemArt(item) || itemFallbackArt(item) || ''
}

function onImgError(id) {
  if (failedIds.value.has(id)) return
  const next = new Set(failedIds.value)
  next.add(id)
  failedIds.value = next
}

function formatPrice(v) {
  const n = Number(v)
  return Number.isFinite(n) ? n.toFixed(n % 1 === 0 ? 0 : 2) : '--'
}

function formatDeposit(v) {
  const n = Number(v)
  return Number.isFinite(n) ? n.toFixed(0) : '--'
}

function isSaved(id) {
  return favorites.state.ids.has(Number(id))
}

function isFollowed(item) {
  return follows.isFollowing(item?.ownerId, item?.ownerFollowed)
}

async function toggleFav(item) {
  if (!user.isLogin) {
    authModal.open({ reason: '请先登录后再收藏物品' })
    return
  }
  try {
    const added = await favorites.toggle(item.id)
    if (typeof added === 'boolean') {
      ElMessage.success(added ? '已加入收藏' : '已取消收藏')
    }
  } catch {}
}

function socialProof(item) {
  const views = Number(item?.viewCount || 0)
  const favs = Number(item?.favoriteCount || 0)
  if (activeTab.value === 'favorite') return `${favs} 人收藏 · ${views} 人看过`
  if (activeTab.value === 'value') return `押金 ¥${formatDeposit(item.deposit)} · ${views} 人看过`
  return `${views} 人看过 · ${favs} 人收藏`
}
</script>

<template>
  <section class="curated-board" :class="{ 'shell': !standalone, 'is-standalone': standalone }" aria-label="大家都在看">
    <!-- 顶栏：与「最新上架」同字号同节奏 -->
    <header class="cb-head">
      <h1 v-if="standalone" class="cb-title cb-title--static">大家都在看</h1>
      <router-link v-else class="cb-title" to="/popular">
        大家都在看
        <el-icon :size="18"><ArrowRight /></el-icon>
      </router-link>

      <div class="cb-tabs" role="tablist" aria-label="筛选维度">
        <button
          v-for="t in tabs"
          :key="t.key"
          type="button"
          role="tab"
          class="cb-tab"
          :class="{ 'is-active': activeTab === t.key }"
          :aria-selected="activeTab === t.key"
          @click="activeTab = t.key"
        >{{ t.label }}</button>
      </div>
    </header>

    <slot name="filters" />

    <!-- 骨架屏 -->
    <div v-if="busy" class="cb-skeleton">
      <div class="cb-sk-bento">
        <span class="cb-sk-box cb-sk-lead" />
        <div class="cb-sk-side">
          <span class="cb-sk-box cb-sk-sub" />
          <span class="cb-sk-box cb-sk-sub" />
        </div>
      </div>
      <ItemSkeleton :count="8" />
    </div>

    <!-- 空态 -->
    <p v-else-if="!curatedItems.length" class="cb-empty">暂时没有空档可约的好物，换个品类或去看看全部物品。</p>

    <!-- 主体：上方焦点 Bento + 下方与「全部物品」一致的按人气商品网格 -->
    <div v-else class="cb-body">
      <div class="cb-bento" :class="{ 'is-single': !sideItems.length }">
        <!-- 左侧焦点主卡（纯白亮色风格，与全站视觉完全统一） -->
        <article v-if="leadItem" class="lead-card">
          <router-link
            :to="'/items/' + leadItem.id"
            target="_blank"
            rel="noopener noreferrer"
            class="card-cover-link"
            :aria-label="'查看 ' + leadItem.title + '（日租 ¥' + formatPrice(leadItem.dailyPrice) + '）'"
          />

          <div class="lead-stage">
            <button
              type="button"
              class="fav-btn fav-btn--float"
              :class="{ 'is-saved': isSaved(leadItem.id) }"
              :aria-label="(isSaved(leadItem.id) ? '取消收藏：' : '收藏：') + leadItem.title"
              :disabled="favorites.state.loading || favorites.state.pending.has(Number(leadItem.id))"
              @click.prevent.stop="toggleFav(leadItem)"
            >
              <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true">
                <path
                  d="M12 2.5 14.47 8.6 21.03 9.06 15.99 13.3 17.58 19.69 12 16.2 6.42 19.69 8.01 13.3 2.97 9.06 9.53 8.6Z"
                  :fill="isSaved(leadItem.id) ? 'currentColor' : 'none'"
                  stroke="currentColor"
                  stroke-width="1.8"
                  stroke-linejoin="round"
                />
              </svg>
            </button>
            <img
              v-if="imgOf(leadItem)"
              :src="imgOf(leadItem)"
              :alt="leadItem.title"
              loading="eager"
              @error="onImgError(leadItem.id)"
            />
            <span v-else class="stage-empty">{{ leadItem.categoryName || '闲置好物' }}</span>
          </div>

          <div class="lead-body">
            <div class="meta-chips">
              <span class="chip chip--brand">{{ leadItem.categoryName || '闲置' }}</span>
              <span class="proof-text">{{ socialProof(leadItem) }}</span>
            </div>

            <h3 class="lead-title">{{ leadItem.title }}</h3>
            <p v-if="leadItem.description" class="lead-desc">{{ leadItem.description }}</p>

            <div class="owner-strip">
              <span class="owner-label">物主 {{ leadItem.ownerNickname || '认证用户' }}</span>
              <span v-if="isFollowed(leadItem)" class="followed-chip">已关注</span>
              <span v-if="leadItem.location" class="owner-loc" :title="leadItem.location">· {{ leadItem.location }}</span>
            </div>

            <div class="lead-foot">
              <div class="price-group">
                <span class="price-cur">¥</span>
                <strong class="price-num price-num--lg">{{ formatPrice(leadItem.dailyPrice) }}</strong>
                <span class="price-unit">/ 天</span>
                <span class="deposit-pill">押金 ¥{{ formatDeposit(leadItem.deposit) }}</span>
              </div>
              <span class="lead-cta">
                抢先约档
                <el-icon :size="14"><ArrowRight /></el-icon>
              </span>
            </div>
          </div>
        </article>

        <!-- 右侧两张横向精选卡 -->
        <div v-if="sideItems.length" class="side-stack">
          <article v-for="item in sideItems" :key="item.id" class="side-card">
            <router-link
              :to="'/items/' + item.id"
              target="_blank"
              rel="noopener noreferrer"
              class="card-cover-link"
              :aria-label="'查看 ' + item.title + '（日租 ¥' + formatPrice(item.dailyPrice) + '）'"
            />

            <div class="side-media">
              <img
                v-if="imgOf(item)"
                :src="imgOf(item)"
                :alt="item.title"
                loading="lazy"
                @error="onImgError(item.id)"
              />
              <span v-else class="stage-empty">{{ item.categoryName || '好物' }}</span>
            </div>

            <div class="side-body">
              <div class="side-top">
                <span class="chip">{{ item.categoryName || '闲置' }}</span>
                <button
                  type="button"
                  class="fav-btn"
                  :class="{ 'is-saved': isSaved(item.id) }"
                  :aria-label="(isSaved(item.id) ? '取消收藏：' : '收藏：') + item.title"
                  :disabled="favorites.state.loading || favorites.state.pending.has(Number(item.id))"
                  @click.prevent.stop="toggleFav(item)"
                >
                  <svg viewBox="0 0 24 24" width="15" height="15" aria-hidden="true">
                    <path
                      d="M12 2.5 14.47 8.6 21.03 9.06 15.99 13.3 17.58 19.69 12 16.2 6.42 19.69 8.01 13.3 2.97 9.06 9.53 8.6Z"
                      :fill="isSaved(item.id) ? 'currentColor' : 'none'"
                      stroke="currentColor"
                      stroke-width="1.8"
                      stroke-linejoin="round"
                    />
                  </svg>
                </button>
              </div>

              <h3 class="side-title">{{ item.title }}</h3>
              <p class="side-proof">{{ socialProof(item) }}</p>

              <div class="owner-strip owner-strip--compact">
                <span class="owner-label">{{ item.ownerNickname || '认证物主' }}</span>
                <span v-if="isFollowed(item)" class="followed-chip">已关注</span>
                <span v-if="item.location" class="owner-loc" :title="item.location">· {{ item.location }}</span>
              </div>

              <div class="side-foot">
                <div class="price-group">
                  <span class="price-cur">¥</span>
                  <strong class="price-num">{{ formatPrice(item.dailyPrice) }}</strong>
                  <span class="price-unit">/ 天</span>
                </div>
                <span class="deposit-text">押金 ¥{{ formatDeposit(item.deposit) }}</span>
              </div>
            </div>
          </article>
        </div>
      </div>

      <!-- 下方：与「全部物品」同款的完整商品卡片网格（按当前人气维度排序） -->
      <section v-if="gridItems.length" class="more-grid-section" aria-label="更多高人气好物">
        <header class="more-grid-head">
          <h3>更多高人气可约</h3>
          <span class="more-grid-count">共 {{ gridItems.length }} 件 · 按{{ tabs.find((t) => t.key === activeTab)?.label }}排序</span>
        </header>
        <div class="item-grid popular-item-grid">
          <ItemCard v-for="item in gridItems" :key="item.id" :item="item" />
        </div>
      </section>
    </div>
  </section>
</template>

<style scoped>
.curated-board {
  margin-top: 64px;
}

.curated-board.is-standalone {
  margin-top: 0;
}

.cb-title--static {
  margin: 0;
  cursor: default;
}

/* ── 顶栏（与「最新上架」字号、留白完全对齐） ── */
.cb-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 22px;
}

.cb-title {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-family: var(--font-display, inherit);
  font-size: 32px;
  font-weight: 800;
  line-height: 1.2;
  letter-spacing: -0.02em;
  color: var(--ink-strong, #1d1d1d);
  text-decoration: none;
}

.cb-tabs {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px;
  border-radius: 999px;
  background: var(--surface, #f7f7f7);
  border: 1px solid var(--line, #f1f1f1);
}

.cb-tab {
  border: none;
  background: transparent;
  color: var(--muted, #595959);
  font-family: inherit;
  font-size: 13px;
  font-weight: 700;
  padding: 7px 15px;
  border-radius: 999px;
  cursor: pointer;
  transition: all 0.16s ease;
}

.cb-tab:hover {
  color: var(--ink-strong, #1d1d1d);
}

.cb-tab.is-active {
  background: #fff;
  color: var(--ink-strong, #1d1d1d);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.08);
}

.card-cover-link {
  position: absolute;
  inset: 0;
  z-index: 1;
  border-radius: inherit;
}

.cb-empty {
  margin: 0;
  padding: 36px 20px;
  text-align: center;
  border-radius: 18px;
  background: var(--surface, #f7f7f7);
  color: var(--muted, #595959);
  font-size: 14px;
}

/* ── 主体 Bento（100% 亮色白卡，与全站 ItemCard / Discovery 完全同源） ── */
.cb-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.cb-bento {
  display: grid;
  grid-template-columns: 1.14fr 1fr;
  gap: 16px;
  align-items: stretch;
}

.cb-bento.is-single {
  grid-template-columns: 1fr;
}

.lead-card {
  position: relative;
  display: flex;
  flex-direction: column;
  padding: 18px;
  border-radius: 18px;
  background: #fff;
  border: 1px solid var(--line-strong, #e2e2e2);
  transition: transform 0.2s ease, box-shadow 0.2s ease, border-color 0.2s ease;
}

.lead-card:hover {
  transform: translateY(-2px);
  border-color: #d4d4d4;
  box-shadow: 0 14px 32px -14px rgba(0, 0, 0, 0.12);
}

.lead-stage {
  position: relative;
  width: 100%;
  aspect-ratio: 16 / 9;
  border-radius: 14px;
  background: var(--surface, #f7f7f7);
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 16px;
}

.lead-stage img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  transition: transform 0.3s ease;
}

.lead-card:hover .lead-stage img {
  transform: scale(1.04);
}

.lead-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  padding: 0 4px;
}

.meta-chips {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.chip {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 9px;
  border-radius: 999px;
  background: var(--surface, #f7f7f7);
  color: var(--muted, #595959);
  font-size: 11.5px;
  font-weight: 600;
}

.chip--brand {
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
  font-weight: 700;
}

.chip--xs {
  height: 20px;
  padding: 0 8px;
  font-size: 11px;
}

.proof-text {
  font-size: 12px;
  color: var(--subtle, #6f6f6f);
}

.lead-title {
  margin: 0 0 6px;
  font-size: 20px;
  font-weight: 800;
  letter-spacing: -0.02em;
  line-height: 1.3;
  color: var(--ink-strong, #1d1d1d);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.lead-desc {
  margin: 0 0 12px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--muted, #595959);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.owner-strip {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: nowrap;
  min-width: 0;
  overflow: hidden;
  font-size: 12px;
  color: var(--subtle, #6f6f6f);
  margin-bottom: 14px;
}

.owner-strip--compact {
  margin-bottom: 10px;
}

.owner-label {
  flex-shrink: 0;
  max-width: 55%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--ink, #333);
  font-weight: 600;
}

.followed-chip {
  flex-shrink: 0;
  white-space: nowrap;
  padding: 0 6px;
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
  font-size: 10.5px;
  font-weight: 700;
  line-height: 18px;
}

.owner-loc {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.lead-foot {
  margin-top: auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-top: 14px;
  border-top: 1px solid var(--line, #f1f1f1);
}

.price-group {
  display: inline-flex;
  align-items: baseline;
  gap: 2px;
  flex-wrap: wrap;
  font-variant-numeric: tabular-nums;
}

.price-cur {
  font-size: 14px;
  font-weight: 800;
  color: var(--brand, #fe1251);
}

.price-cur--sm {
  font-size: 12px;
}

.price-num {
  font-family: var(--font-display, inherit);
  font-size: 22px;
  font-weight: 900;
  letter-spacing: -0.02em;
  color: var(--brand, #fe1251);
  line-height: 1;
}

.price-num--lg {
  font-size: 28px;
}

.price-num--sm {
  font-size: 18px;
}

.price-unit {
  font-size: 12.5px;
  color: var(--subtle, #6f6f6f);
}

.price-unit--sm {
  font-size: 11px;
}

.deposit-pill {
  margin-left: 8px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--surface, #f7f7f7);
  color: var(--muted, #595959);
  font-size: 11.5px;
  font-weight: 600;
}

.deposit-text {
  font-size: 12px;
  color: var(--subtle, #6f6f6f);
}

.lead-cta {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 38px;
  padding: 0 18px;
  border-radius: 999px;
  background: var(--ink-strong, #1d1d1d);
  color: #fff;
  font-size: 13px;
  font-weight: 700;
  white-space: nowrap;
  transition: background-color 0.16s ease, transform 0.16s ease;
}

.lead-card:hover .lead-cta {
  background: var(--brand, #fe1251);
  transform: translateX(2px);
}

/* ── 右侧两张精选卡 ── */
.side-stack {
  display: grid;
  grid-template-rows: 1fr 1fr;
  gap: 16px;
}

.side-card {
  position: relative;
  display: flex;
  gap: 16px;
  padding: 16px;
  border-radius: 18px;
  background: #fff;
  border: 1px solid var(--line-strong, #e2e2e2);
  transition: transform 0.2s ease, box-shadow 0.2s ease, border-color 0.2s ease;
}

.side-card:hover {
  transform: translateY(-2px);
  border-color: #d4d4d4;
  box-shadow: 0 12px 26px -12px rgba(0, 0, 0, 0.11);
}

.side-media {
  position: relative;
  flex: 0 0 216px;
  aspect-ratio: 16 / 9;
  align-self: center;
  border-radius: 12px;
  background: var(--surface, #f7f7f7);
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
}

.side-media img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  transition: transform 0.26s ease;
}

.side-card:hover .side-media img {
  transform: scale(1.05);
}

.side-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.side-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}

.side-title {
  margin: 0 0 4px;
  font-size: 16px;
  font-weight: 800;
  line-height: 1.35;
  color: var(--ink-strong, #1d1d1d);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.side-proof {
  margin: 0 0 8px;
  font-size: 12px;
  color: var(--subtle, #6f6f6f);
}

.side-foot {
  margin-top: auto;
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  padding-top: 10px;
  border-top: 1px solid var(--line, #f1f1f1);
}

/* 收藏心形 */
.fav-btn {
  position: relative;
  z-index: 3;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  border: 1px solid var(--line-strong, #e2e2e2);
  background: rgba(255, 255, 255, 0.94);
  color: var(--muted, #595959);
  display: grid;
  place-items: center;
  cursor: pointer;
  transition: all 0.16s ease;
}

.fav-btn--float {
  position: absolute;
  top: 12px;
  right: 12px;
}

.fav-btn:hover {
  border-color: var(--line-strong, #e2e2e2);
  background: #fff;
  color: var(--ink-strong, #1d1d1d);
}

.fav-btn.is-saved {
  color: var(--star, #ffb300);
}

/* ── 下方：与「全部物品」一致的商品网格 ── */
.more-grid-section {
  margin-top: 20px;
}

.more-grid-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}

.more-grid-head h3 {
  margin: 0;
  font-family: var(--font-display, inherit);
  font-size: 20px;
  font-weight: 800;
  letter-spacing: -0.02em;
  color: var(--ink-strong, #1d1d1d);
}

.more-grid-count {
  font-size: 13px;
  color: var(--subtle, #6f6f6f);
}

.popular-item-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 18px;
}

.stage-empty {
  font-size: 12px;
  color: var(--subtle, #8c8c8c);
}

/* ── 骨架屏 ── */
.cb-skeleton { display: flex; flex-direction: column; gap: 22px; }
.cb-sk-bento { display: grid; grid-template-columns: 1.14fr 1fr; gap: 16px; }
.cb-sk-side { display: grid; grid-template-rows: 1fr 1fr; gap: 16px; }
.cb-sk-box {
  display: block;
  border-radius: 18px;
  background: linear-gradient(90deg, #f5f5f5 25%, #ececec 50%, #f5f5f5 75%);
  background-size: 200% 100%;
  animation: cbShimmer 1.4s infinite;
}
.cb-sk-lead { height: 430px; }
.cb-sk-sub { height: 207px; }

@keyframes cbShimmer {
  0% { background-position: 200% 0; }
  100% { background-position: -200% 0; }
}

@media (max-width: 1120px) {
  .popular-item-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 960px) {
  .cb-bento,
  .cb-sk-bento {
    grid-template-columns: 1fr;
  }
  .popular-item-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 600px) {
  .cb-title { font-size: 26px; }
  .side-card { flex-direction: column; }
  .side-media { flex: none; height: 170px; }
  .popular-item-grid {
    grid-template-columns: 1fr;
  }
}
</style>
