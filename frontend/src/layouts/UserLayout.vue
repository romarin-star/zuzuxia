<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { useFavoritesStore } from '@/stores/favorites'
import { useSearchHistory } from '@/composables/useSearchHistory'
import request from '@/api/request'
import { itemArt } from '@/utils/storefront'
import '@/styles/user-theme.css'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const favorites = useFavoritesStore()
const { history, remember, clear } = useSearchHistory()

const refreshFavorites = () => favorites.ensure(true).catch(() => {})
watch(() => userStore.token, refreshFavorites, { immediate: true })
onMounted(() => window.addEventListener('focus', refreshFavorites))
onUnmounted(() => window.removeEventListener('focus', refreshFavorites))

/* ── 分类（后端真数据，导航与巨幕面板共用） ── */
const categories = ref([])
onMounted(async () => {
  try {
    categories.value = await request.get('/categories')
  } catch {
    categories.value = []
  }
})

const navCategories = computed(() => categories.value.slice(0, 6))

/* 快捷场景：把关键词搜索变成可发现的入口 */
const scenes = [
  { label: '毕业季拍摄', keyword: '相机' },
  { label: '邛海露营', keyword: '帐篷' },
  { label: '宿舍健身', keyword: '哑铃' },
  { label: '周末观影', keyword: '投影仪' }
]

/* ── 巨幕分类面板 ── */
const megaOpen = ref(false)
let megaTimer = null

function openMega() {
  clearTimeout(megaTimer)
  megaOpen.value = true
}

function closeMegaSoon() {
  clearTimeout(megaTimer)
  megaTimer = setTimeout(() => (megaOpen.value = false), 140)
}

function closeMega() {
  clearTimeout(megaTimer)
  megaOpen.value = false
}

