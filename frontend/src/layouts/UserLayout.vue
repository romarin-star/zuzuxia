<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, ElNotification } from 'element-plus'
import { createStream } from '@/api/stream'
import { chatApi } from '@/api/chat'
import { useUserStore } from '@/stores/user'
import { useAuthModalStore } from '@/stores/authModal'
import { useFavoritesStore } from '@/stores/favorites'
import { useFollowsStore } from '@/stores/follows'
import { useSearchHistory } from '@/composables/useSearchHistory'
import request from '@/api/request'
import { itemArt } from '@/utils/storefront'
import { avatarUrl } from '@/utils/constants'
import AvatarUploader from '@/components/AvatarUploader.vue'
import '@/styles/user-theme.css'

const router = useRouter()
const route = useRoute()
const isMessages = computed(() => route.path === '/messages')
const userStore = useUserStore()
const authModal = useAuthModalStore()
const favorites = useFavoritesStore()
const follows = useFollowsStore()
const { history, remember, clear } = useSearchHistory()

const refreshFavorites = () => favorites.ensure(true).catch(() => {})
const refreshFollows = () => follows.ensure(true, { silent: true }).catch(() => {})
let lastFocusRefresh = 0
let lastVisibilityRefresh = 0

function onWindowFocus() {
  const now = Date.now()
  if (now - lastFocusRefresh < 30000) return
  lastFocusRefresh = now
  refreshFavorites()
  refreshFollows()
  refreshUnread()
  if (!isMessages.value) {
    refreshChatUnread()
  }
  refreshDefaultAddress()
}

function onVisibilityChange() {
  if (document.hidden || !userStore.isLogin) return
  const now = Date.now()
  if (now - lastVisibilityRefresh < 3000) return
  lastVisibilityRefresh = now
  refreshUnread()
  if (!isMessages.value) {
    refreshChatUnread()
  }
}

// 聊天消息未读数：登录后拉一次，随 SSE / 聊天页实时同步，并每 60 秒兜底刷新
const chatUnread = ref(0)
let chatUnreadSeq = 0
let chatUnreadTimer = null

async function refreshChatUnread() {
  clearTimeout(chatUnreadTimer)
  chatUnreadTimer = null
  const seq = ++chatUnreadSeq
  if (!userStore.isLogin) { chatUnread.value = 0; return }
  try {
    const list = await chatApi.listConversations({ silent: true })
    if (seq !== chatUnreadSeq) return
    const rows = Array.isArray(list) ? list : []
    chatUnread.value = rows.reduce((sum, c) => sum + (Number(c?.unreadCount) || 0), 0)
  } catch {
    // 静默刷新失败时保留原值，避免网络波动误清角标
  }
}

function scheduleRefreshChatUnread(delay = 100) {
  clearTimeout(chatUnreadTimer)
  chatUnreadTimer = setTimeout(() => {
    chatUnreadTimer = null
    refreshChatUnread()
  }, delay)
}

function onChatUnreadUpdated(event) {
  const count = event?.detail?.count
  if (typeof count === 'number' && Number.isFinite(count)) {
    clearTimeout(chatUnreadTimer)
    chatUnreadTimer = null
    chatUnreadSeq++
    chatUnread.value = Math.max(0, Math.floor(count))
    return
  }
  refreshChatUnread()
}

let userStream = null

function closeUserStream() {
  if (userStream) {
    userStream.close()
    userStream = null
  }
}

function connectUserStream() {
  closeUserStream()
  if (!userStore.isLogin) return
  userStream = createStream({
    onEvent(name, data) {
      if (name === 'message') {
        const myId = Number(userStore.userInfo?.id)
        const fromSelf = myId && data?.senderId != null && Number(data.senderId) === myId
        if (!fromSelf && !isMessages.value) {
          scheduleRefreshChatUnread()
        }
      } else if (name === 'read') {
        const myId = Number(userStore.userInfo?.id)
        if (!myId || data?.userId == null || Number(data.userId) === myId) {
          scheduleRefreshChatUnread(80)
        }
      } else if (name === 'recall' || name === 'conversation' || name === 'conversation_hidden') {
        if (!isMessages.value) {
          scheduleRefreshChatUnread()
        }
      } else if (name === 'item_audit') {
        refreshUnread()
        window.dispatchEvent(new CustomEvent('zuzuxia:item-audit-updated', { detail: data }))
        window.dispatchEvent(new CustomEvent('zuzuxia:notifications-updated'))
        const uid = Number(userStore.userInfo?.id)
        if (data && uid && Number(data.ownerId) === uid) {
          if (data.approved === true) {
            ElNotification({
              title: '物品审核通过',
              message: data.message || `「${data.title || '物品'}」已通过审核并自动上架`,
              type: 'success',
              duration: 6000,
              onClick: () => router.push('/items/mine')
            })
          } else if (data.approved === false) {
            ElNotification({
              title: '物品上架申请被驳回',
              message: data.message || `「${data.title || '物品'}」未通过审核${data.auditReason ? `：${data.auditReason}` : ''}`,
              type: 'warning',
              duration: 8000,
              onClick: () => router.push('/items/mine')
            })
          }
        }
      } else if (name === 'notification') {
        refreshUnread()
        window.dispatchEvent(new CustomEvent('zuzuxia:notifications-updated'))
      }
    },
    onReconnect() {
      refreshUnread()
      refreshChatUnread()
      window.dispatchEvent(new CustomEvent('zuzuxia:item-audit-updated', { detail: { reconnect: true } }))
    }
  })
}

