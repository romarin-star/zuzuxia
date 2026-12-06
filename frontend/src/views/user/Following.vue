<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useFollowsStore } from '@/stores/follows'
import { chatApi } from '@/api/chat'
import { avatarUrl, creditLevel } from '@/utils/constants'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const router = useRouter()
const follows = useFollowsStore()

const keyword = ref('')
const error = ref('')
const messagingId = ref(null)
const failedItemIds = ref(new Set())

function thumbOf(item) {
  if (failedItemIds.value.has(item.id)) return itemFallbackArt(item)
  return itemArt(item) || itemFallbackArt(item)
}

function onThumbError(itemId) {
  if (failedItemIds.value.has(itemId)) return
  const next = new Set(failedItemIds.value)
  next.add(itemId)
  failedItemIds.value = next
}

const filtered = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  const list = follows.state.list || []
  if (!kw) return list
  return list.filter((u) =>
    String(u.nickname || '').toLowerCase().includes(kw) ||
    String(u.username || '').toLowerCase().includes(kw)
  )
})

function formatDate(value) {
  if (!value) return '近期'
  return String(value).replace('T', ' ').slice(0, 10)
}

function formatPrice(value) {
  const n = Number(value)
  return Number.isFinite(n) ? n.toFixed(n % 1 === 0 ? 0 : 2) : '--'
}

async function load(force = true) {
  error.value = ''
  try {
    await follows.ensure(force, { silent: false })
  } catch (e) {
    error.value = e?.message || '加载关注列表失败'
  }
}

async function unfollow(u) {
  try {
    const res = await follows.setFollowing(u.userId, false)
    if (res) {
      ElMessage.success(`已取消关注 ${u.nickname || u.username || '该用户'}`)
    }
  } catch {}
}

async function contact(u) {
  if (messagingId.value != null) return
  messagingId.value = u.userId
  try {
    const conv = await chatApi.openConversation(u.userId)
    router.push({ path: '/messages', query: { convId: conv.id } })
  } catch {} finally {
    messagingId.value = null
  }
}

function viewOwnerItems(u) {
  router.push({
    path: '/items',
    query: {
      ownerId: String(u.userId),
      ownerName: u.nickname || u.username || ''
    }
  })
}

const onFocus = () => follows.ensure(true, { silent: true }).catch(() => {})

onMounted(() => {
  load(true)
  window.addEventListener('focus', onFocus)
})

onUnmounted(() => {
  window.removeEventListener('focus', onFocus)
})
</script>

<template>
  <div class="follows-page">
    <section class="follows-head">
      <div>
        <h1>我的关注</h1>
        <p class="follows-sub">
          共关注 <strong>{{ follows.state.list.length }}</strong> 位出租人，租赁页会在他们的名字后显示「已关注」标识。
        </p>
      </div>
      <div class="follows-toolbar">
        <el-input
          v-model="keyword"
          placeholder="搜索已关注的出租人"
          clearable
          class="follows-search"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button @click="router.push('/items')">全部物品</el-button>
      </div>
    </section>

    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" style="margin-bottom: 16px" />
    <el-button v-if="error" @click="load(true)" style="margin-bottom: 16px">重新加载</el-button>

    <el-skeleton v-if="follows.state.loading && !follows.state.list.length" :rows="5" animated />

    <div v-else-if="filtered.length" class="follows-list">
      <article v-for="u in filtered" :key="u.userId" class="follow-card">
        <div class="follow-card-top">
          <div class="follow-user">
            <el-avatar :size="54" :src="avatarUrl(u.avatar)" class="follow-avatar" />
            <div class="follow-info">
              <div class="follow-name-row">
                <h2 class="follow-name">{{ u.nickname || u.username }}</h2>
                <span class="followed-badge">已关注</span>
                <el-tag
                  v-if="u.realnameStatus === 'APPROVED'"
                  size="small"
                  type="success"
                  effect="plain"
                  round
                >已实名</el-tag>
              </div>
              <div class="follow-meta">
                <span class="follow-credit">
                  信用分 <strong>{{ u.creditScore ?? 80 }}</strong>
                  <el-tag :type="creditLevel(u.creditScore ?? 80).type" size="small" effect="light">
                    {{ creditLevel(u.creditScore ?? 80).label }}
                  </el-tag>
                </span>
                <span class="follow-dot">·</span>
                <span>{{ u.itemCount || 0 }} 件在租</span>
                <span class="follow-dot">·</span>
                <span>{{ u.followers || 0 }} 人关注</span>
                <span class="follow-dot">·</span>
                <span>关注于 {{ formatDate(u.followedAt) }}</span>
              </div>
            </div>
          </div>

          <div class="follow-actions">
            <el-button size="small" round @click="viewOwnerItems(u)">
              TA的闲置<template v-if="u.itemCount"> ({{ u.itemCount }})</template>
            </el-button>
            <el-button
              size="small"
              round
              :loading="messagingId === u.userId"
              @click="contact(u)"
            >发消息</el-button>
            <el-button size="small" round @click="router.push('/credit/' + u.userId)">TA 的主页</el-button>
            <button
              type="button"
              class="unfollow-pill"
              :disabled="follows.state.pending.has(Number(u.userId))"
              :aria-label="'取消关注 ' + (u.nickname || u.username)"
              @click="unfollow(u)"
            >
              <span class="label-default">
                <el-icon :size="12"><Check /></el-icon>
                已关注
              </span>
              <span class="label-hover">取消关注</span>
            </button>
          </div>
        </div>

        <div v-if="u.items?.length" class="follow-items">
          <router-link
            v-for="item in u.items"
            :key="item.id"
            :to="'/items/' + item.id"
            class="follow-item-chip"
          >
            <img v-if="thumbOf(item)" :src="thumbOf(item)" :alt="item.title" loading="lazy" @error="onThumbError(item.id)" />
            <div class="follow-item-copy">
              <strong class="follow-item-title">{{ item.title }}</strong>
              <span class="follow-item-price">¥{{ formatPrice(item.dailyPrice) }}<i>/天</i></span>
            </div>
          </router-link>
        </div>
      </article>
    </div>

    <el-empty
      v-else-if="!follows.state.loading && !error"
      :description="keyword.trim() ? '没有找到匹配的已关注出租人' : '还没有关注任何出租人，在物品详情或消息页点击关注后会出现在这里'"
    >
      <el-button v-if="keyword.trim()" @click="keyword = ''">清空搜索</el-button>
      <el-button v-else type="primary" @click="router.push('/items')">去逛逛全部物品</el-button>
    </el-empty>
  </div>