function onKeydown(event) {
  if (event.key !== 'Escape') return
  if (megaOpen.value) closeMega()
  if (searchOpen.value) searchOpen.value = false
  if (sheetOpen.value) sheetOpen.value = false
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onUnmounted(() => {
  clearTimeout(megaTimer)
  window.removeEventListener('keydown', onKeydown)
})

/* ── 搜索 ── */
const keyword = ref('')
const searchOpen = ref(false)
const hotWords = ['相机', '投影仪', '帐篷', '吉他', 'Switch', '自行车']

/* 输入即联想：防抖 200ms 查接口，和参考站的实时联想一致 */
const suggestions = ref([])
const searching = ref(false)
let suggestTimer = null
let suggestSeq = 0

watch(keyword, (value) => {
  clearTimeout(suggestTimer)
  const word = value.trim()
  if (!word) {
    suggestions.value = []
    searching.value = false
    return
  }
  searching.value = true
  suggestTimer = setTimeout(async () => {
    const seq = ++suggestSeq
    try {
      const data = await request.get('/items', { params: { keyword: word, size: 5 } })
      if (seq === suggestSeq) suggestions.value = data.list || []
    } catch {
      if (seq === suggestSeq) suggestions.value = []
    } finally {
      if (seq === suggestSeq) searching.value = false
    }
  }, 200)
})

function submitSearch(word) {
  const value = (word ?? keyword.value).trim()
  if (!value) return
  remember(value)
  searchOpen.value = false
  router.push({ path: '/items', query: { keyword: value } })
}

function pickWord(word) {
  keyword.value = word
  submitSearch(word)
}

function goCategory(id) {
  closeMega()
  searchOpen.value = false
  router.push({ path: '/items', query: { categoryId: id } })
}

function goScene(keywordValue) {
  closeMega()
  router.push({ path: '/items', query: { keyword: keywordValue } })
}

/* 路由变化时收起所有浮层 */
watch(
  () => route.fullPath,
  () => {
    closeMega()
    searchOpen.value = false
  }
)

function onSearchBlur() {
  setTimeout(() => (searchOpen.value = false), 120)
}

/* ── 头部随滚动收起/露出（与参考站一致） ── */
const tucked = ref(false)
let lastY = 0

function onScroll() {
  const y = window.scrollY
  if (y < 120) {
    tucked.value = false
  } else if (y > lastY + 6) {
    tucked.value = true
    if (megaOpen.value) megaOpen.value = false
  } else if (y < lastY - 6) {
    tucked.value = false
  }
  lastY = y
}

onMounted(() => window.addEventListener('scroll', onScroll, { passive: true }))
onUnmounted(() => window.removeEventListener('scroll', onScroll))

/* ── 移动端抽屉菜单 ── */
const sheetOpen = ref(false)

watch(
  () => route.fullPath,
  () => (sheetOpen.value = false)
)

/* ── 账户菜单 ── */
async function handleCommand(command) {
  if (command === 'logout') {
    try {
      await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
    } catch {
      return
    }
    userStore.logout()
    ElMessage.success('已退出登录')
    router.push('/login')
  } else if (command === 'profile') {
    router.push('/profile')
  } else if (command === 'wallet') {
    router.push('/wallet')
  } else if (command === 'admin') {
    router.push('/admin')
  } else if (command === 'orders') {
    router.push('/orders')
  }
}

const footerColumns = [
  {
    title: '租租侠',
    items: [
      { label: '平台介绍', to: '/' },
      { label: '使用指南', to: '/items' },
      { label: '信用体系', to: '/credit/1' },
      { label: '安全保障', to: '/items' }
    ]
  },
  {
    title: '租东西',
    items: [
      { label: '热门好物', to: '/items?sort=hot' },
      { label: '全部物品', to: '/items' },
      { label: '发布闲置', to: '/publish' },
      { label: '我的收藏', to: '/favorites' }
    ]
  },
  {
    title: '帮助',
    items: [
      { label: '租赁流程', to: '/items' },
      { label: '押金说明', to: '/items' },
      { label: '归还与验收', to: '/orders' },
      { label: '争议处理', to: '/orders' }
    ]
  }
]
</script>

<template>
  <el-container class="user-layout">
    <a class="skip-link" href="#main">跳到主要内容</a>

    <!-- ① 通栏提示条 -->
    <div class="announce">
      <span>西昌同城自提 · 当面验收 · 验收通过后押金退回钱包余额</span>
    </div>

    <!-- ② 主栏 -->
    <header class="masthead" :class="{ 'is-open': megaOpen, 'is-tucked': tucked && !megaOpen }" @mouseleave="megaOpen && closeMegaSoon()">
      <div class="shell masthead-row">
        <router-link class="logo" to="/" aria-label="租租侠首页">
          <svg class="logo-mark" viewBox="0 0 40 40" aria-hidden="true">
            <path
              d="M30.5 12.4A12.6 12.6 0 0 0 8.4 18.6"
              fill="none"
              stroke="currentColor"
              stroke-width="5.4"
              stroke-linecap="round"
            />
            <path
              d="M9.5 27.6a12.6 12.6 0 0 0 22.1-6.2"
              fill="none"
              stroke="currentColor"
              stroke-width="5.4"
              stroke-linecap="round"
            />
            <circle cx="31.6" cy="17.4" r="2.9" fill="currentColor" />
          </svg>
          <span class="logo-word">租租侠</span>
        </router-link>

        <div class="masthead-search">
          <form class="search-box" role="search" @submit.prevent="submitSearch()">
            <el-icon class="search-icon"><Search /></el-icon>
            <input
              v-model="keyword"
              type="search"
              class="search-input"
              aria-label="搜索物品"
              placeholder="搜一搜：相机、帐篷、投影仪…"
              @click="searchOpen = true"
              @input="searchOpen = true"
              @keydown.down.prevent="searchOpen = true"
              @blur="onSearchBlur"
            />
            <button
              v-if="keyword"
              type="button"
              class="search-clear"
              aria-label="清空搜索"
              @click="keyword = ''"
            >
              <el-icon><Close /></el-icon>
            </button>
          </form>

          <transition name="drop">
            <div v-if="searchOpen" class="search-panel">
              <!-- 有输入：实时联想结果 -->
              <template v-if="keyword.trim()">
                <p class="search-group-title">{{ searching ? '正在找…' : '搜索结果' }}</p>
                <ul v-if="suggestions.length" class="suggest-list">
                  <li v-for="item in suggestions" :key="item.id">
                    <router-link class="suggest-item" :to="'/items/' + item.id" @click="searchOpen = false">
                      <img :src="itemArt(item)" :alt="item.title" />
                      <span class="suggest-copy">
                        <strong>{{ item.title }}</strong>
                        <span>{{ item.categoryName }} · {{ item.location }}</span>
                      </span>
                      <span class="suggest-price">¥{{ Number(item.dailyPrice).toFixed(0) }}<i>/天</i></span>
                    </router-link>
                  </li>
                </ul>
                <p v-else-if="!searching" class="suggest-empty">
                  没找到「{{ keyword.trim() }}」，换个词试试，或者看看全部物品。
                </p>
                <div class="suggest-foot">
                  <button type="button" class="chip" @mousedown.prevent="submitSearch()">
                    查看「{{ keyword.trim() }}」的全部结果
                  </button>
                </div>
              </template>

              <!-- 无输入：历史 + 热词 -->
              <template v-else>
                <div v-if="history.length" class="search-group">
                  <p class="search-group-title">最近搜过</p>
                  <div class="chip-row">
                    <button
                      v-for="word in history"
                      :key="word"
                      type="button"
                      class="chip"
                      @mousedown.prevent="pickWord(word)"
                    >{{ word }}</button>
                    <button type="button" class="chip chip--ghost" @mousedown.prevent="clear">清空</button>
                  </div>
                </div>
                <div class="search-group">
                  <p class="search-group-title">大家在搜</p>
                  <div class="chip-row">
                    <button
                      v-for="word in hotWords"
                      :key="word"
                      type="button"
                      class="chip"
                      @mousedown.prevent="pickWord(word)"
                    >{{ word }}</button>
                  </div>
                </div>
              </template>
            </div>
          </transition>
        </div>

        <div class="masthead-actions">
          <router-link class="action-text" to="/publish">我要出租</router-link>
          <router-link class="action-text" to="/items">全部物品</router-link>

          <span class="action-divider" aria-hidden="true" />

          <span class="city-pill" title="当前城市">
            <el-icon><Location /></el-icon>
            西昌
          </span>

          <router-link class="icon-btn" to="/favorites" aria-label="我的收藏">
            <el-icon :size="20"><Star /></el-icon>
            <span v-if="favorites.state.ids.size" class="icon-count tabular-nums">
              {{ favorites.state.ids.size }}
            </span>
          </router-link>

          <router-link class="icon-btn" to="/orders" aria-label="订单中心">
            <el-icon :size="20"><ShoppingBag /></el-icon>
          </router-link>

          <el-dropdown v-if="userStore.isLogin" trigger="click" @command="handleCommand">
            <button type="button" class="account-btn" aria-label="账户菜单">
              <el-avatar :size="30" :src="userStore.userInfo?.avatar">
                {{ userStore.nickname.charAt(0) }}
              </el-avatar>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>
                  <span class="account-name">{{ userStore.nickname }}</span>
                </el-dropdown-item>
                <el-dropdown-item command="profile">个人中心</el-dropdown-item>
                <el-dropdown-item command="wallet">
                  我的钱包 · ¥{{ userStore.balance.toFixed(2) }}
                </el-dropdown-item>
                <el-dropdown-item command="orders">订单中心</el-dropdown-item>
                <el-dropdown-item v-if="userStore.isAdmin" command="admin" divided>
                  管理后台
                </el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <router-link v-else class="pill pill--brand pill--sm" to="/login">登录</router-link>

          <button
            type="button"
            class="menu-btn"
            aria-label="打开菜单"
            :aria-expanded="sheetOpen"
            @click="sheetOpen = true"
          >
            <el-icon :size="20"><Menu /></el-icon>
          </button>
        </div>
      </div>

      <!-- ③ 品类导航 -->
      <nav class="catnav" aria-label="品类导航">
        <div class="shell catnav-row">
          <button
            type="button"
            class="catnav-trigger"
            :class="{ 'is-active': megaOpen }"
            :aria-expanded="megaOpen"
            aria-controls="mega-panel"
            @mouseenter="openMega"
            @focus="openMega"
            @click="megaOpen ? closeMega() : openMega()"
          >
            全部分类
            <el-icon :size="12"><ArrowDown /></el-icon>
          </button>

          <router-link
            v-for="cat in navCategories"
            :key="cat.id"
            class="catnav-link"
            :to="{ path: '/items', query: { categoryId: cat.id } }"
          >{{ cat.name }}</router-link>

          <span class="catnav-spacer" />

          <router-link class="catnav-link catnav-link--accent" to="/items?sort=hot">热租榜</router-link>
          <router-link class="catnav-link catnav-link--accent" to="/items?sort=latest">刚上架</router-link>
        </div>
      </nav>

      <!-- 巨幕面板 -->
      <transition name="mega">
        <div
          v-if="megaOpen"
          id="mega-panel"
          class="mega"
          @mouseenter="openMega"
        >
          <div class="shell mega-grid">
            <div class="mega-main">
              <p class="mega-title">按品类找</p>
              <ul class="mega-list">
                <li v-for="cat in categories" :key="cat.id">
                  <button type="button" class="mega-item" @click="goCategory(cat.id)">
                    <span class="mega-dot" :style="{ background: `hsl(${(cat.id * 47) % 360} 84% 58%)` }" />
                    {{ cat.name }}
                  </button>
                </li>
              </ul>
            </div>
            <div class="mega-side">
              <p class="mega-title">按用途找</p>
              <ul class="mega-list">
                <li v-for="scene in scenes" :key="scene.keyword">
                  <button type="button" class="mega-item" @click="goScene(scene.keyword)">
                    {{ scene.label }}
                    <el-icon :size="12" class="mega-arrow"><ArrowRight /></el-icon>
                  </button>
                </li>
              </ul>
            </div>
          </div>
        </div>
      </transition>
    </header>

    <div v-if="megaOpen" class="mega-scrim" @click="closeMega" />

    <!-- ⑦ 移动端抽屉 -->
    <transition name="sheet">
      <div v-if="sheetOpen" class="sheet" role="dialog" aria-modal="true" aria-label="站点菜单">
        <div class="sheet-head">
          <span class="logo">
            <svg class="logo-mark" viewBox="0 0 40 40" aria-hidden="true">
              <path d="M30.5 12.4A12.6 12.6 0 0 0 8.4 18.6" fill="none" stroke="currentColor" stroke-width="5.4" stroke-linecap="round" />
              <path d="M9.5 27.6a12.6 12.6 0 0 0 22.1-6.2" fill="none" stroke="currentColor" stroke-width="5.4" stroke-linecap="round" />
              <circle cx="31.6" cy="17.4" r="2.9" fill="currentColor" />
            </svg>
            <span class="logo-word">租租侠</span>
          </span>
          <button type="button" class="sheet-close" aria-label="关闭菜单" @click="sheetOpen = false">
            <el-icon :size="20"><Close /></el-icon>
          </button>
        </div>

        <div class="sheet-actions">
          <router-link class="pill pill--brand" to="/publish">我要出租</router-link>
          <router-link class="pill pill--ghost" to="/items">全部物品</router-link>
        </div>

        <div class="sheet-city">
          <el-icon><Location /></el-icon>
          当前城市 · 西昌（同城自提）
        </div>

        <router-link
          class="sheet-account"
          :to="userStore.isLogin ? '/profile' : '/login'"
        >
          <el-avatar :size="38" :src="userStore.userInfo?.avatar">
            {{ userStore.isLogin ? userStore.nickname.charAt(0) : '登' }}
          </el-avatar>
          <span class="sheet-account-copy">
            <strong>{{ userStore.isLogin ? userStore.nickname : '登录 / 注册' }}</strong>
            <span>{{ userStore.isLogin ? '余额 ¥' + userStore.balance.toFixed(2) : '登录后可收藏、下单与出租' }}</span>
          </span>
          <el-icon :size="14" class="sheet-chevron"><ArrowRight /></el-icon>
        </router-link>

        <nav class="sheet-nav" aria-label="移动端导航">
          <router-link to="/favorites">我的收藏<el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon></router-link>
          <router-link to="/orders">订单中心<el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon></router-link>
          <router-link to="/wallet">我的钱包<el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon></router-link>
        </nav>

        <p class="sheet-title">按品类逛</p>
        <div class="sheet-cats">
          <router-link
            v-for="cat in categories"
            :key="cat.id"
            :to="{ path: '/items', query: { categoryId: cat.id } }"
          >{{ cat.name }}</router-link>
        </div>
      </div>
    </transition>

    <!-- ④ 内容 -->
    <el-main id="main" class="main" :class="{ 'main--flush': route.path === '/' }">
      <router-view />
    </el-main>

    <!-- ⑤ 帮助引导条 -->
    <section class="shell invite-strip">
      <span class="invite-icon"><el-icon :size="18"><Service /></el-icon></span>
      <div class="invite-copy">
        <p class="invite-title">押金怎么退、东西坏了怎么办？</p>
        <p class="invite-sub">常见问题都写清楚了；说不明白的，直接找客服。</p>
      </div>
      <router-link class="pill pill--dark pill--sm" to="/orders">找客服</router-link>
    </section>

    <!-- ⑥ 页脚 -->
    <footer class="site-footer">
      <div class="shell">
        <div class="footer-grid">
          <div v-for="col in footerColumns" :key="col.title" class="footer-col">
            <p class="footer-title">{{ col.title }}</p>
            <router-link v-for="item in col.items" :key="item.label" class="footer-link" :to="item.to">
              {{ item.label }}
            </router-link>
          </div>

          <div class="footer-side">
            <span class="footer-select">
              <el-icon><ChatDotRound /></el-icon>
              客服在线 9:00–22:00
            </span>
            <span class="footer-select">
              <el-icon><Location /></el-icon>
              西昌 · 同城自提
            </span>
          </div>
        </div>

        <div class="footer-help">
          <span>有问题想问人？</span>
          <router-link class="pill pill--ghost pill--sm" to="/orders">联系客服</router-link>
        </div>

        <div class="footer-bottom">
          <span class="footer-brand">
            <svg class="logo-mark logo-mark--sm" viewBox="0 0 40 40" aria-hidden="true">
              <path d="M30.5 12.4A12.6 12.6 0 0 0 8.4 18.6" fill="none" stroke="currentColor" stroke-width="5.4" stroke-linecap="round" />
              <path d="M9.5 27.6a12.6 12.6 0 0 0 22.1-6.2" fill="none" stroke="currentColor" stroke-width="5.4" stroke-linecap="round" />
              <circle cx="31.6" cy="17.4" r="2.9" fill="currentColor" />
            </svg>
            租租侠 © 2026
          </span>
          <span class="footer-legal">
            <router-link to="/">用户协议</router-link>
            <router-link to="/">隐私说明</router-link>
          </span>
        </div>
      </div>
    </footer>
  </el-container>
</template>

<style scoped>
.user-layout {
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  background: #fff;
}

.skip-link {
  position: absolute;
  left: -9999px;
  top: 0;
  z-index: 999;
  padding: 10px 16px;
  background: #fff;
  border-radius: 0 0 12px 0;
}

.skip-link:focus {
  left: 0;
}

/* ── 通栏提示条 ── */
.announce {
  position: relative;
  z-index: 61;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 30px;
  padding: 5px 16px;
  background: #5c1a24;
  color: #fff;
  font-size: 12.5px;
  font-weight: 600;
  letter-spacing: 0.01em;
  text-align: center;
}

/* ── 主栏 ── */
.masthead {
  /* 与参考站一致：吸顶 + 下滚收起、上滚滑出 */
  position: sticky;
  top: 0;
  transition: transform 0.28s cubic-bezier(0.22, 0.61, 0.36, 1);
  z-index: 60;
  background: #fff;
  box-shadow: 0 1px 0 var(--line);
}

.masthead.is-tucked {
  transform: translateY(-100%);
}

.masthead-row {
  display: flex;
  align-items: center;
  gap: 24px;
  height: 95px;
}

.logo {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  flex: none;
  color: var(--brand);
}

.logo-mark {
  width: 30px;
  height: 30px;
}

.logo-mark--sm {
  width: 20px;
  height: 20px;
}

.logo-word {
  font-family: var(--font-display);
  font-size: 23px;
  font-weight: 900;
  letter-spacing: -0.06em;
  color: var(--brand);
}

/* 搜索 */
.masthead-search {
  position: relative;
  flex: 1;
  max-width: 448px;
}

.search-box {
  display: flex;
  flex: 0 0 448px;
  align-items: center;
  height: 48px;
  padding: 0 8px 0 18px;
  border: 2px solid var(--line);
  border-radius: var(--radius-pill);
  transition: border-color 0.18s ease;
}

.search-box:focus-within {
  border-color: var(--ink);
}

.search-icon {
  flex: none;
  font-size: 18px;
  color: var(--ink);
}

.search-input {
  flex: 1 1 auto;
  min-width: 0;
  height: 100%;
  padding: 0 8px;
  border: 0;
  outline: none;
  background: transparent;
  font-family: var(--font-ui);
  font-size: 15px;
  color: var(--ink);
}

.search-input::placeholder {
  color: #9a9a9a;
}

.search-input::-webkit-search-cancel-button {
  display: none;
}

.search-clear {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border: 0;
  border-radius: 50%;
  background: var(--surface);
  color: var(--ink);
  cursor: pointer;
}

.search-panel {
  position: absolute;
  left: 0;
  right: 0;
  top: calc(100% + 8px);
  z-index: 5;
  padding: 18px 18px 6px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 18px;
  box-shadow: 0 18px 40px rgba(0, 0, 0, 0.1);
}

.search-group + .search-group {
  margin-top: 14px;
}

.search-group-title {
  margin: 0 0 8px;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.1em;
  text-transform: uppercase;
  color: var(--subtle);
}

.chip-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding-bottom: 10px;
}