// 站内通知未读数：登录后拉一次，之后每 60 秒刷新
const unread = ref(0)
let unreadTimer = null
async function refreshUnread() {
  if (!userStore.isLogin) { unread.value = 0; return }
  try {
    const data = await request.get('/notifications/unread-count', { silent: true })
    unread.value = Number(data?.count) || 0
  } catch { unread.value = 0 }
}

/* ── 当前默认地址（顶栏地址按钮展示所在地区，超长省略、悬停显示全部地区） ── */
const defaultAddress = ref(null)
async function refreshDefaultAddress() {
  if (!userStore.isLogin) { defaultAddress.value = null; return }
  try {
    const list = await request.get('/addresses', { silent: true })
    if (Array.isArray(list) && list.length) {
      defaultAddress.value = list.find((a) => a.isDefault === 1 || a.isDefault === true) || list[0]
    } else {
      defaultAddress.value = null
    }
  } catch {
    defaultAddress.value = null
  }
}
const defaultRegion = computed(() => String(defaultAddress.value?.region || '').trim())
const defaultRegionLabel = computed(() => defaultRegion.value || '地址信息')

watch(() => userStore.token, () => {
  refreshFavorites()
  refreshFollows()
  refreshUnread()
  if (!isMessages.value) {
    refreshChatUnread()
  }
  refreshDefaultAddress()
  connectUserStream()
}, { immediate: true })

watch(isMessages, (now, prev) => {
  if (prev && !now && userStore.isLogin) {
    refreshChatUnread()
  }
})

// 尽早注册聊天未读同步事件，避免子组件 Messages 先于父组件 onMounted 触发时漏接
if (typeof window !== 'undefined') {
  window.addEventListener('zuzuxia:chat-unread-updated', onChatUnreadUpdated)
}

onMounted(() => {
  unreadTimer = setInterval(() => {
    refreshUnread()
    if (!isMessages.value) {
      refreshChatUnread()
    }
  }, 60000)
  window.addEventListener('focus', onWindowFocus)
  document.addEventListener('visibilitychange', onVisibilityChange)
  window.addEventListener('zuzuxia:notifications-updated', refreshUnread)
  window.addEventListener('zuzuxia:address-updated', refreshDefaultAddress)
})
onUnmounted(() => {
  closeUserStream()
  if (unreadTimer) clearInterval(unreadTimer)
  clearTimeout(chatUnreadTimer)
  clearTimeout(suggestTimer)
  document.body.style.overflow = ''
  window.removeEventListener('focus', onWindowFocus)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  window.removeEventListener('zuzuxia:notifications-updated', refreshUnread)
  window.removeEventListener('zuzuxia:chat-unread-updated', onChatUnreadUpdated)
  window.removeEventListener('zuzuxia:address-updated', refreshDefaultAddress)
})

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

