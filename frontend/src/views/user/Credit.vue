<script setup>
import { ref, watch, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '@/api/request'
import { chatApi } from '@/api/chat'
import { useUserStore } from '@/stores/user'
import { useFollowsStore } from '@/stores/follows'
import { creditLevel, avatarUrl } from '@/utils/constants'
import ItemCard from '@/components/ItemCard.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const follows = useFollowsStore()

const credit = ref({})
const loading = ref(true)
const loadError = ref('')

const items = ref([])
const itemsPage = ref(1)
const itemsTotal = ref(0)
const itemsLoading = ref(false)

const rows = ref([])
const page = ref(1)
const total = ref(0)

const logs = ref([])
const logPage = ref(1)
const logTotal = ref(0)

const contactBusy = ref(false)
let loadSeq = 0

const level = computed(() => (credit.value.creditScore != null ? creditLevel(credit.value.creditScore) : null))
const isSelf = computed(() => Number(route.params.id) === Number(userStore.userInfo?.id))
const isFollowed = computed(() => !isSelf.value && follows.isFollowing(route.params.id))
const followPending = computed(() => follows.state.pending.has(Number(route.params.id)))
const pageTitle = computed(() => {
  if (isSelf.value) return '我的主页'
  return credit.value.nickname ? `${credit.value.nickname}的主页` : '用户主页'
})

async function toggleFollow() {
  if (!userStore.isLogin || isSelf.value) return
  try {
    const res = await follows.toggle(route.params.id)
    if (res) {
      ElMessage.success(res.following ? '已关注，可在关注列表中查看' : '已取消关注')
    }
  } catch {}
}

async function contactUser() {
  const targetId = Number(route.params.id)
  if (!userStore.isLogin || isSelf.value || !targetId || contactBusy.value) return
  contactBusy.value = true
  try {
    const conv = await chatApi.openConversation(targetId)
    router.push({ path: '/messages', query: { convId: conv.id } })
  } catch {} finally {
    contactBusy.value = false
  }
}

async function load() {
  const targetId = route.params.id
  if (!targetId) return
  const seq = ++loadSeq
  loading.value = true
  itemsLoading.value = true
  loadError.value = ''
  try {
    const [c, itRes, v] = await Promise.all([
      request.get('/user/' + targetId + '/credit'),
      request.get('/items/user/' + targetId, { params: { page: itemsPage.value, size: 8 } }),
      request.get('/reviews/user/' + targetId, { params: { page: page.value, size: 10 } })
    ])
    if (seq !== loadSeq) return
    credit.value = c || {}
    items.value = itRes?.list || []
    itemsTotal.value = itRes?.total || 0
    rows.value = v?.list || []
    total.value = v?.total || 0
  } catch (e) {
    if (seq === loadSeq) loadError.value = e?.message || '用户主页加载失败'
  } finally {
    if (seq === loadSeq) {
      loading.value = false
      itemsLoading.value = false
    }
  }
}

async function loadItems() {
  const targetId = route.params.id
  if (!targetId) return
  const seq = loadSeq
  itemsLoading.value = true
  try {
    const itRes = await request.get('/items/user/' + targetId, { params: { page: itemsPage.value, size: 8 } })
    if (seq !== loadSeq) return
    items.value = itRes?.list || []
    itemsTotal.value = itRes?.total || 0
  } catch {} finally {
    if (seq === loadSeq) itemsLoading.value = false
  }
}

async function loadReviews() {
  const targetId = route.params.id
  if (!targetId) return
  const seq = loadSeq
  try {
    const v = await request.get('/reviews/user/' + targetId, { params: { page: page.value, size: 10 } })
    if (seq !== loadSeq) return
    rows.value = v?.list || []
    total.value = v?.total || 0
  } catch {}
}

// 信用分明细只对本人可见
async function loadLogs() {
  if (!isSelf.value) {
    logs.value = []
    logTotal.value = 0
    return
  }
  try {
    const v = await request.get('/credit/me/logs', { params: { page: logPage.value, size: 10 } })
    logs.value = v.list || []
    logTotal.value = v.total || 0
  } catch {
    logs.value = []
  }
}

watch(
  () => route.params.id,
  () => {
    credit.value = {}
    items.value = []
    itemsPage.value = 1
    itemsTotal.value = 0
    page.value = 1
    logPage.value = 1
    load()
    loadLogs()
  },
  { immediate: true }
)
</script>

<template>
  <div class="page-wrap credit-page">
    <el-alert v-if="loadError" :title="loadError" type="error" :closable="false" style="margin-bottom: 16px">
      <template #default>
        <el-button link type="primary" size="small" @click="load">重试</el-button>
      </template>
    </el-alert>

    <header v-loading="loading" class="page-head credit-head">
      <div class="credit-head-left">
        <el-avatar :size="62" :src="avatarUrl(credit.avatar)" class="credit-avatar" />
        <div class="credit-head-copy">
          <div class="credit-title-row">
            <h1>{{ pageTitle }}</h1>
            <span v-if="isFollowed" class="followed-badge">已关注</span>
          </div>
          <p class="page-sub">查看信用表现、正在出租的闲置物品与历史评价（信用分 0–100，初始 80）。</p>
        </div>
      </div>

      <div v-if="userStore.isLogin && !isSelf" class="credit-head-actions">
        <el-button round :loading="contactBusy" @click="contactUser">发消息</el-button>
        <el-button
          class="credit-follow-btn"
          :type="isFollowed ? 'default' : 'primary'"
          :plain="isFollowed"
          round
          :loading="followPending"
          @click="toggleFollow"
        >{{ isFollowed ? '取消关注' : '+ 关注' }}</el-button>
      </div>

      <div v-else-if="isSelf" class="credit-head-actions">
        <el-button round @click="router.push('/items/mine')">管理我的发布</el-button>
        <el-button type="primary" plain round @click="router.push('/profile')">编辑个人资料</el-button>
      </div>
    </header>

    <div v-loading="loading" class="stats-grid credit-stats">
      <el-card class="credit-kpi">
        <p class="credit-kpi-label">信用分</p>
        <div class="credit-score-row">
          <h2 class="tabular-nums">{{ credit.creditScore ?? '—' }}</h2>
          <el-tag v-if="level" :type="level.type" size="small" round>{{ level.label }}</el-tag>
        </div>
      </el-card>
      <el-card class="credit-kpi">
        <p class="credit-kpi-label">正在出租</p>
        <h2 class="tabular-nums">{{ itemsTotal }} <small>件</small></h2>
      </el-card>
      <el-card class="credit-kpi">
        <p class="credit-kpi-label">完成订单</p>
        <h2 class="tabular-nums">{{ credit.completedOrders ?? '—' }}</h2>
      </el-card>
      <el-card class="credit-kpi">
        <p class="credit-kpi-label">平均评分</p>
        <h2 class="tabular-nums">{{ credit.averageScore != null ? Number(credit.averageScore).toFixed(1) : '—' }} <small>/ 5</small></h2>
      </el-card>
    </div>

    <!-- 正在出租的物品 -->
    <el-card v-loading="itemsLoading" class="section-gap">
      <div class="section-head-row">
        <div class="section-head-title">
          <h2 class="card-section-title">{{ isSelf ? '我正在出租的物品' : 'TA 正在出租的物品' }}</h2>
          <span class="section-count-pill tabular-nums">{{ itemsTotal }} 件在租</span>
        </div>
        <el-button v-if="isSelf" link type="primary" @click="router.push('/publish')">发布新闲置</el-button>
      </div>

      <el-empty
        v-if="!itemsLoading && !items.length"
        :description="isSelf ? '暂时没有正在出租的物品，快去发布闲置吧' : 'TA 暂时没有正在出租的物品'"
      >
        <el-button v-if="isSelf" type="primary" @click="router.push('/publish')">我要出租</el-button>
      </el-empty>

      <template v-else>
        <div class="user-items-grid">
          <ItemCard v-for="item in items" :key="item.id" :item="item" />
        </div>
        <el-pagination
          v-if="itemsTotal > 8"
          v-model:current-page="itemsPage"
          :page-size="8"
          :total="itemsTotal"
          layout="prev,pager,next"
          style="margin-top: 18px"
          @current-change="loadItems"
        />
      </template>
    </el-card>

    <el-card v-if="isSelf" class="section-gap">
      <h2 class="card-section-title">信用分明细</h2>
      <el-empty v-if="!logs.length" description="暂无扣分记录，保持下去" />
      <template v-else>
        <el-table :data="logs" size="small">
          <el-table-column prop="createdAt" label="时间" width="170" />
          <el-table-column prop="reason" label="原因" min-width="220" />
          <el-table-column label="变化" width="90">
            <template #default="{ row }">
              <span :class="row.delta > 0 ? 'up' : 'down'">{{ row.delta > 0 ? '+' : '' }}{{ row.delta }}</span>
            </template>
          </el-table-column>
          <el-table-column label="分值" width="120">
            <template #default="{ row }">{{ row.beforeScore }} → {{ row.afterScore }}</template>
          </el-table-column>
        </el-table>
        <el-pagination
          v-if="logTotal > 10"
          v-model:current-page="logPage"
          :page-size="10"
          :total="logTotal"
          layout="prev,pager,next"
          @current-change="loadLogs"
        />
      </template>
    </el-card>

    <el-card class="section-gap">
      <h2 class="card-section-title">收到的评价</h2>
      <el-empty v-if="!rows.length" description="暂无评价" />
      <div v-else class="credit-review-list">
        <div v-for="r in rows" :key="r.id" class="credit-review-item">
          <div class="credit-review-head">
            <strong>{{ r.reviewerNickname }}</strong>
            <el-tag size="small" effect="light" type="primary">{{ r.score }} 分</el-tag>
            <span class="credit-review-time tabular-nums">{{ String(r.createdAt || '').replace('T', ' ').slice(0, 16) }}</span>
          </div>
          <p class="credit-review-body">{{ r.content || '默认好评' }}</p>
        </div>
      </div>
      <el-pagination v-if="total > 10" v-model:current-page="page" :total="total" :page-size="10" layout="prev,pager,next" @current-change="loadReviews" />
    </el-card>
  </div>
</template>

<style scoped>
.credit-head {
  align-items: center;
}

.credit-head-left {
  display: flex;
  align-items: center;
  gap: 16px;
  min-width: 0;
  flex: 1;
}

.credit-avatar {
  flex: none;
  border: 1.5px solid var(--line, #f1f1f1);
}

.credit-head-copy {
  flex: 1;
  min-width: 0;
}

.credit-title-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.followed-badge {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
  font-size: 12px;
  font-weight: 600;
  line-height: 1.4;
}

.credit-head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: none;
}

.credit-follow-btn {
  flex: none;
}

.credit-stats {
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.credit-kpi-label {
  margin: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--muted, #595959);
}

.credit-score-row {
  display: flex;
  align-items: baseline;
  gap: 10px;
}

.credit-kpi h2 {
  margin: 10px 0 0;
  font-family: var(--font-display);
  font-size: 30px;
  font-weight: 800;
  letter-spacing: -0.025em;
  color: var(--ink-strong, #1d1d1d);
}

.credit-kpi h2 small {
  font-size: 15px;
  font-weight: 600;
  color: var(--subtle, #6f6f6f);
}

.section-head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.section-head-row .card-section-title {
  margin-bottom: 0;
}

.section-head-title {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}

.section-count-pill {
  display: inline-flex;
  align-items: center;
  padding: 2px 10px;
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
  font-size: 12px;
  font-weight: 700;
}

.user-items-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 18px;
}

.credit-review-list {
  display: flex;
  flex-direction: column;
}

.credit-review-item {
  padding: 14px 4px;
  border-bottom: 1px solid var(--line, #f1f1f1);
}

.credit-review-item:last-child {
  border-bottom: 0;
}

.credit-review-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.credit-review-head strong {
  font-size: 14px;
  color: var(--ink-strong, #1d1d1d);
}

.credit-review-time {
  margin-left: auto;
  font-size: 12px;
  color: var(--subtle, #6f6f6f);
}

.credit-review-body {
  margin: 8px 0 0;
  font-size: 13.5px;
  line-height: 1.65;
  color: var(--muted, #595959);
}

.up {
  color: #1f8b4c;
  font-weight: 600;
}

.down {
  color: var(--brand, #fe1251);
  font-weight: 600;
}

@media (max-width: 1024px) {
  .user-items-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .credit-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .user-items-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 12px;
  }
}
</style>