.chip {
  padding: 6px 12px;
  border: 1px solid var(--line-strong);
  border-radius: var(--radius-pill);
  background: #fff;
  font-family: var(--font-ui);
  font-size: 13px;
  color: var(--ink);
  cursor: pointer;
  transition: border-color 0.16s ease, background-color 0.16s ease;
}

.chip:hover {
  border-color: var(--ink);
  background: var(--surface);
}

.chip--ghost {
  border-color: transparent;
  color: var(--subtle);
}

.suggest-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.suggest-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 8px 6px;
  border-radius: 12px;
}

.suggest-item:hover {
  background: var(--surface);
}

.suggest-item img {
  width: 44px;
  height: 44px;
  flex: none;
  object-fit: contain;
  border-radius: 10px;
  background: var(--surface);
}

.suggest-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  flex: 1;
}

.suggest-copy strong {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.suggest-copy span {
  font-size: 11.5px;
  color: var(--muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.suggest-price {
  flex: none;
  font-size: 13px;
  font-weight: 800;
  color: var(--brand);
  font-variant-numeric: tabular-nums;
}

.suggest-price i {
  font-style: normal;
  font-size: 11px;
  font-weight: 500;
  color: var(--muted);
  margin-left: 1px;
}

.suggest-empty {
  margin: 0;
  padding: 6px 4px 10px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--muted);
}

.suggest-foot {
  display: flex;
  padding: 2px 0 10px;
}

/* 右侧动作 */
.masthead-actions {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-left: auto;
  flex: none;
}

.action-text {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ink);
  white-space: nowrap;
}

.action-text:hover {
  color: var(--brand);
}

.action-divider {
  width: 1px;
  height: 18px;
  background: var(--line-strong);
}

.city-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  background: var(--surface);
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
}