/* 快捷场景：优先直达对应真实分类，确保能找到对应物品 */
const scenes = [
  { label: '旅行拍摄', category: '摄影器材', keyword: '相机' },
  { label: '户外露营', category: '户外露营', keyword: '露营' },
  { label: '居家健身', category: '运动健身', keyword: '健身' },
  { label: '周末观影', category: '影音设备', keyword: '投影' }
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
const searchRoot = ref(null)
const searchInput = ref(null)
const activeIndex = ref(-1)

/* 输入即联想：防抖 200ms 并行查物品与用户 */
const suggestions = ref([])
const userSuggestions = ref([])
const searching = ref(false)
let suggestTimer = null
let suggestSeq = 0

const totalSuggestCount = computed(() => userSuggestions.value.length + suggestions.value.length)

const activeOptionId = computed(() =>
  activeIndex.value >= 0 ? `search-suggest-${activeIndex.value}` : undefined
)

watch(keyword, (value) => {
  clearTimeout(suggestTimer)
  activeIndex.value = -1
  const word = value.trim()
  // 关键词一变就立刻占号：在途的旧请求回来时序号已失效，不会覆盖新输入
  const seq = ++suggestSeq
  if (!word) {
    suggestions.value = []
    userSuggestions.value = []
    searching.value = false
    return
  }
  // 先清掉上一次的结果，避免「输入的是新词、列出来的是旧词」的错配
  suggestions.value = []
  userSuggestions.value = []
  searching.value = true
  suggestTimer = setTimeout(async () => {
    try {
      const [itemData, userData] = await Promise.all([
        request.get('/items', { params: { keyword: word, size: 5 }, silent: true }).catch(() => null),
        request.get('/users/search', { params: { keyword: word, limit: 3 }, silent: true }).catch(() => [])
      ])
      if (seq === suggestSeq) {
        suggestions.value = itemData?.list || []
        userSuggestions.value = Array.isArray(userData) ? userData : []
      }
    } catch {
      if (seq === suggestSeq) {
        suggestions.value = []
        userSuggestions.value = []
      }
    } finally {
      if (seq === suggestSeq) searching.value = false
    }
  }, 200)
})

function openSearch() {
  searchOpen.value = true
}

function closeSearch() {
  searchOpen.value = false
  activeIndex.value = -1
}

function submitSearch(word) {
  const value = (word ?? keyword.value).trim()
  if (!value) return
  remember(value)
  closeSearch()
  router.push({ path: '/items', query: { keyword: value } })
}

function pickWord(word) {
  keyword.value = word
  submitSearch(word)
}

function clearKeyword() {
  keyword.value = ''
  activeIndex.value = -1
  // 清空后留在面板里继续给历史/热词，而不是把面板一并收起
  searchOpen.value = true
  searchInput.value?.focus()
}

function openSuggestion(index) {
  const uLen = userSuggestions.value.length
  if (index < uLen) {
    const u = userSuggestions.value[index]
    if (!u) return
    remember(keyword.value.trim())
    closeSearch()
    router.push('/credit/' + u.id)
    return
  }
  const item = suggestions.value[index - uLen]
  if (!item) return
  remember(keyword.value.trim())
  closeSearch()
  router.push('/items/' + item.id)
}

/* 点击联想项：跳转由 router-link 负责，这里只记历史；
   面板的收起交给路由变化监听，避免在点击瞬间卸载节点 */
function rememberKeyword() {
  const value = keyword.value.trim()
  if (value) remember(value)
}

function onSearchKeydown(event) {
  if (event.key === 'Escape') {
    closeSearch()
    searchInput.value?.blur()
    return
  }
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    searchOpen.value = true
    if (!totalSuggestCount.value) return
    activeIndex.value = (activeIndex.value + 1) % totalSuggestCount.value
    return
  }
  if (event.key === 'ArrowUp') {
    event.preventDefault()
    if (!totalSuggestCount.value) return
    activeIndex.value = activeIndex.value <= 0 ? totalSuggestCount.value - 1 : activeIndex.value - 1
    return
  }
  if (event.key === 'Enter' && activeIndex.value >= 0) {
    event.preventDefault()
    openSuggestion(activeIndex.value)
  }
}

// 键盘高亮时把该项滚进可视区（小屏面板有最大高度）
watch(activeIndex, (index) => {
  if (index < 0) return
  requestAnimationFrame(() => {
    searchRoot.value?.querySelector('.suggest-item.is-active')?.scrollIntoView({ block: 'nearest' })
  })
})

function goCategory(id) {
  closeMega()
  searchOpen.value = false
  router.push({ path: '/items', query: { categoryId: id } })
}

function goScene(scene) {
  closeMega()
  const cat = categories.value.find(
    (c) => c.name === scene.category || (scene.category && String(c.name || '').includes(scene.category))
  )
  if (cat) {
    router.push({ path: '/items', query: { categoryId: cat.id } })
    return
  }
  router.push({ path: '/items', query: { keyword: scene.keyword } })
}

/* 路由变化时收起所有浮层 */
watch(
  () => route.fullPath,
  () => {
    closeMega()
    searchOpen.value = false
  }
)