</template>

<style scoped>
.follows-page {
  padding-bottom: 32px;
}

.follows-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 18px;
  flex-wrap: wrap;
  padding: 8px 0 24px;
}

.follows-head h1 {
  margin: 0 0 8px;
  font-family: var(--font-display);
  font-size: 30px;
  font-weight: 800;
  letter-spacing: -0.025em;
  color: var(--ink-strong, #1d1d1d);
}

.follows-sub {
  margin: 0;
  font-size: 13.5px;
  color: var(--muted, #6b6b6b);
}

.follows-sub strong {
  color: var(--brand, #fe1251);
  font-variant-numeric: tabular-nums;
}

.follows-toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
}

.follows-search {
  width: 240px;
}

.follows-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.follow-card {
  background: #fff;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: var(--radius-card, 16px);
  padding: 20px 22px;
  transition: border-color 0.16s ease, box-shadow 0.16s ease;
}

.follow-card:hover {
  border-color: #e4e4e4;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.04);
}

.follow-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.follow-user {
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
  flex: 1;
}

.follow-avatar {
  flex: none;
  border: 1px solid var(--line, #f1f1f1);
}

.follow-info {
  min-width: 0;
  flex: 1;
}

.follow-name-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}

.follow-name {
  margin: 0;
  font-size: 17px;
  font-weight: 700;
  color: var(--ink, #333);
}

.followed-badge {
  display: inline-flex;
  align-items: center;
  padding: 1px 8px;
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
  font-size: 11px;
  font-weight: 600;
  line-height: 1.5;
  flex-shrink: 0;
}

.follow-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 13px;
  color: var(--muted, #6b6b6b);
}

.follow-credit {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.follow-credit strong {
  color: var(--ink, #333);
  font-variant-numeric: tabular-nums;
}

.follow-dot {
  color: var(--line-strong, #e2e2e2);
}

.follow-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  flex: none;
}

.unfollow-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 82px;
  height: 28px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid var(--brand-line, #ffd3de);
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
  font: inherit;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.16s ease;
}

.unfollow-pill .label-default {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.unfollow-pill .label-hover {
  display: none;
}

.unfollow-pill:hover {
  border-color: var(--line-strong, #e2e2e2);
  background: var(--surface, #f7f7f7);
  color: var(--muted, #6b6b6b);
}

.unfollow-pill:hover .label-default {
  display: none;
}

.unfollow-pill:hover .label-hover {
  display: inline;
}

.unfollow-pill:disabled {
  opacity: 0.55;
  cursor: wait;
}

.follow-items {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-top: 16px;
  padding-top: 16px;
  border-top: 1px solid var(--line, #f1f1f1);
}

.follow-item-chip {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 12px;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line, #f1f1f1);
  color: inherit;
  text-decoration: none;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.follow-item-chip:hover {
  border-color: var(--brand-line, #ffd3de);
  background: #fff;
}

.follow-item-chip img {
  width: 48px;
  height: 48px;
  border-radius: 8px;
  object-fit: contain;
  background: var(--surface, #f7f7f7);
  flex: none;
}

.follow-item-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.follow-item-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink, #333);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.follow-item-price {
  font-size: 13px;
  font-weight: 800;
  color: var(--brand, #fe1251);
  font-variant-numeric: tabular-nums;
}

.follow-item-price i {
  font-style: normal;
  font-size: 11px;
  font-weight: 500;
  color: var(--muted, #6b6b6b);
  margin-left: 1px;
}

@media (max-width: 820px) {
  .follow-items {
    grid-template-columns: minmax(0, 1fr);
  }
  .follows-search {
    width: 100%;
    flex: 1;
  }
}
</style>