.icon-btn {
  position: relative;
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  color: var(--ink);
  transition: background-color 0.16s ease;
}

.icon-btn:hover {
  background: var(--surface);
}

.icon-count {
  position: absolute;
  top: 1px;
  right: 0;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: 8px;
  background: #5c1a24;
  color: #fff;
  font-size: 10px;
  font-weight: 700;
  line-height: 16px;
  text-align: center;
}

.menu-btn {
  display: none;
  place-items: center;
  width: 38px;
  height: 38px;
  border: 1px solid var(--line-strong);
  border-radius: 50%;
  background: #fff;
  color: var(--ink);
  cursor: pointer;
}

/* 移动端抽屉 */
.sheet {
  position: fixed;
  inset: 0;
  z-index: 80;
  display: flex;
  flex-direction: column;
  gap: 20px;
  padding: 14px var(--gutter) 40px;
  background: #fff;
  overflow-y: auto;
}

.sheet-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.sheet-close {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border: 1px solid var(--line-strong);
  border-radius: 50%;
  background: #fff;
  color: var(--ink);
  cursor: pointer;
}

.sheet-actions {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.sheet-city {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 12px 16px;
  border-radius: 14px;
  background: var(--surface);
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ink);
}

.sheet-account {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border-radius: 14px;
  background: var(--surface);
}