/**
 * 面板收起规则：
 *   1) 焦点明确移到搜索容器外的另一个元素（如 Tab 走开）→ 关闭；
 *   2) 指针按下落在容器外 → 关闭。
 * 不再用「blur 后 setTimeout 120ms」的写法：那个延时器无法区分
 * 「点击输入框自己」「点清空按钮」「点联想项」，会把这些动作判成"已离开"，
 * 表现就是点了没反应、面板闪一下消失、输入框有焦点却不显示建议。
 */
function onSearchFocusOut(event) {
  if (!event.relatedTarget) return
  if (searchRoot.value?.contains(event.relatedTarget)) return
  closeSearch()
}

function onDocumentPointerDown(event) {
  if (!searchOpen.value) return
  if (searchRoot.value?.contains(event.target)) return
  closeSearch()
}

onMounted(() => document.addEventListener('pointerdown', onDocumentPointerDown, true))
onUnmounted(() => document.removeEventListener('pointerdown', onDocumentPointerDown, true))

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
    // 头部整体上移时搜索面板会跟着飘在半空，直接收起
    if (searchOpen.value) closeSearch()
  } else if (y < lastY - 6) {
    tucked.value = false
  }
  lastY = y
}

onMounted(() => window.addEventListener('scroll', onScroll, { passive: true }))
onUnmounted(() => window.removeEventListener('scroll', onScroll))

/* ── 移动端抽屉菜单 ── */
const sheetOpen = ref(false)

watch(sheetOpen, (open) => {
  document.body.style.overflow = open ? 'hidden' : ''
})

watch(
  () => route.fullPath,
  () => (sheetOpen.value = false)
)

/* ── 账户菜单与登录弹窗 ── */
const avatarOpen = ref(false)

function openLogin() {
  authModal.open()
}

function openLoginFromSheet() {
  sheetOpen.value = false
  authModal.open()
}

async function handleCommand(command) {
  if (command === 'logout') {
    try {
      await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
    } catch {
      return
    }
    userStore.logout()
    ElMessage.success('已退出登录')
    if (route.meta.requiresAuth !== false) {
      router.push('/')
    }
  } else if (command === 'profile') {
    router.push('/profile')
  } else if (command === 'avatar') {
    avatarOpen.value = true
  } else if (command === 'wallet') {
    router.push('/wallet')
  } else if (command === 'admin') {
    router.push('/admin')
  } else if (command === 'orders') {
    router.push('/orders')
  } else if (command === 'messages') {
    router.push('/messages')
  } else if (command === 'follows') {
    router.push('/follows')
  }
}

const footerColumns = computed(() => [
  {
    title: '租租侠',
    items: [
      { label: '平台介绍', to: '/help/about' },
      { label: '使用指南', to: '/help/guide' },
      { label: '信用体系', to: '/help/credit' },
      { label: '安全保障', to: '/help/safety' }
    ]
  },
  {
    title: '租东西',
    items: [
      { label: '大家都在看', to: '/popular' },
      { label: '全部物品', to: '/items' },
      { label: '发布闲置', to: '/publish' },
      { label: '我的收藏', to: '/favorites' },
      { label: '我的关注', to: '/follows' }
    ]
  },
  {
    title: '帮助',
    items: [
      { label: '租赁流程', to: '/help/rental-flow' },
      { label: '押金说明', to: '/help/deposit' },
      { label: '归还与验收', to: '/help/return' },
      { label: '争议处理', to: '/help/dispute' }
    ]
  }
])
</script>

