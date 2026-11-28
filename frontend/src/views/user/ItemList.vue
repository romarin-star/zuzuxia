<script setup>
import { ref, reactive, computed, watch, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import request from '@/api/request'
import { listCategories } from '@/api/category'
import { toggleShelf, deleteItem } from '@/api/item'
import { ElMessageBox, ElMessage } from 'element-plus'
import { ITEM_STATUS_META } from '@/utils/constants'
import { catalogQuery } from '@/utils/catalog'
import ItemCard from '@/components/ItemCard.vue'
import ItemSkeleton from '@/components/ItemSkeleton.vue'
import SearchHistory from '@/components/SearchHistory.vue'
import SmartSearch from '@/components/SmartSearch.vue'
import { useSearchHistory } from '@/composables/useSearchHistory'

const { history, remember, clear } = useSearchHistory()
const route = useRoute()
const router = useRouter()

const rows = ref([])
const latest = ref([])
const categories = ref([])
const total = ref(0)
const catMeta = ref({ total: 0, min: null })
const busy = ref(false)
const error = ref('')
const query = reactive(catalogQuery(route.query))

const mode = computed(() => (route.path === '/items/mine' ? 'mine' : route.path === '/favorites' ? 'favorites' : 'all'))
const applied = computed(() => catalogQuery(route.query))
const appliedCategory = computed(() => Number(applied.value.categoryId) || 0)

/**
 * /items 一个路由三种视图：
 *   catalog  —— 目录页：搜索 + 分类卡 + 最新 8 件
 *   category —— 分类页：分类头部 + 相关分类 + 热门轨道 + 网格
 *   list     —— 完整列表：关键词/排序/翻页/scope=all
 * 个人页（mine / favorites）保持原样，不受这里影响。
 */
const isCatalog = computed(() =>
  mode.value === 'all' &&
  !applied.value.categoryId &&
  !applied.value.keyword &&
  applied.value.sort === 'latest' &&
  applied.value.page === 1 &&
  applied.value.scope !== 'all'
)
const view = computed(() => {
  if (mode.value !== 'all') return mode.value
  if (applied.value.categoryId) return 'category'
  return isCatalog.value ? 'catalog' : 'list'
})

const title = computed(() => ({ mine: '我发布的闲置', favorites: '我的收藏', all: '全部物品' })[mode.value])
const heading = computed(() => {
  if (view.value === 'category') return categoryName(appliedCategory.value)
  if (applied.value.keyword) return '搜索结果'
  return title.value
})
const subTitle = computed(() =>
  mode.value === 'mine'
    ? '管理你分享的好物，让闲置拥有新去处。'
    : mode.value === 'favorites'
      ? '把心动好物留下，需要时再来看看。'
      : applied.value.keyword
        ? `正在找“${applied.value.keyword}”相关的物品。`
        : '带着需要来，找到合适的那一件。'
)

const catOpen = ref(false)
const catPickerEl = ref(null)

const sortLabels = { latest: '最新发布', hot: '热度优先', priceAsc: '价格从低到高', priceDesc: '价格从高到低', recommend: '推荐优先' }
const gridItems = computed(() => (view.value === 'catalog' ? latest.value : rows.value))
const categoryName = (id) => categories.value.find((c) => c.id === Number(id))?.name || '全部分类'

let requestId = 0
const metaCache = new Map()

function endpoint() {
  if (mode.value === 'mine') return '/items/mine'
  if (mode.value === 'favorites') return '/favorites'
  return '/items'
}

async function load() {
  const id = ++requestId
  busy.value = true
  error.value = ''
  try {
    if (view.value === 'catalog') {
      // 目录页只取 8 件最新；total 复用同一次响应，供“查看全部 N 件”
      const data = await request.get('/items', { params: { sort: 'latest', size: 8, page: 1 } })
      if (id !== requestId) return
      latest.value = data.list || []
      total.value = data.total || 0
      return
    }

    const data = await request.get(endpoint(), { params: { ...query } })
    if (id !== requestId) return
    rows.value = data.list || []
    total.value = data.total || 0

    if (view.value === 'category') loadCategoryMeta(appliedCategory.value, id)
    else catMeta.value = { total: 0, min: null }
  } catch (e) {
    if (id === requestId) {
      error.value = e.message
      rows.value = []
      latest.value = []
    }
  } finally {
    if (id === requestId) busy.value = false
  }
}

/**
 * 分类页头部的件数与最低日租金。
 * 一次 priceAsc 请求就够：返回的 total 是件数，第一条即最低价。
 */
async function loadCategoryMeta(categoryId, id) {
  const cached = metaCache.get(categoryId)
  if (cached) {
    catMeta.value = cached
    return
  }

  const res = await request
    .get('/items', { params: { categoryId, sort: 'priceAsc', size: 1, page: 1 }, silent: true })
    .catch(() => null)
  if (id !== requestId) return

  const meta = {
    total: res?.total || 0,
    min: res?.list?.[0]?.dailyPrice ?? null
  }
  metaCache.set(categoryId, meta)
  catMeta.value = meta
}

function search(reset = true) {
  remember(query.keyword)
  if (reset) query.page = 1
  const next = Object.fromEntries(
    Object.entries({ ...query }).filter(([key, value]) => key !== 'size' && value !== '' && value !== null)
  )
  router.push({ path: route.path, query: next })
  if (JSON.stringify(catalogQuery(route.query)) === JSON.stringify(catalogQuery(next))) load()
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
  router.push({ path: '/items', query: { scope: 'all', sort: 'latest' } })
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
  search()
}

function onDocClick(e) {
  if (catOpen.value && catPickerEl.value && !catPickerEl.value.contains(e.target)) catOpen.value = false
}
function onEsc(e) {
  if (e.key === 'Escape') catOpen.value = false
}

function refreshFavorites() {
  if (mode.value === 'favorites') load()
}

async function change(item, remove = false) {
  try {
    await ElMessageBox.confirm(
      remove ? '确认删除这个物品？有历史订单的物品请下架保留。' : '确认修改物品上架状态？',
      '物品管理'
    )
    if (remove) await deleteItem(item.id)
    else await toggleShelf(item.id, item.status !== 'ON_SHELF')
    ElMessage.success('操作成功')
    await load()
  } catch {}
}

onMounted(() => {
  document.addEventListener('click', onDocClick)
  document.addEventListener('keydown', onEsc)
  window.addEventListener('focus', refreshFavorites)
})
onUnmounted(() => {
  requestId++
  document.removeEventListener('click', onDocClick)
  document.removeEventListener('keydown', onEsc)
  window.removeEventListener('focus', refreshFavorites)
})

watch(
  () => route.fullPath,
  () => {
    Object.assign(query, catalogQuery(route.query))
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
      <p class="catalog-breadcrumb">
        <router-link to="/">物品大厅</router-link> /
        <template v-if="view === 'category'">
          <router-link to="/items">全部物品</router-link> / {{ categoryName(appliedCategory) }}
        </template>
        <template v-else-if="applied.keyword">全部物品 / 搜索“{{ applied.keyword }}”</template>
        <template v-else>{{ title }}</template>
      </p>
      <h1>{{ heading }}</h1>

      <!-- 分类页：件数 + 最低价 -->
      <p v-if="view === 'category' && catMeta.total" class="cat-meta">
        <strong>{{ catMeta.total }}</strong> 件在租<template v-if="catMeta.min"> · <strong>¥{{ catMeta.min }}</strong> 起/天</template>
      </p>
      <p v-else-if="view === 'category'" class="muted">这个分类还没有在租的物品，先去看看别的分类。</p>
      <p v-else class="muted">{{ subTitle }}</p>
    </div>
    <div class="catalog-actions">
      <el-button @click="router.push('/items/mine')">我的发布</el-button>
      <el-button type="primary" @click="router.push('/publish')">发布闲置</el-button>
    </div>
  </section>

  <!-- 目录页：搜索 + 按分类浏览（只在 /items 无筛选时出现） -->
  <section v-if="view === 'catalog'" class="catalog-filters" aria-label="搜索与分类">
    <div class="catalog-toolbar">
      <SmartSearch
        class="catalog-search"
        v-model="query.keyword"
        :categories="categories"
        placeholder="输入物品名称或关键词"
        button-label="搜索物品"
        aria-label="搜索物品名称"
        @search="word=>{query.keyword=word;search()}"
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
  </section>

  <!-- 已选条件（分类页不再重复显示分类本身，H1 就是分类名） -->
  <div v-if="view !== 'catalog' && (applied.keyword || (applied.categoryId && view!=='category') || applied.sort!=='latest')" class="active-filters">
    <span>已选条件</span>
    <el-tag v-if="applied.keyword" closable @close="removeFilter('keyword')">关键词：{{ applied.keyword }}</el-tag>
    <el-tag v-if="applied.categoryId && view!=='category'" closable @close="removeFilter('categoryId')">{{ categoryName(applied.categoryId) }}</el-tag>
    <el-tag v-if="applied.sort!=='latest'" closable @close="removeFilter('sort')">{{ sortLabels[applied.sort] }}</el-tag>
  </div>

  <!-- 分类页：相关分类横排 -->
  <!-- 结果条（目录页不显示） -->
  <div v-if="view !== 'catalog'" class="catalog-bar">
    <p aria-live="polite">{{ busy?'正在查找物品…':error?'加载失败':'找到 '+total+' 件物品' }}</p>
    <div class="catalog-sort">
      <span>排序</span>
      <el-select popper-class="rental-popover" v-model="query.sort" aria-label="物品排序" @change="search()">
        <el-option label="最新发布" value="latest"/>
        <el-option label="价格从低到高" value="priceAsc"/>
        <el-option label="价格从高到低" value="priceDesc"/>
        <el-option label="热度优先" value="hot"/>
        <el-option label="推荐优先" value="recommend"/>
      </el-select>
    </div>
  </div>

  <!-- Error state -->
  <el-alert v-if="error" :title="error" type="error" show-icon :closable="false"/>
  <el-button v-if="error" @click="load" style="margin-top:8px">重新加载</el-button>

  <!-- 目录页：最新上架 -->
  <section v-if="view === 'catalog'" class="latest-block">
    <header class="latest-head">
      <h2>最新上架</h2>
      <button type="button" class="latest-more" @click="viewAll">查看全部 {{ total }} 件 →</button>
    </header>
    <ItemSkeleton v-if="busy" :count="8"/>
    <div v-else class="item-grid" :aria-busy="busy">
      <ItemCard v-for="item in latest" :key="item.id" :item="item"/>
    </div>
  </section>

  <!-- 列表 / 分类：商品网格 -->
  <template v-if="view !== 'catalog'">
    <ItemSkeleton v-if="busy" :count="12"/>
    <div v-else class="item-grid catalog-grid" :aria-busy="busy">
      <ItemCard v-for="item in gridItems" :key="item.id" :item="item" @favorite-change="refreshFavorites">
        <template v-if="mode==='mine'" #default>
          <el-tag>{{ ITEM_STATUS_META[item.status]?.label }}</el-tag>
          <el-button link type="primary" @click="router.push('/publish?id='+item.id)">编辑</el-button>
          <el-button link @click="change(item)">上下架</el-button>
          <el-button link type="danger" @click="change(item,true)">删除</el-button>
        </template>
      </ItemCard>
    </div>

    <el-empty
      v-if="!busy&&!error&&!gridItems.length"
      :description="view==='category' ? '这个分类还没有在租的物品' : '没有找到匹配物品，试试其他分类或关键词'"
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
.catalog-heading h1{font-size:34px;margin:0 0 8px;color:var(--grover-ink,#282828);font-weight:700;letter-spacing:-0.02em}
.catalog-actions{display:flex;gap:10px;flex-shrink:0;padding-top:20px}
.cat-meta{margin:0;font-size:13px;color:var(--muted,#6b6b6b)}
.cat-meta strong{font-family:var(--font-display);font-size:20px;font-weight:800;color:var(--brand,#fe1251);letter-spacing:-0.01em}

/* ── Filter panel（仅目录页）── */
.catalog-filters{border:1px solid var(--grover-border,#e7e7e7);border-radius:18px;background:#fff;padding:24px 28px}
.catalog-toolbar{display:flex;align-items:center;gap:12px;flex-wrap:wrap}
.catalog-toolbar .catalog-search{flex:1;max-width:650px}
.catalog-search{display:flex;gap:12px;max-width:650px}
.personal-search .el-input{flex:1}
.cat-picker{position:relative;flex:none}
.cat-trigger{display:inline-flex;align-items:center;gap:8px;height:52px;padding:0 20px;border:1px solid var(--grover-border,#e7e7e7);border-radius:999px;background:#fff;font:inherit;font-size:14px;font-weight:600;color:var(--grover-ink,#282828);cursor:pointer;transition:border-color .15s,color .15s,background .15s}
.cat-trigger:hover{border-color:var(--grover-pink,#fe1251)}
.cat-trigger.is-active{border-color:var(--grover-pink,#fe1251);color:var(--grover-pink,#fe1251)}
.cat-caret{transition:transform .18s ease}
.cat-trigger[aria-expanded="true"] .cat-caret{transform:rotate(180deg)}
.cat-pop{position:absolute;top:calc(100% + 10px);left:0;z-index:30;width:560px;padding:14px;border:1px solid var(--grover-border-light,#efefef);border-radius:16px;background:#fff;box-shadow:0 12px 32px rgba(0,0,0,.12)}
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

/* ── 结果条 ── */
.catalog-bar{display:flex;align-items:center;justify-content:space-between;gap:16px;margin:24px 0 0;color:var(--grover-muted,#545454);font-size:13px}
.catalog-bar p{margin:0}
.catalog-sort{display:flex;align-items:center;gap:12px}
.catalog-sort span{font-size:12px;font-weight:600;color:var(--grover-subtle,#8a8a8a)}
.catalog-sort .el-select{width:160px}
.catalog-grid{margin-top:16px;min-height:100px}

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