.sheet-account-copy {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.sheet-account-copy strong {
  font-size: 15px;
  font-weight: 800;
  color: var(--ink);
}

.sheet-account-copy span {
  font-size: 12px;
  color: var(--muted);
}

.sheet-chevron {
  margin-left: auto;
  color: var(--subtle);
}

.sheet-nav {
  display: flex;
  flex-direction: column;
}

.sheet-nav a {
  display: flex;
  align-items: center;
  padding: 15px 2px;
  border-bottom: 1px solid var(--line);
  font-size: 16px;
  font-weight: 600;
  color: var(--ink);
}

.sheet-title {
  margin: 4px 0 -6px;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: var(--subtle);
}

.sheet-cats {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.sheet-cats a {
  padding: 12px 14px;
  border-radius: 12px;
  background: var(--surface);
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
}

.sheet-enter-active,
.sheet-leave-active {
  transition: opacity 0.18s ease, transform 0.22s cubic-bezier(0.22, 0.61, 0.36, 1);
}

.sheet-enter-from,
.sheet-leave-to {
  opacity: 0;
  transform: translateY(-12px);
}

.account-btn {
  display: grid;
  place-items: center;
  padding: 0;
  border: 0;
  background: none;
  cursor: pointer;
}

.account-name {
  font-weight: 700;
  color: var(--ink);
}

/* ── 品类导航 ── */
.catnav {
  border-bottom: 1px solid var(--line);
}

.catnav-row {
  display: flex;
  align-items: center;
  gap: 26px;
  height: 46px;
  overflow-x: auto;
  scrollbar-width: none;
}

.catnav-row::-webkit-scrollbar {
  height: 0;
}

.catnav-trigger,
.catnav-link {
  position: relative;
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 46px;
  border: 0;
  background: none;
  font-family: var(--font-ui);
  font-size: 14px;
  font-weight: 500;
  color: var(--ink);
  white-space: nowrap;
  cursor: pointer;
  transition: color 0.16s ease;
}

.catnav-trigger::after,
.catnav-link::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 2px;
  background: var(--ink);
  transform: scaleX(0);
  transform-origin: left;
  transition: transform 0.22s cubic-bezier(0.22, 0.61, 0.36, 1);
}

.catnav-trigger:hover,
.catnav-link:hover {
  color: #000;
}

.catnav-trigger:hover::after,
.catnav-link:hover::after,
.catnav-trigger.is-active::after {
  transform: scaleX(1);
}

.catnav-trigger.is-active {
  font-weight: 700;
}

.catnav-spacer {
  flex: 1;
}

.catnav-link--accent {
  color: var(--brand);
  font-weight: 600;
}

/* 巨幕面板 */
.mega {
  position: absolute;
  left: 0;
  right: 0;
  top: 100%;
  z-index: 3;
  background: #fff;
  border-top: 1px solid var(--line);
  box-shadow: 0 24px 40px rgba(0, 0, 0, 0.08);
}

.mega-grid {
  display: grid;
  grid-template-columns: 1.45fr 1fr;
  gap: 56px;
  padding-block: 28px 34px;
}

.mega-title {
  margin: 0 0 14px;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: var(--subtle);
}

.mega-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px 24px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.mega-side .mega-list {
  grid-template-columns: 1fr;
}

.mega-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 9px 0;
  border: 0;
  background: none;
  font-family: var(--font-ui);
  font-size: 14.5px;
  font-weight: 500;
  color: var(--ink);
  text-align: left;
  cursor: pointer;
}