<template>
  <el-container class="user-layout" :class="{ 'user-layout--messages': isMessages }">
    <a class="skip-link" href="#main">跳到主要内容</a>

    <!-- ② 主栏 -->
    <header class="masthead" :class="{ 'is-open': megaOpen, 'is-tucked': tucked && !megaOpen && !isMessages }" @mouseleave="megaOpen && closeMegaSoon()">
      <div class="shell masthead-row">
        <router-link class="logo" to="/" aria-label="租租侠首页">
          <img class="logo-mark" src="/logo-192.png" alt="" />
          <span class="logo-word">租租侠</span>
        </router-link>

        <div ref="searchRoot" class="masthead-search" @focusout="onSearchFocusOut">
          <form class="search-box" role="search" @submit.prevent="submitSearch()">
            <el-icon class="search-icon"><Search /></el-icon>
            <input
              ref="searchInput"
              v-model="keyword"
              type="search"
              class="search-input"
              role="combobox"
              aria-label="搜索物品或用户"
              aria-autocomplete="list"
              aria-controls="header-search-panel"
              :aria-expanded="searchOpen"
              :aria-activedescendant="activeOptionId"
              placeholder="搜一搜：相机、帐篷、投影仪或用户昵称…"
              autocomplete="off"
              @focus="openSearch"
              @click="openSearch"
              @input="openSearch"
              @keydown="onSearchKeydown"
            />
            <button
              v-if="keyword"
              type="button"
              class="search-clear"
              aria-label="清空搜索"
              @mousedown.prevent
              @click="clearKeyword"
            >
              <el-icon><Close /></el-icon>
            </button>
          </form>

          <transition name="drop">
            <div
              v-if="searchOpen"
              id="header-search-panel"
              class="search-panel"
              :role="keyword.trim() ? 'listbox' : 'region'"
              aria-label="搜索建议"
            >
              <!-- 有输入：实时联想结果（用户 + 物品） -->
              <template v-if="keyword.trim()">
                <template v-if="userSuggestions.length">
                  <p class="search-group-title">相关用户</p>
                  <ul class="suggest-list suggest-list--users">
                    <li v-for="(u, uIndex) in userSuggestions" :key="'u-' + u.id" role="presentation">
                      <router-link
                        :id="`search-suggest-${uIndex}`"
                        class="suggest-item"
                        :class="{ 'is-active': activeIndex === uIndex }"
                        role="option"
                        :aria-selected="activeIndex === uIndex"
                        :to="'/credit/' + u.id"
                        @mouseenter="activeIndex = uIndex"
                        @click="rememberKeyword"
                      >
                        <img class="suggest-avatar" :src="avatarUrl(u.avatar)" :alt="u.nickname || u.username" />
                        <span class="suggest-copy">
                          <strong>{{ u.nickname || u.username }}</strong>
                          <span>信用分 {{ u.creditScore ?? 80 }} · {{ u.itemCount || 0 }} 件在租</span>
                        </span>
                        <span class="suggest-user-tag">TA 的主页</span>
                      </router-link>
                    </li>
                  </ul>
                </template>

                <p class="search-group-title">{{ searching ? '正在找…' : '相关物品' }}</p>
                <ul v-if="suggestions.length" class="suggest-list">
                  <li v-for="(item, index) in suggestions" :key="item.id" role="presentation">
                    <router-link
                      :id="`search-suggest-${userSuggestions.length + index}`"
                      class="suggest-item"
                      :class="{ 'is-active': activeIndex === userSuggestions.length + index }"
                      role="option"
                      :aria-selected="activeIndex === userSuggestions.length + index"
                      :to="'/items/' + item.id"
                      @mouseenter="activeIndex = userSuggestions.length + index"
                      @click="rememberKeyword"
                    >
                      <img :src="itemArt(item)" :alt="item.title" />
                      <span class="suggest-copy">
                        <strong>{{ item.title }}</strong>
                        <span>{{ item.categoryName }} · {{ item.location }}</span>
                      </span>
                      <span class="suggest-price">¥{{ Number(item.dailyPrice).toFixed(0) }}<i>/天</i></span>
                    </router-link>
                  </li>
                </ul>
                <p v-else-if="!searching && !userSuggestions.length" class="suggest-empty">
                  没找到与「{{ keyword.trim() }}」相关的物品或用户，换个词试试，或者看看全部物品。
                </p>
                <p v-else-if="!searching" class="suggest-empty">
                  暂无匹配物品，可点击上方用户查看 TA 的主页。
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
          <router-link class="action-text action-text--solid" to="/publish">我要出租</router-link>
          <router-link class="action-text" to="/items">全部物品</router-link>

          <span class="action-divider" aria-hidden="true" />

          <el-tooltip placement="bottom" :show-after="120">
            <template #content>
              <span class="city-tooltip-content">
                {{ defaultRegion || '地址信息：管理收件人、电话与地址' }}
              </span>
            </template>
            <span class="city-pill-wrap">
              <router-link
                class="city-pill"
                to="/address"
                :aria-label="defaultRegion ? `所在地区：${defaultRegion}` : '地址信息：管理收件人、电话与地址'"
              >
                <el-icon class="city-pill-icon"><Location /></el-icon>
                <span class="city-pill-text">{{ defaultRegionLabel }}</span>
              </router-link>
            </span>
          </el-tooltip>

          <router-link class="icon-btn icon-btn--desktop" to="/favorites" title="我的收藏" aria-label="我的收藏">
            <el-icon :size="20"><Star /></el-icon>
          </router-link>

          <router-link class="icon-btn icon-btn--desktop" to="/follows" title="我的关注" aria-label="我的关注">
            <el-icon :size="20"><User /></el-icon>
          </router-link>

          <router-link class="icon-btn icon-btn--desktop" to="/orders" title="订单中心" aria-label="订单中心">
            <el-icon :size="20"><ShoppingBag /></el-icon>
          </router-link>

          <router-link
            class="icon-btn"
            to="/messages"
            title="消息"
            :aria-label="chatUnread ? `消息（${chatUnread} 条未读）` : '消息'"
          >
            <el-icon :size="20"><ChatDotRound /></el-icon>
            <span v-if="chatUnread" class="icon-count tabular-nums">{{ chatUnread > 99 ? '99+' : chatUnread }}</span>
          </router-link>

          <router-link
            class="icon-btn"
            to="/notifications"
            title="站内通知"
            :aria-label="unread ? `站内通知（${unread} 条未读）` : '站内通知'"
          >
            <el-icon :size="20"><Bell /></el-icon>
            <span v-if="unread" class="icon-count tabular-nums">{{ unread > 99 ? '99+' : unread }}</span>
          </router-link>

          <el-dropdown v-if="userStore.isLogin" trigger="click" @command="handleCommand">
            <button type="button" class="account-btn" aria-label="账户菜单">
              <el-avatar :size="30" :src="avatarUrl(userStore.userInfo?.avatar)" />
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>
                  <span class="account-name">{{ userStore.nickname }}</span>
                </el-dropdown-item>
                <el-dropdown-item command="profile">个人中心</el-dropdown-item>
                <el-dropdown-item command="avatar">更换头像</el-dropdown-item>
                <el-dropdown-item command="follows">
                  我的关注<template v-if="follows.count"> · {{ follows.count }}</template>
                </el-dropdown-item>
                <el-dropdown-item command="wallet">
                  我的钱包 · ¥{{ userStore.balance.toFixed(2) }}
                </el-dropdown-item>
                <el-dropdown-item command="orders">订单中心</el-dropdown-item>
                <el-dropdown-item command="messages">
                  消息<template v-if="chatUnread"> · {{ chatUnread > 99 ? '99+' : chatUnread }}</template>
                </el-dropdown-item>
                <el-dropdown-item v-if="userStore.isAdmin" command="admin" divided>
                  管理后台
                </el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <button
            v-else
            type="button"
            class="pill pill--brand pill--sm"
            @click="openLogin"
          >登录</button>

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
            热门分类
            <el-icon :size="12"><ArrowDown /></el-icon>
          </button>

          <router-link
            v-for="cat in navCategories"
            :key="cat.id"
            class="catnav-link"
            :to="{ path: '/items', query: { categoryId: cat.id } }"
          >{{ cat.name }}</router-link>

          <span class="catnav-spacer" />

          <router-link class="catnav-link catnav-link--accent" to="/popular">大家都在看</router-link>
          <router-link class="catnav-link catnav-link--accent" to="/items?scope=latest&sort=latest">最新上架</router-link>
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
                    {{ cat.name }}
                  </button>
                </li>
              </ul>
            </div>
            <div class="mega-side">
              <p class="mega-title">按用途找</p>
              <ul class="mega-list">
                <li v-for="scene in scenes" :key="scene.label">
                  <button type="button" class="mega-item" @click="goScene(scene)">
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
            <img class="logo-mark" src="/logo-192.png" alt="" />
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

        <el-tooltip placement="bottom" :show-after="120" :disabled="!defaultRegion">
          <template #content>
            <span class="city-tooltip-content">{{ defaultRegion }}</span>
          </template>
          <span class="sheet-city-wrap">
            <router-link
              class="sheet-city"
              to="/address"
              :aria-label="defaultRegion ? `所在地区：${defaultRegion}` : '地址信息：管理收件人、电话与地址'"
            >
              <el-icon class="sheet-city-icon"><Location /></el-icon>
              <span class="sheet-city-text">{{ defaultRegionLabel }}</span>
              <el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon>
            </router-link>
          </span>
        </el-tooltip>

        <router-link
          v-if="userStore.isLogin"
          class="sheet-account"
          to="/profile"
        >
          <el-avatar :size="38" :src="avatarUrl(userStore.userInfo?.avatar)" />
          <span class="sheet-account-copy">
            <strong>{{ userStore.nickname }}</strong>
            <span>余额 ¥{{ userStore.balance.toFixed(2) }}</span>
          </span>
          <el-icon :size="14" class="sheet-chevron"><ArrowRight /></el-icon>
        </router-link>
        <button
          v-else
          type="button"
          class="sheet-account sheet-account--btn"
          @click="openLoginFromSheet"
        >
          <span class="sheet-login-icon"><el-icon :size="18"><User /></el-icon></span>
          <span class="sheet-account-copy">
            <strong>登录 / 注册</strong>
            <span>登录后可收藏、下单与出租</span>
          </span>
          <el-icon :size="14" class="sheet-chevron"><ArrowRight /></el-icon>
        </button>

        <nav class="sheet-nav" aria-label="移动端导航">
          <router-link to="/favorites">我的收藏<el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon></router-link>
          <router-link to="/follows">我的关注<el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon></router-link>
          <router-link to="/orders">订单中心<el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon></router-link>
          <router-link to="/messages">
            消息
            <span v-if="chatUnread" class="sheet-badge tabular-nums">{{ chatUnread > 99 ? '99+' : chatUnread }}</span>
            <el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon>
          </router-link>
          <router-link to="/notifications">
            站内通知
            <span v-if="unread" class="sheet-badge tabular-nums">{{ unread > 99 ? '99+' : unread }}</span>
            <el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon>
          </router-link>
          <router-link to="/wallet">我的钱包<el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon></router-link>
          <router-link v-if="userStore.isAdmin" to="/admin">管理后台<el-icon :size="13" class="sheet-chevron"><ArrowRight /></el-icon></router-link>
          <button v-if="userStore.isLogin" type="button" class="sheet-logout" @click="sheetOpen = false; handleCommand('logout')">
            退出登录
          </button>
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
    <el-main id="main" class="main" :class="{ 'main--flush': route.path === '/', 'main--messages': isMessages }">
      <router-view v-slot="{ Component, route: currentRoute }">
        <Transition name="page-fade" mode="out-in">
          <div :key="currentRoute.path" class="route-stage" :class="{ 'route-stage--messages': isMessages }">
            <component :is="Component" />
          </div>
        </Transition>
      </router-view>
    </el-main>

    <!-- ⑤ 帮助引导条 -->
    <section v-if="!isMessages" class="shell invite-strip">
      <span class="invite-icon"><el-icon :size="18"><Service /></el-icon></span>
      <div class="invite-copy">
        <p class="invite-title">押金如何退还、物品损坏怎么处理？</p>
        <p class="invite-sub">押金由平台托管，归还验收通过后原路退回；遇到异常可在订单中发起争议处理。</p>
      </div>
      <router-link class="pill pill--dark pill--sm" to="/orders">前往订单中心</router-link>
    </section>

    <!-- ⑥ 页脚 -->
    <footer v-if="!isMessages" class="site-footer">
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
            <router-link class="footer-select footer-select--link" to="/address">
              <el-icon><Location /></el-icon>
              地址信息
            </router-link>
          </div>
        </div>

        <div class="footer-help">
          <span>需要协助处理订单？</span>
          <router-link class="pill pill--ghost pill--sm" to="/orders">前往订单中心</router-link>
        </div>

        <div class="footer-bottom">
          <span class="footer-brand">
            <img class="logo-mark logo-mark--sm" src="/logo-192.png" alt="" />
            租租侠 © 2026
          </span>
          <span class="footer-legal">
            <router-link to="/help/terms">用户协议</router-link>
            <router-link to="/help/privacy">隐私说明</router-link>
          </span>
        </div>
      </div>
    </footer>

    <!-- ⑧ 更换头像：从账户菜单直接弹出，改完站内所有头像立即同步 -->
    <el-dialog v-model="avatarOpen" title="更换头像" width="420px" align-center>
      <AvatarUploader :size="104" vertical />
    </el-dialog>
  </el-container>
