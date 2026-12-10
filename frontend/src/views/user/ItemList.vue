<script setup>
import { ref, reactive, computed, watch, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import request from '@/api/request'
import { listCategories } from '@/api/category'
import { toggleShelf, updateRentalMode, resubmitItem } from '@/api/item'
import { ElMessageBox, ElMessage } from 'element-plus'
import { ITEM_STATUS_META, RENTAL_MODE, RENTAL_MODE_META, avatarUrl, creditLevel } from '@/utils/constants'
import { catalogQuery } from '@/utils/catalog'
import ItemCard from '@/components/ItemCard.vue'
import ItemSkeleton from '@/components/ItemSkeleton.vue'
import SearchHistory from '@/components/SearchHistory.vue'
import SmartSearch from '@/components/SmartSearch.vue'
import { useSearchHistory } from '@/composables/useSearchHistory'
import { useUserStore } from '@/stores/user'

const { history, remember, clear } = useSearchHistory()
const user = useUserStore()
const route = useRoute()
const router = useRouter()

const rows = ref([])
const latest = ref([])
const matchedUsers = ref([])
const categories = ref([])
const total = ref(0)
const currentCity = ref('')
const busy = ref(false)
const error = ref('')
const query = reactive(catalogQuery(route.query))

const mode = computed(() => (route.path === '/items/mine' ? 'mine' : route.path === '/favorites' ? 'favorites' : 'all'))
const applied = computed(() => catalogQuery(route.query))
const appliedCategory = computed(() => Number(applied.value.categoryId) || 0)
const appliedOwnerId = computed(() => {
  const n = Number(route.query.ownerId)
  return Number.isSafeInteger(n) && n > 0 ? n : ''
})
const appliedOwnerName = computed(() => {
  const raw = typeof route.query.ownerName === 'string' ? route.query.ownerName.trim() : ''
  return raw || rows.value[0]?.ownerNickname || ''
})

/**
 * /items 视图划分：
 *   latest   —— 最新上架（scope=latest，按最新发布排序的完整分页列表）
 *   category —— 分类页（categoryId 有值）
 *   list     —— 全部物品 / 搜索结果（/items 默认直接展示全部物品完整分页列表，不再误落到仅 8 件的最新上架预览）
 * 个人页（mine / favorites）保持原样，不受这里影响。
 */
const isLatestView = computed(() =>
  mode.value === 'all' &&
  applied.value.scope === 'latest' &&
  !applied.value.categoryId &&
  !applied.value.keyword &&
  !appliedOwnerId.value
)
const view = computed(() => {
  if (mode.value !== 'all') return mode.value
  if (applied.value.categoryId) return 'category'
  return isLatestView.value ? 'latest' : 'list'
})

const title = computed(() => ({ mine: '我发布的闲置', favorites: '我的收藏', all: '全部物品' })[mode.value])
const heading = computed(() => {
  if (view.value === 'category') return categoryName(appliedCategory.value)
  if (view.value === 'latest') return '最新上架'
  if (appliedOwnerId.value) return appliedOwnerName.value ? `${appliedOwnerName.value} 的在租物品` : '出租人的物品'
  if (applied.value.keyword) return '搜索结果'
  return title.value
})

const catOpen = ref(false)
const catPickerEl = ref(null)

const sortLabels = { latest: '最新发布', hot: '热度优先', priceAsc: '价格从低到高', priceDesc: '价格从高到低', recommend: '推荐优先' }
const gridItems = computed(() => rows.value)
const categoryName = (id) => categories.value.find((c) => c.id === Number(id))?.name || '全部分类'

let requestId = 0

const MINE_STATUS_OPTIONS = [
  { value: '', label: '全部状态' },
  { value: 'PENDING_REVIEW', label: '待审核' },
  { value: 'ON_SHELF', label: '已上架' },
  { value: 'REJECTED_APPROVAL', label: '审核驳回' },
  { value: 'OFF_SHELF', label: '已下架' },
  { value: 'DELISTED', label: '违规下架' }
]
const mineStatus = ref(typeof route.query.status === 'string' ? route.query.status : '')

function mineStatusHint(item) {
  if (item.status === 'PENDING_REVIEW') return '平台审核中，通过后自动上架'
  if (item.status === 'ON_SHELF') return '审核已通过，正在全部物品页展示'
  if (item.status === 'REJECTED_APPROVAL') return item.auditReason ? `驳回原因：${item.auditReason}` : '审核未通过，请修改后重新提交'
  if (item.status === 'OFF_SHELF') return '已下架，可随时重新上架'
  if (item.status === 'DELISTED') return '已被管理员违规下架，整改后可重新发起审核'
  return ''
}

function selectMineStatus(val) {
  mineStatus.value = val
  search(true)
}

function endpoint() {
  if (mode.value === 'mine') return '/items/mine'
  if (mode.value === 'favorites') return '/favorites'
  return '/items'
}

async function load() {
  const id = ++requestId
  busy.value = true
  error.value = ''
  const kw = mode.value === 'all' ? String(query.keyword || '').trim() : ''
  try {
    const params = { ...query }
    if (view.value === 'latest') params.sort = 'latest'
    if (mode.value === 'mine' && mineStatus.value) params.status = mineStatus.value
    if (appliedOwnerId.value) params.ownerId = appliedOwnerId.value
    const [data, usersRes] = await Promise.all([
      request.get(endpoint(), { params }),
      kw
        ? request.get('/users/search', { params: { keyword: kw, limit: 8 }, silent: true }).catch(() => [])
        : Promise.resolve([])
    ])
    if (id !== requestId) return
    rows.value = data.list || []
    latest.value = view.value === 'latest' ? rows.value : []
    matchedUsers.value = Array.isArray(usersRes) ? usersRes : []
    total.value = data.total || 0
    currentCity.value = data.city || ''
  } catch (e) {
    if (id === requestId) {
      error.value = e.message
      rows.value = []
      latest.value = []
      matchedUsers.value = []
    }
  } finally {
    if (id === requestId) busy.value = false
  }
}

function search(reset = true, keepOwner = true) {
  remember(query.keyword)
  if (reset) query.page = 1
  const next = Object.fromEntries(
    Object.entries({ ...query }).filter(([key, value]) => key !== 'size' && value !== '' && value !== null)
  )
  if (mode.value === 'mine' && mineStatus.value) {
    next.status = mineStatus.value
  }
  if (keepOwner && appliedOwnerId.value) {
    next.ownerId = String(appliedOwnerId.value)
    if (appliedOwnerName.value) next.ownerName = appliedOwnerName.value
  }
  const sameCatalog = JSON.stringify(catalogQuery(route.query)) === JSON.stringify(catalogQuery(next))
  const sameOwner = String(route.query.ownerId || '') === String(next.ownerId || '')
  const sameStatus = String(route.query.status || '') === String(next.status || '')
  router.push({ path: route.path, query: next })
  if (sameCatalog && sameOwner && sameStatus) load()
}

function removeOwnerFilter() {
  Object.assign(query, applied.value)
  search(true, false)
}

function pickCategory(id) {
  query.keyword = ''
  query.scope = ''
  query.categoryId = id ? Number(id) : ''
  query.page = 1
  catOpen.value = false
  search()
}

function viewAll() {
  router.push({ path: '/items' })
}

function selectCategory(categoryId) {
  query.keyword = ''
  query.categoryId = Number(categoryId)
  search()
}

function removeFilter(key) {
  Object.assign(query, applied.value)
  query[key] = catalogQuery()[key]
  search()
}

function reset() {
  Object.assign(query, catalogQuery())
  mineStatus.value = ''
  search(true, false)
}

function onDocClick(e) {
  if (catOpen.value && catPickerEl.value && !catPickerEl.value.contains(e.target)) catOpen.value = false
}
function onEsc(e) {
  if (e.key === 'Escape') catOpen.value = false
}

function refreshOnFocus() {
  if (mode.value === 'favorites' || mode.value === 'mine') load()
}

function refreshOnAuditEvent(event) {
  const detail = event?.detail
  if (mode.value === 'mine') {
    if (detail?.itemId) {
      const target = rows.value.find((r) => Number(r.id) === Number(detail.itemId))
      if (target && detail.status) {
        target.status = detail.status
        target.auditReason = detail.auditReason ?? null
      }
    }
    load()
  } else if (mode.value === 'all' && detail?.status === 'ON_SHELF') {
    load()
  }
}

const modeBusyId = ref(null)

async function toggleRentalMode(item) {
  if (modeBusyId.value === item.id) return
  const nextMode = item.rentalMode === RENTAL_MODE.ONE_TIME ? RENTAL_MODE.LONG_TERM : RENTAL_MODE.ONE_TIME
  modeBusyId.value = item.id
  try {
    await updateRentalMode(item.id, nextMode)
    item.rentalMode = nextMode
    ElMessage.success(
      nextMode === RENTAL_MODE.ONE_TIME
        ? '已切换为一次租赁（租用归还后将自动下架）'
        : '已切换为长期租赁（租用归还后将恢复待出租）'
    )
  } catch {} finally {
    modeBusyId.value = null
  }
}

async function change(item) {
  try {
    await ElMessageBox.confirm('确认修改物品上架状态？', '物品管理')
    await toggleShelf(item.id, item.status !== 'ON_SHELF')
    ElMessage.success('操作成功')
    await load()
  } catch {}
}

async function resubmit(item) {
  try {
    await ElMessageBox.confirm(`确认将「${item.title}」重新发起上架审核？提交后管理员将重新核验上架。`, '重新发起审核', {
      type: 'warning',
      confirmButtonText: '确认提交审核',
      cancelButtonText: '取消'
    })
    await resubmitItem(item.id)
    ElMessage.success('已重新发起审核，管理员审核通过后将自动上架')
    window.dispatchEvent(new CustomEvent('zuzuxia:notifications-updated'))
    await load()
  } catch {}
}

function refreshOnAddressChange() {
  if (mode.value === 'all') load()
}

onMounted(() => {
  document.addEventListener('click', onDocClick)
  document.addEventListener('keydown', onEsc)
  window.addEventListener('focus', refreshOnFocus)
  window.addEventListener('zuzuxia:address-updated', refreshOnAddressChange)
  window.addEventListener('zuzuxia:item-audit-updated', refreshOnAuditEvent)
})
onUnmounted(() => {
  requestId++
  document.removeEventListener('click', onDocClick)
  document.removeEventListener('keydown', onEsc)
  window.removeEventListener('focus', refreshOnFocus)
  window.removeEventListener('zuzuxia:address-updated', refreshOnAddressChange)
  window.removeEventListener('zuzuxia:item-audit-updated', refreshOnAuditEvent)
})

watch(() => user.token, () => {
  if (mode.value === 'all' || mode.value === 'mine') load()
})

watch(
  () => route.fullPath,
  () => {
    Object.assign(query, catalogQuery(route.query))
    mineStatus.value = mode.value === 'mine' && typeof route.query.status === 'string' ? route.query.status : ''
    load()
  },
  { immediate: true }
)
listCategories().then((v) => (categories.value = v)).catch(() => {})
</script>

<template>
  <!-- Page heading -->
  <section class="catalog-heading">
    <div>
      <h1>{{ heading }}</h1>

      <!-- 分类页：仅展示在租件数（不展示起租金额） -->
      <p v-if="view === 'category' && total" class="cat-meta">
        <strong>{{ total }}</strong> 件在租
      </p>
      <p v-else-if="view === 'category' && !busy" class="muted">这个分类还没有在租的物品，先去看看别的分类。</p>
    </div>
    <div class="catalog-actions">
      <el-button @click="router.push('/items/mine')">我的发布</el-button>
      <el-button type="primary" @click="router.push('/publish')">发布闲置</el-button>
    </div>
  </section>

  <!-- 目录与全部物品：搜索 + 按分类浏览 -->
  <section v-if="mode === 'all'" class="catalog-filters" aria-label="搜索与分类">
    <div class="catalog-toolbar">
      <SmartSearch
        class="catalog-search"
        v-model="query.keyword"
        :categories="categories"
        placeholder="输入物品名称、关键词或用户昵称"
        button-label="搜索"
        aria-label="搜索物品或用户"
        @search="word=>{query.keyword=word;query.scope='';search()}"
        @category="selectCategory"
      />

      <div ref="catPickerEl" class="cat-picker">
        <button
          type="button"
          class="cat-trigger"
          :class="{ 'is-active': catOpen }"
          :aria-expanded="catOpen"
          aria-haspopup="dialog"
          @click="catOpen = !catOpen"
        >
          <span>全部分类</span>
          <el-icon :size="14" class="cat-caret"><ArrowDown /></el-icon>
        </button>

        <transition name="cat-drop">
          <div v-if="catOpen" class="cat-pop" role="dialog" aria-label="按分类浏览">
            <div class="cat-pop-grid">
              <button type="button" class="cat-chip" @click="pickCategory('')">
                <span>00</span><strong>全部物品</strong>
              </button>
              <button
                v-for="(c,i) in categories"
                :key="c.id"
                type="button"
                class="cat-chip"
                @click="pickCategory(c.id)"
              >
                <span>{{ String(i+1).padStart(2,'0') }}</span><strong>{{ c.name }}</strong>
              </button>
            </div>
          </div>
        </transition>
      </div>
    </div>

    <SearchHistory
      v-if="history.length"
      :items="history"
      @clear="clear"
      @select="word=>{query.keyword=word;search()}"
    />
  </section>

  <!-- 个人页：本页搜索 + 分类标签 -->
  <section v-if="mode!=='all'" class="catalog-filters" aria-label="物品筛选">
    <form class="catalog-search personal-search" @submit.prevent="search()">
      <el-input v-model="query.keyword" aria-label="搜索当前列表" placeholder="搜索当前列表" clearable/>
      <el-button type="primary" native-type="submit">搜索</el-button>
    </form>
    <div class="category-options">
      <span class="filter-label">分类</span>
      <button type="button" :class="{selected:!query.categoryId}" :aria-pressed="!query.categoryId" @click="query.categoryId='';search()">全部</button>
      <button v-for="c in categories" :key="c.id" type="button" :class="{selected:query.categoryId===c.id}" :aria-pressed="query.categoryId===c.id" @click="query.categoryId=c.id;search()">{{ c.name }}</button>
    </div>
    <div v-if="mode==='mine'" class="category-options status-options">
      <span class="filter-label">审核状态</span>
      <button
        v-for="opt in MINE_STATUS_OPTIONS"
        :key="opt.value || 'all'"
        type="button"
        :class="{ selected: mineStatus === opt.value }"
        :aria-pressed="mineStatus === opt.value"
        @click="selectMineStatus(opt.value)"
      >{{ opt.label }}</button>
    </div>
  </section>

  <!-- 已选条件（分类页不再重复显示分类本身，H1 就是分类名） -->
  <div v-if="applied.keyword || (applied.categoryId && view!=='category') || appliedOwnerId || (applied.sort!=='latest' && view!=='latest') || view==='latest'" class="active-filters">
    <span>已选条件</span>
    <el-tag v-if="view==='latest'" closable @close="viewAll">视图：最新上架</el-tag>
    <el-tag v-if="appliedOwnerId" closable @close="removeOwnerFilter">出租人：{{ appliedOwnerName || ('#' + appliedOwnerId) }}</el-tag>
    <el-tag v-if="applied.keyword" closable @close="removeFilter('keyword')">关键词：{{ applied.keyword }}</el-tag>
    <el-tag v-if="applied.categoryId && view!=='category'" closable @close="removeFilter('categoryId')">{{ categoryName(applied.categoryId) }}</el-tag>
    <el-tag v-if="applied.sort!=='latest'" closable @close="removeFilter('sort')">{{ sortLabels[applied.sort] }}</el-tag>
  </div>

  <!-- 搜索匹配到的用户（搜物品同时也支持检索用户） -->
  <section v-if="mode === 'all' && applied.keyword && matchedUsers.length" class="matched-users" aria-label="匹配的用户">
    <div class="matched-users-head">
      <h2>相关用户</h2>
      <span>找到 {{ matchedUsers.length }} 位用户</span>
    </div>
    <div class="matched-users-grid">
      <router-link
        v-for="u in matchedUsers"
        :key="u.id"
        :to="'/credit/' + u.id"
        class="matched-user-card"
      >
        <el-avatar :size="44" :src="avatarUrl(u.avatar)" class="matched-user-avatar" />
        <div class="matched-user-copy">
          <div class="matched-user-name-row">
            <strong>{{ u.nickname || u.username }}</strong>
            <el-tag v-if="u.realnameStatus === 'APPROVED'" size="small" type="success" effect="plain" round>已实名</el-tag>
          </div>
          <span class="matched-user-meta">
            信用分 {{ u.creditScore ?? 80 }}（{{ creditLevel(u.creditScore ?? 80).label }}） · {{ u.itemCount || 0 }} 件在租
          </span>
        </div>
        <span class="matched-user-cta">TA 的主页</span>
      </router-link>
    </div>
  </section>

  <!-- 结果条 -->
  <div class="catalog-bar">
    <p aria-live="polite">
      {{ busy ? '正在查找物品…' : error ? '加载失败' : (view === 'latest' ? '最新上架共 ' + total + ' 件物品' : '共 ' + total + ' 件物品') }}
    </p>
    <div v-if="view !== 'latest'" class="catalog-sort">
      <span>排序</span>
      <el-select popper-class="rental-popover" v-model="query.sort" aria-label="物品排序" @change="search()">
        <el-option label="最新发布" value="latest"/>
        <el-option label="价格从低到高" value="priceAsc"/>
        <el-option label="价格从高到低" value="priceDesc"/>
        <el-option label="热度优先" value="hot"/>
        <el-option label="推荐优先" value="recommend"/>
      </el-select>
    </div>
    <button v-else type="button" class="latest-more" @click="viewAll">查看全部物品 →</button>
  </div>

  <!-- Error state -->
  <el-alert v-if="error" :title="error" type="error" show-icon :closable="false"/>
  <el-button v-if="error" @click="load" style="margin-top:8px">重新加载</el-button>

  <!-- 列表 / 分类 / 最新上架：商品网格 -->
  <template v-if="true">
    <ItemSkeleton v-if="busy" :count="12"/>
    <div v-else class="item-grid catalog-grid" :aria-busy="busy">
      <ItemCard
        v-for="item in gridItems"
        :key="item.id"
        :item="item"
        :show-rental-status="mode === 'mine'"
        @favorite-change="refreshOnFocus"
      >
        <template v-if="mode==='mine'" #default>
          <div class="mine-audit-box" :class="'is-' + String(item.status || '').toLowerCase()">
            <div class="mine-audit-head">
              <el-tag size="small" effect="light" :type="ITEM_STATUS_META[item.status]?.type || 'info'">
                {{ ITEM_STATUS_META[item.status]?.label || item.status }}
              </el-tag>
              <span v-if="item.status !== 'REJECTED_APPROVAL' && item.status !== 'DELISTED'" class="mine-audit-hint">{{ mineStatusHint(item) }}</span>
            </div>
            <p v-if="item.status === 'REJECTED_APPROVAL' || item.status === 'DELISTED'" class="mine-audit-reason">
              {{ mineStatusHint(item) }}
            </p>
            <div class="mine-audit-actions">
              <el-button
                v-if="item.status === 'REJECTED_APPROVAL' || item.status === 'DELISTED'"
                link
                type="primary"
                @click.stop="router.push('/publish?id=' + item.id)"
              >修改重提</el-button>
              <el-button
                v-if="item.status === 'DELISTED'"
                link
                type="danger"
                @click.stop="resubmit(item)"
              >重新发起审核</el-button>
              <el-button
                v-else-if="item.status !== 'REJECTED_APPROVAL'"
                link
                type="primary"
                @click.stop="router.push('/publish?id=' + item.id)"
              >编辑</el-button>
              <el-button
                v-if="item.status !== 'DELISTED'"
                link
                :loading="modeBusyId === item.id"
                :title="item.rentalMode === RENTAL_MODE.ONE_TIME ? '当前为一次租赁，点击切换为长期租赁' : '当前为长期租赁，点击切换为一次租赁'"
                @click.stop="toggleRentalMode(item)"
              >{{ RENTAL_MODE_META[item.rentalMode === RENTAL_MODE.ONE_TIME ? RENTAL_MODE.ONE_TIME : RENTAL_MODE.LONG_TERM].shortLabel }}</el-button>
              <el-button
                v-if="item.status === 'ON_SHELF' || item.status === 'OFF_SHELF'"
                link
                @click.stop="change(item)"
              >{{ item.status === 'ON_SHELF' ? '下架' : '上架' }}</el-button>
            </div>
          </div>
        </template>
      </ItemCard>
    </div>

    <el-empty
      v-if="!busy&&!error&&!gridItems.length"
      :description="view==='category'
        ? (currentCity ? `${currentCity}该分类下暂无在租物品` : '这个分类还没有在租的物品')
        : (applied.keyword && matchedUsers.length ? '没有找到匹配的物品，上方已列出匹配的用户' : (currentCity && !applied.keyword && !applied.categoryId ? `当前城市（${currentCity}）暂无在租物品` : '没有找到匹配物品，试试其他分类或关键词'))"
    >
      <el-button v-if="view==='category'" @click="router.push('/items')">回全部物品</el-button>
      <el-button v-else @click="reset">清除筛选</el-button>
    </el-empty>

    <el-pagination
      v-if="!error&&total>0"
      v-model:current-page="query.page"
      :page-size="query.size"
      :total="total"
      layout="prev,pager,next"
      @current-change="search(false)"
    />
  </template>
</template>

<style scoped>
/* ── Heading ── */
.catalog-heading{display:flex;justify-content:space-between;align-items:flex-start;gap:18px;padding:8px 0 28px}
.catalog-breadcrumb{color:var(--grover-subtle,#8a8a8a);font-size:12px;margin:0 0 16px}
.catalog-breadcrumb a{color:var(--grover-pink,#fe1251)}
.catalog-heading h1{font-family:var(--font-display);font-size:30px;margin:0 0 8px;color:var(--ink-strong,#1d1d1d);font-weight:800;letter-spacing:-0.025em}
.catalog-actions{display:flex;gap:10px;flex-shrink:0;padding-top:20px}
.cat-meta{margin:0;font-size:13px;color:var(--muted,#6b6b6b)}
.cat-meta strong{font-family:var(--font-display);font-size:20px;font-weight:800;color:var(--brand,#fe1251);letter-spacing:-0.01em}

/* ── Filter panel（仅目录页）── */
.catalog-filters{border:1.5px solid var(--line,#f1f1f1);border-radius:18px;background:#fff;padding:24px 28px}
.catalog-toolbar{display:flex;align-items:center;gap:12px;flex-wrap:wrap}
.catalog-toolbar .catalog-search{flex:1;min-width:260px;max-width:680px}
.catalog-search{display:flex;gap:12px;max-width:680px}
.personal-search .el-input{flex:1}
.cat-picker{position:relative;flex:none}
.cat-trigger{display:inline-flex;align-items:center;gap:8px;height:52px;padding:0 20px;border:1px solid var(--grover-border,#e7e7e7);border-radius:999px;background:#fff;font:inherit;font-size:14px;font-weight:600;color:var(--grover-ink,#282828);cursor:pointer;transition:border-color .15s,color .15s,background .15s}
.cat-trigger:hover{border-color:var(--grover-pink,#fe1251)}
.cat-trigger.is-active{border-color:var(--grover-pink,#fe1251);color:var(--grover-pink,#fe1251)}
.cat-caret{transition:transform .18s ease}
.cat-trigger[aria-expanded="true"] .cat-caret{transform:rotate(180deg)}
.cat-pop{position:absolute;top:calc(100% + 10px);right:0;z-index:30;width:min(560px,calc(100vw - 32px));padding:14px;border:1px solid var(--grover-border-light,#efefef);border-radius:16px;background:#fff;box-shadow:0 12px 32px rgba(0,0,0,.12)}
.cat-pop-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px}
.cat-chip{display:flex;align-items:center;gap:10px;min-height:44px;padding:10px 14px;border:1px solid var(--grover-border,#e7e7e7);border-radius:12px;background:#fff;color:var(--grover-ink,#282828);font:inherit;text-align:left;cursor:pointer;transition:border-color .15s,background .15s}
.cat-chip:hover,.cat-chip:focus-visible{border-color:var(--grover-pink,#fe1251);background:var(--grover-pink-soft,#fff0f4)}
.cat-chip span{font-size:10px;color:var(--grover-subtle,#8a8a8a);font-variant-numeric:tabular-nums}
.cat-chip strong{min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:13px}
.cat-drop-enter-active,.cat-drop-leave-active{transition:opacity .16s ease,transform .16s ease}
.cat-drop-enter-from,.cat-drop-leave-to{opacity:0;transform:translateY(-6px)}

/* ── 个人页分类标签 ── */
.category-options{display:flex;flex-wrap:wrap;gap:8px;align-items:center;border-top:1px solid var(--grover-border-light,#efefef);padding-top:20px;margin-top:22px}
.filter-label{font-size:12px;color:var(--grover-subtle,#8a8a8a);margin-right:14px;font-weight:600;letter-spacing:.06em}
.category-options button{background:transparent;border:0;border-radius:999px;padding:8px 16px;color:var(--grover-muted,#545454);cursor:pointer;font:inherit;font-size:13px;transition:background .15s,color .15s}
.category-options button:hover{background:var(--grover-surface,#f5f5f5)}
.category-options button.selected{background:var(--grover-pink-soft,#fff0f4);color:var(--grover-pink,#fe1251);font-weight:600}

/* ── 搜索结果：匹配用户区 ── */
.matched-users{margin-top:24px;padding:18px 20px;border:1.5px solid var(--line,#f1f1f1);border-radius:16px;background:#fff}
.matched-users-head{display:flex;align-items:baseline;justify-content:space-between;gap:12px;margin-bottom:14px}
.matched-users-head h2{margin:0;font-family:var(--font-display);font-size:17px;font-weight:800;color:var(--ink-strong,#1d1d1d)}
.matched-users-head span{font-size:12px;color:var(--grover-subtle,#8a8a8a)}
.matched-users-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:12px}
.matched-user-card{display:flex;align-items:center;gap:12px;padding:12px 14px;border:1px solid var(--grover-border-light,#efefef);border-radius:12px;background:var(--grover-surface,#fafafa);color:inherit;text-decoration:none;transition:border-color .15s,background-color .15s,transform .15s}
.matched-user-card:hover{border-color:var(--brand-line,#ffd3de);background:#fff;transform:translateY(-1px)}
.matched-user-avatar{flex:none;border:1px solid var(--line,#ececec)}
.matched-user-copy{min-width:0;flex:1;display:flex;flex-direction:column;gap:4px}
.matched-user-name-row{display:flex;align-items:center;gap:6px;flex-wrap:wrap}
.matched-user-name-row strong{font-size:14px;color:var(--ink-strong,#1d1d1d);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.matched-user-meta{font-size:12px;color:var(--grover-muted,#545454);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.matched-user-cta{flex:none;padding:4px 10px;border-radius:999px;background:var(--brand-soft,#fff0f4);color:var(--brand,#fe1251);font-size:11.5px;font-weight:700}

/* ── 结果条 ── */
.catalog-bar{display:flex;align-items:center;justify-content:space-between;gap:16px;margin:24px 0 0;color:var(--grover-muted,#545454);font-size:13px}
.catalog-bar p{margin:0}
.catalog-sort{display:flex;align-items:center;gap:12px}
.catalog-sort span{font-size:12px;font-weight:600;color:var(--grover-subtle,#8a8a8a)}
.catalog-sort .el-select{width:160px}
.catalog-grid{margin-top:16px;min-height:100px}

/* ── 我的发布：审核状态与操作栏 ── */
.status-options{padding-top:14px;margin-top:14px}
.mine-audit-box{display:flex;flex-direction:column;gap:8px;padding-top:10px;border-top:1px dashed var(--grover-border-light,#efefef)}
.mine-audit-head{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.mine-audit-hint{font-size:11.5px;color:var(--grover-subtle,#8a8a8a);line-height:1.4}
.mine-audit-reason{margin:0;padding:7px 10px;border-radius:8px;background:#fff2f0;border:1px solid #ffccc7;color:#cf1322;font-size:12px;line-height:1.5;word-break:break-word}
.mine-audit-actions{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.mine-audit-actions :deep(.el-button + .el-button){margin-left:0}

/* ── 目录页：最新上架 ── */
.latest-block{margin-top:34px}
.latest-head{display:flex;align-items:center;justify-content:space-between;gap:16px;margin-bottom:18px}
.latest-head h2{margin:0;font-family:var(--font-display);font-size:22px;font-weight:800;letter-spacing:-0.02em;color:var(--ink,#333)}
.latest-more{border:0;background:none;padding:0;font:inherit;font-size:13px;font-weight:700;color:var(--brand,#fe1251);cursor:pointer}
.latest-more:hover{text-decoration:underline}

/* ── Responsive ── */
@media(max-width:900px){
  .cat-pop{width:min(560px,calc(100vw - 48px))}
  .cat-pop-grid{grid-template-columns:repeat(2,minmax(0,1fr))}
}
@media(max-width:520px){
  .catalog-heading{align-items:start;flex-direction:column}
  .catalog-heading h1{font-size:26px}
  .catalog-actions{padding-top:0}
  .catalog-filters{padding:16px}
  .catalog-toolbar{gap:8px}
  .catalog-toolbar .catalog-search{flex:1 1 100%;max-width:none}
  .cat-trigger{height:44px;padding:0 16px}
  .category-options{gap:2px}
  .filter-label{width:100%;margin-bottom:6px}
  .catalog-sort{justify-content:space-between}
  .latest-head h2{font-size:19px}
}
@media(prefers-reduced-motion:reduce){.cat-chip:hover,.cat-chip:focus-visible{transform:none}}
</style>