.mega-item:hover {
  color: var(--brand);
}

.mega-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex: none;
}

.mega-arrow {
  margin-left: auto;
  color: var(--subtle);
}

.mega-scrim {
  position: fixed;
  inset: 0;
  z-index: 40;
  background: rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(1.5px);
}

/* ── 内容 ── */
.main {
  flex: 1;
  width: 100%;
  max-width: var(--shell);
  margin-inline: auto;
  padding: 30px var(--gutter) 56px;
  overflow: visible;
}

.main--flush {
  max-width: none;
  padding: 0;
}

/* ── 发布条 ── */
/* ── 页脚 ── */
.site-footer {
  padding-block: 44px 28px;
  background: #fff;
  border-top: 1px solid var(--line);
}

.footer-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr)) 1.25fr;
  gap: 32px;
}

.footer-title {
  margin: 0 0 16px;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: var(--subtle);
}

.footer-link {
  display: block;
  padding: 6px 0;
  font-size: 14.5px;
  color: var(--ink);
}

.footer-link:hover {
  color: var(--brand);
}

.footer-side {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
}

.footer-select {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
  color: var(--muted);
}

.footer-help {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 14px;
  margin-top: 40px;
  padding-top: 24px;
  border-top: 1px solid var(--line);
  font-size: 14px;
  color: var(--ink);
}