</template>

<style scoped>
.user-layout {
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  background: #fff;
}

.user-layout--messages {
  height: 100vh;
  height: 100dvh;
  min-height: 0;
  overflow: hidden;
}

.user-layout--messages .masthead {
  flex: none;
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
  width: 100%;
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
  /* 左侧留出 10px：放大镜与输入文字之间不能贴死 */
  padding: 0 8px 0 10px;
  border: 0;
  outline: none;
  background: transparent;
  font-family: var(--font-ui);
  font-size: 15px;
  color: var(--ink);
}

.search-input::placeholder {
  color: #737373;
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
  max-height: min(70vh, 520px);
  overflow-y: auto;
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

.suggest-item:hover,
.suggest-item.is-active {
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

.suggest-list--users {
  margin-bottom: 8px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--line);
}

.suggest-avatar {
  border-radius: 50% !important;
  object-fit: cover !important;
  padding: 0 !important;
}

.suggest-user-tag {
  flex: none;
  padding: 2px 9px;
  border-radius: 999px;
  background: var(--brand-soft);
  color: var(--brand);
  font-size: 11px;
  font-weight: 700;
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
  color: var(--brand);
  white-space: nowrap;
  text-underline-offset: 3px;
}

.action-text:hover {
  color: var(--brand-deep);
  text-decoration: underline;
}

/* 主行动：实心品牌色胶囊 */
.action-text--solid {
  display: inline-flex;
  align-items: center;
  height: 32px;
  padding: 0 15px;
  border-radius: var(--radius-pill);
  background: var(--brand);
  color: #fff;
  transition: background-color 0.16s ease;
}

.action-text--solid:hover {
  background: var(--brand-deep);
  color: #fff;
  text-decoration: none;
}

.action-divider {
  width: 1px;
  height: 18px;
  background: var(--line-strong);
}

.city-pill-wrap {
  display: inline-flex;
  min-width: 0;
}

.city-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  max-width: 156px;
  height: 32px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  background: var(--surface);
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
  text-decoration: none;
  cursor: pointer;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.city-pill-icon {
  flex: none;
}

.city-pill-text {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.city-tooltip-content {
  display: block;
  max-width: 280px;
  line-height: 1.5;
  white-space: normal;
  word-break: break-word;
}

.city-pill:hover {
  background: var(--brand-soft);
  color: var(--brand);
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
  background: var(--brand);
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

.sheet-city-wrap {
  display: block;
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

.sheet-city-icon {
  flex: none;
}

.sheet-city-text {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.sheet-account {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border-radius: 14px;
  background: var(--surface);
}

.sheet-account--btn {
  width: 100%;
  border: 0;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
}

.sheet-login-icon {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: var(--brand);
  color: #fff;
  flex: none;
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

.sheet-badge {
  margin-left: 8px;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 9px;
  background: var(--brand);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  line-height: 18px;
  text-align: center;
}

.sheet-chevron {
  flex: none;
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

/* 头像背景统一清爽白底，确保默认程序 Logo 与自定义头像边缘干净 */
.account-btn :deep(.el-avatar),
.sheet-account :deep(.el-avatar) {
  background: #fff;
  border: 1px solid var(--line);
  color: var(--brand);
  font-weight: 700;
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

.main--messages {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 30px var(--gutter) 18px;
  overflow: hidden;
}

.route-stage {
  width: 100%;
}

.route-stage--messages {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

/* ── 帮助引导条 ── */
.invite-strip {
  display: flex;
  align-items: center;
  gap: 16px;
  padding-block: 22px;
  border-top: 1px solid var(--line);
}

.invite-icon {
  display: grid;
  place-items: center;
  width: 42px;
  height: 42px;
  flex: none;
  border-radius: 50%;
  background: var(--brand-soft);
  color: var(--brand);
}

.invite-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.invite-title {
  margin: 0;
  font-size: 14.5px;
  font-weight: 700;
  color: var(--ink-strong);
  line-height: 1.4;
}

.invite-sub {
  margin: 0;
  font-size: 13px;
  color: var(--muted);
  line-height: 1.55;
}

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

.footer-select--link {
  transition: color 0.16s ease;
}

.footer-select--link:hover {
  color: var(--brand);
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
    gap: 14px;
  }

  .masthead-actions {
    gap: 10px;
  }

  /* 中屏收起次要文字与地址胶囊到菜单抽屉，同时露出菜单按钮并保留「我要出租」主入口 */
  .action-text:not(.action-text--solid),
  .action-divider,
  .city-pill-wrap,
  .city-pill {
    display: none;
  }

  .menu-btn {
    display: grid;
  }

  .catnav-row {
    gap: 20px;
  }
}

@media (max-width: 860px) {
  .action-text--solid {
    display: none;
  }

  .invite-strip {
    flex-wrap: wrap;
    gap: 12px 14px;
  }

  /* 参考站小屏把横向类目条收进菜单 */
  .catnav {
    display: none;
  }

  .sheet-logout {
    display: flex;
    align-items: center;
    width: 100%;
    padding: 13px 4px;
    border: 0;
    background: none;
    color: var(--brand);
    font: inherit;
    font-size: 14.5px;
    font-weight: 700;
    text-align: left;
    cursor: pointer;
  }

  .masthead-row {
    height: auto;
    padding-block: 12px;
    flex-wrap: wrap;
  }

  .main--messages {
    padding: 8px var(--gutter) 12px;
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
  .icon-btn--desktop {
    display: none;
  }

  .footer-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .footer-help {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