.footer-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  flex-wrap: wrap;
  margin-top: 24px;
  padding-top: 20px;
  border-top: 1px solid var(--line);
  font-size: 13px;
  color: var(--muted);
}

.footer-brand {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--muted);
}

.footer-brand .logo-mark {
  color: var(--brand);
}

.footer-legal {
  display: inline-flex;
  align-items: center;
  gap: 22px;
  flex-wrap: wrap;
}

.footer-legal a:hover {
  color: var(--ink);
}


/* ── 动效 ── */
.drop-enter-active,
.drop-leave-active {
  transition: opacity 0.16s ease, transform 0.16s ease;
}

.drop-enter-from,
.drop-leave-to {
  opacity: 0;
  transform: translateY(-4px);
}

.mega-enter-active,
.mega-leave-active {
  transition: opacity 0.2s ease, transform 0.2s cubic-bezier(0.22, 0.61, 0.36, 1);
}

.mega-enter-from,
.mega-leave-to {
  opacity: 0;
  transform: translateY(-8px);
}

/* ── 响应式 ── */
@media (max-width: 1180px) {
  .masthead-row {
    gap: 16px;
  }

  .action-text,
  .action-divider,
  .city-pill {
    display: none;
  }

  .catnav-row {
    gap: 20px;
  }
}

@media (max-width: 860px) {
  .menu-btn {
    display: grid;
  }

  /* 参考站小屏把横向类目条收进菜单 */
  .catnav {
    display: none;
  }

  /* 参考站小屏把横向类目条收进菜单 */
  .catnav {
    display: none;
  }

  .catnav-row {
    padding-right: 28px;
    mask-image: linear-gradient(90deg, #000 0, #000 calc(100% - 76px), transparent 100%);
  }

  .masthead-row {
    height: auto;
    padding-block: 12px;
    flex-wrap: wrap;
  }

  .logo-word {
    font-size: 20px;
  }

  .masthead-search {
    order: 3;
    max-width: none;
    flex-basis: 100%;
  }

  .search-box {
    height: 44px;
  }

  .masthead-actions {
    gap: 8px;
  }

  .footer-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .footer-side {
    grid-column: 1 / -1;
  }

  .mega-grid {
    grid-template-columns: 1fr;
    gap: 20px;
    padding-block: 20px 24px;
  }

  .mega-list {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 560px) {
  .footer-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .footer-help {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
