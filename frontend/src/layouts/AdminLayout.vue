<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import request from '@/api/request'
import { createStream } from '@/api/stream'
import { avatarUrl } from '@/utils/constants'
import '@/styles/admin-theme.css'

const COLLAPSE_STORAGE_KEY = 'zuzuxia_admin_aside_collapsed'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const drawerOpen = ref(false)
const collapsed = ref(
  typeof localStorage !== 'undefined' && localStorage.getItem(COLLAPSE_STORAGE_KEY) === '1'
)
const badges = ref({ audits: 0, disputed: 0 })

const navGroups = [
  {
    key: 'workspace',
    title: '工作台',
    icon: 'Odometer',
    items: [{ path: '/admin', label: '数据概览', icon: 'DataLine' }]
  },
  {
    key: 'risk',
    title: '审核风控',
    icon: 'Stamp',
    items: [
      { path: '/admin/audits', label: '审核中心', icon: 'Checked', badgeKey: 'audits', badgeTone: 'danger' },
      { path: '/admin/disputes', label: '争议仲裁', icon: 'Warning', badgeKey: 'disputed', badgeTone: 'warning' }
    ]
  },
  {
    key: 'ops',
    title: '业务运营',
    icon: 'Briefcase',
    items: [
      { path: '/admin/orders', label: '订单管理', icon: 'Tickets' },
      { path: '/admin/items', label: '物品管理', icon: 'Goods' },
      { path: '/admin/users', label: '用户管理', icon: 'User' }
    ]
  },
  {
    key: 'system',
    title: '系统配置',
    icon: 'Setting',
    items: [{ path: '/admin/categories', label: '分类管理', icon: 'Grid' }]
  }
]

const flatMenus = navGroups.flatMap((g) => g.items)
const activeMenu = computed(() => route.path)

function findGroupKeyByPath(path) {
  const hit = navGroups.find((g) => g.items.some((m) => m.path === path))
  return hit ? hit.key : navGroups[0].key
}

/** 独立可展开/收起的手风琴分组集合（支持同时展开多个分组，默认全部展开） */
const openGroups = ref(new Set(navGroups.map((g) => g.key)))

function isGroupOpen(groupKey) {
  return openGroups.value.has(groupKey)
}

const pageTitle = computed(() => {
  const hit = flatMenus.find((m) => m.path === route.path)
  return hit ? hit.label : route.meta.title || '数据概览'
})

const pageGroupTitle = computed(() => {
  const hit = navGroups.find((g) => g.items.some((m) => m.path === route.path))
  return hit ? hit.title : '管理后台'
})

function onAvatarError(e) {
  const img = e?.target
  if (img && !img.dataset.fallbackApplied) {
    img.dataset.fallbackApplied = '1'
    img.src = avatarUrl('')
  }
}

const todayLabel = computed(() => {
  const now = new Date()
  const week = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][now.getDay()]
  return `${now.getMonth() + 1} 月 ${now.getDate()} 日 · ${week}`
})

function groupBadgeTotal(group) {
  return group.items.reduce((sum, m) => sum + (m.badgeKey ? Number(badges.value[m.badgeKey] || 0) : 0), 0)
}

function groupHasActive(group) {
  return group.items.some((m) => m.path === activeMenu.value)
}

function toggleGroup(groupKey) {
  const next = new Set(openGroups.value)
  if (next.has(groupKey)) next.delete(groupKey)
  else next.add(groupKey)
  openGroups.value = next
  scheduleSliderSync(true)
}

function toggleCollapse() {
  collapsed.value = !collapsed.value
  try {
    localStorage.setItem(COLLAPSE_STORAGE_KEY, collapsed.value ? '1' : '0')
  } catch {}
  scheduleSliderSync(true)
}

/* ── 滑动式选中指示器测量与跟随 ── */
const navRef = ref(null)
const itemEls = new Map()
const groupHeaderEls = new Map()
const slider = reactive({
  top: 0,
  height: 40,
  visible: false,
  ready: false
})

let sliderTimerA = null
let sliderTimerB = null

function setItemRef(path, el) {
  const dom = el?.$el || el
  if (dom) itemEls.set(path, dom)
  else itemEls.delete(path)
}

function setGroupHeaderRef(key, el) {
  if (el) groupHeaderEls.set(key, el)
  else groupHeaderEls.delete(key)
}

function measureOffsetWithinNav(targetEl, navEl) {
  if (!targetEl || !navEl) return null
  const navRect = navEl.getBoundingClientRect()
  const targetRect = targetEl.getBoundingClientRect()
  if (targetRect.height <= 0) return null
  return {
    top: targetRect.top - navRect.top + navEl.scrollTop,
    height: targetRect.height
  }
}

function updateSlider() {
  const navEl = navRef.value
  if (!navEl) return

  let targetEl = null
  if (collapsed.value) {
    targetEl = itemEls.get(activeMenu.value)
  } else {
    const activeGroupKey = findGroupKeyByPath(activeMenu.value)
    if (isGroupOpen(activeGroupKey)) {
      targetEl = itemEls.get(activeMenu.value)
    } else {
      // 当激活菜单所在分组被手动收起时，指示器平滑停靠到该分组标题上
      targetEl = groupHeaderEls.get(activeGroupKey)
    }
  }

  const pos = measureOffsetWithinNav(targetEl, navEl)
  if (!pos) {
    slider.visible = false
    return
  }
  slider.top = Math.round(pos.top)
  slider.height = Math.round(pos.height)
  slider.visible = true
}

function scheduleSliderSync(withFollowUp = false) {
  clearTimeout(sliderTimerA)
  clearTimeout(sliderTimerB)
  nextTick(() => {
    updateSlider()
    if (withFollowUp) {
      // 跟随手风琴与侧栏宽度的 CSS 过渡同步更新最终坐标
      sliderTimerA = setTimeout(updateSlider, 150)
      sliderTimerB = setTimeout(updateSlider, 310)
    }
  })
}

async function loadBadges() {
  try {
    const [itemsRes, realRes, dispRes] = await Promise.all([
      request.get('/admin/item-audits', { params: { status: 'PENDING_REVIEW', page: 1, size: 1 }, silent: true }),
      request.get('/admin/realnames', { params: { status: 'PENDING', page: 1, size: 1 }, silent: true }),
      request.get('/admin/orders', { params: { status: 'DISPUTED', page: 1, size: 1 }, silent: true })
    ])
    badges.value = {
      audits: (itemsRes?.total || 0) + (realRes?.total || 0),
      disputed: dispRes?.total || 0
    }
  } catch {}
}

watch(
  () => route.path,
  (nextPath) => {
    drawerOpen.value = false
    const targetGroup = findGroupKeyByPath(nextPath)
    let groupOpened = false
    if (!isGroupOpen(targetGroup)) {
      const next = new Set(openGroups.value)
      next.add(targetGroup)
      openGroups.value = next
      groupOpened = true
    }
    scheduleSliderSync(groupOpened)
    loadBadges()
  }
)

let adminStream = null
let resizeObs = null

onMounted(() => {
  loadBadges()
  window.addEventListener('zuzuxia:admin-badge-refresh', loadBadges)
  window.addEventListener('resize', updateSlider)

  nextTick(() => {
    updateSlider()
    requestAnimationFrame(() => {
      slider.ready = true
    })
  })

  if (typeof ResizeObserver !== 'undefined' && navRef.value) {
    resizeObs = new ResizeObserver(() => updateSlider())
    resizeObs.observe(navRef.value)
  }

  adminStream = createStream({
    onEvent(name, data) {
      if (name === 'item_audit' || name === 'notification') {
        loadBadges()
        window.dispatchEvent(new CustomEvent('zuzuxia:admin-audit-updated', { detail: data }))
      }
    },
    onReconnect() {
      loadBadges()
      window.dispatchEvent(new CustomEvent('zuzuxia:admin-reconnected'))
    }
  })
})

onBeforeUnmount(() => {
  clearTimeout(sliderTimerA)
  clearTimeout(sliderTimerB)
  if (resizeObs) {
    resizeObs.disconnect()
    resizeObs = null
  }
  if (adminStream) {
    adminStream.close()
    adminStream = null
  }
  window.removeEventListener('zuzuxia:admin-badge-refresh', loadBadges)
  window.removeEventListener('resize', updateSlider)
})

async function handleLogout() {
  try {
    await ElMessageBox.confirm('确定要退出管理后台吗？', '退出登录', { type: 'warning' })
  } catch {
    return
  }
  userStore.logout()
  ElMessage.success('已退出登录')
  router.push('/')
}
</script>

<template>
  <div class="admin-layout">
    <div v-if="drawerOpen" class="aside-mask" @click="drawerOpen = false" />

    <aside class="aside" :class="{ 'is-open': drawerOpen, 'is-collapsed': collapsed }">
      <!-- 顶栏品牌 -->
      <div class="brand-bar">
        <router-link class="brand" to="/admin">
          <span class="brand-logo-wrap">
            <img class="brand-mark" src="/logo-192.png" alt="" />
          </span>
          <span class="brand-text">
            <strong>租租侠</strong>
          </span>
          <span class="brand-tag">后台</span>
        </router-link>
      </div>

      <!-- 导航区：滑动式选中指示器 + 手风琴分组菜单 -->
      <nav ref="navRef" class="aside-nav" aria-label="后台导航">
        <!-- 滑动式选中高亮指示器 -->
        <div
          class="nav-active-slider"
          :class="{ 'is-visible': slider.visible, 'is-animated': slider.ready }"
          :style="{
            transform: `translate3d(0, ${slider.top}px, 0)`,
            height: `${slider.height}px`
          }"
          aria-hidden="true"
        >
          <span class="nav-active-bar" />
        </div>

        <!-- 展开态：手风琴分组菜单 -->
        <template v-if="!collapsed">
          <div
            v-for="group in navGroups"
            :key="group.key"
            class="acc-group"
            :class="{
              'is-open': isGroupOpen(group.key),
              'has-active': groupHasActive(group)
            }"
          >
            <button
              :ref="(el) => setGroupHeaderRef(group.key, el)"
              type="button"
              class="acc-trigger"
              :aria-expanded="isGroupOpen(group.key)"
              @click="toggleGroup(group.key)"
            >
              <span class="acc-trigger-icon">
                <el-icon :size="15"><component :is="group.icon" /></el-icon>
              </span>
              <span class="acc-trigger-title">{{ group.title }}</span>
              <span
                v-if="!isGroupOpen(group.key) && groupBadgeTotal(group) > 0"
                class="nav-badge nav-badge--danger nav-badge--mini"
              >{{ groupBadgeTotal(group) > 99 ? '99+' : groupBadgeTotal(group) }}</span>
              <span class="acc-chevron" aria-hidden="true">
                <el-icon :size="13"><ArrowDown /></el-icon>
              </span>
            </button>

            <div class="acc-panel">
              <div class="acc-panel-inner">
                <router-link
                  v-for="m in group.items"
                  :key="m.path"
                  :ref="(el) => setItemRef(m.path, el)"
                  :to="m.path"
                  class="nav-item"
                  :class="{ 'is-active': activeMenu === m.path }"
                >
                  <span class="nav-item-icon">
                    <el-icon :size="17"><component :is="m.icon" /></el-icon>
                  </span>
                  <span class="nav-item-label">{{ m.label }}</span>
                  <span
                    v-if="m.badgeKey && badges[m.badgeKey] > 0"
                    class="nav-badge"
                    :class="`nav-badge--${m.badgeTone}`"
                  >{{ badges[m.badgeKey] > 99 ? '99+' : badges[m.badgeKey] }}</span>
                </router-link>
              </div>
            </div>
          </div>
        </template>

        <!-- 收起态：精简图标轨道（保留滑动指示器与悬浮提示） -->
        <template v-else>
          <div
            v-for="(group, idx) in navGroups"
            :key="'mini-' + group.key"
            class="mini-group"
            :class="{ 'has-divider': idx > 0 }"
          >
            <el-tooltip
              v-for="m in group.items"
              :key="m.path"
              :content="`${group.title} · ${m.label}`"
              placement="right"
              :show-after="120"
            >
              <router-link
                :ref="(el) => setItemRef(m.path, el)"
                :to="m.path"
                class="nav-item nav-item--mini"
                :class="{ 'is-active': activeMenu === m.path }"
                :aria-label="m.label"
              >
                <span class="nav-item-icon">
                  <el-icon :size="19"><component :is="m.icon" /></el-icon>
                </span>
                <span
                  v-if="m.badgeKey && badges[m.badgeKey] > 0"
                  class="mini-dot"
                  :class="`mini-dot--${m.badgeTone}`"
                />
              </router-link>
            </el-tooltip>
          </div>
        </template>
      </nav>

      <!-- 侧栏底部 -->
      <div class="aside-footer">
        <div class="aside-profile" :title="userStore.nickname || '平台管理员'">
          <img
            class="aside-avatar"
            :src="avatarUrl(userStore.userInfo?.avatar)"
            :alt="userStore.nickname || '平台管理员'"
            @error="onAvatarError"
          />
          <div v-if="!collapsed" class="aside-profile-meta">
            <strong>{{ userStore.nickname || '平台管理员' }}</strong>
            <span>超级管理员</span>
          </div>
        </div>
        <el-tooltip content="返回前台大厅" placement="right" :disabled="!collapsed">
          <router-link class="aside-storefront" to="/">
            <el-icon :size="14"><Back /></el-icon>
            <span v-if="!collapsed">返回前台大厅</span>
          </router-link>
        </el-tooltip>
      </div>
    </aside>

    <div class="admin-body">
      <header class="header">
        <div class="header-left">
          <button type="button" class="aside-toggle" aria-label="展开管理菜单" @click="drawerOpen = !drawerOpen">
            <el-icon :size="18"><Menu /></el-icon>
          </button>
          <button
            type="button"
            class="desktop-collapse-btn"
            :aria-label="collapsed ? '展开侧边栏' : '收起侧边栏'"
            :title="collapsed ? '展开侧边栏' : '收起侧边栏'"
            @click="toggleCollapse"
          >
            <el-icon :size="16"><component :is="collapsed ? 'Expand' : 'Fold'" /></el-icon>
          </button>
          <div class="crumb-bar">
            <span class="crumb-root">{{ pageGroupTitle }}</span>
            <span class="crumb-sep">/</span>
            <strong class="crumb-current">{{ pageTitle }}</strong>
          </div>
          <span class="header-date">{{ todayLabel }}</span>
        </div>

        <div class="header-right">
          <router-link v-if="badges.disputed > 0" class="pending-alert-pill" to="/admin/disputes">
            <span class="pulse-dot" />
            <span>{{ badges.disputed }} 笔待仲裁</span>
          </router-link>
          <router-link v-if="badges.audits > 0" class="pending-alert-pill" to="/admin/audits">
            <span class="pulse-dot" />
            <span>{{ badges.audits }} 项待审核</span>
          </router-link>
          <router-link class="header-btn" to="/">
            <el-icon :size="14"><House /></el-icon>
            <span>前台</span>
          </router-link>
          <button type="button" class="header-btn header-btn--logout" @click="handleLogout">
            <el-icon :size="14"><SwitchButton /></el-icon>
            <span>退出</span>
          </button>
        </div>
      </header>

      <main class="main">
        <div class="main-inner">
          <router-view v-slot="{ Component, route: currentRoute }">
            <Transition name="page-fade" mode="out-in">
              <div :key="currentRoute.path" class="admin-route-stage">
                <component :is="Component" />
              </div>
            </Transition>
          </router-view>
        </div>
      </main>
    </div>
  </div>
</template>

<style scoped>
.admin-layout {
  display: flex;
  min-height: 100vh;
  background: var(--adm-canvas);
}

/* ── 侧边栏（纯白轻盈风格 + 平滑宽度收起） ── */
.aside {
  position: sticky;
  top: 0;
  height: 100vh;
  width: 244px;
  flex: none;
  display: flex;
  flex-direction: column;
  background: #ffffff;
  border-right: 1px solid var(--line);
  z-index: 30;
  transition: width 0.28s cubic-bezier(0.22, 1, 0.36, 1);
}

.aside.is-collapsed {
  width: 74px;
}

.brand-bar {
  position: relative;
  display: flex;
  align-items: center;
  height: 64px;
  padding: 0 14px 0 18px;
  border-bottom: 1px solid var(--line);
}

.aside.is-collapsed .brand-bar {
  justify-content: center;
  padding: 0 10px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 1;
  min-width: 0;
  text-decoration: none;
}

.aside.is-collapsed .brand {
  justify-content: center;
  flex: none;
}

.brand-logo-wrap {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: var(--brand-soft);
  display: grid;
  place-items: center;
  flex: none;
}

.brand-mark {
  width: 22px;
  height: 22px;
  display: block;
}

.brand-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  white-space: nowrap;
  overflow: hidden;
}

.aside.is-collapsed .brand-text,
.aside.is-collapsed .brand-tag {
  display: none;
}

.brand-text strong {
  font-family: var(--font-display);
  font-size: 17px;
  font-weight: 900;
  letter-spacing: -0.03em;
  color: var(--ink-strong);
  line-height: 1.2;
}

.brand-tag {
  margin-left: 4px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--surface);
  color: var(--muted);
  font-size: 11px;
  font-weight: 700;
  flex: none;
}

/* ── 导航容器与滑动式选中指示器 ── */
.aside-nav {
  position: relative;
  flex: 1;
  overflow-y: auto;
  overflow-x: hidden;
  padding: 14px 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  scrollbar-width: none;
}

.aside-nav::-webkit-scrollbar {
  display: none;
}

.nav-active-slider {
  position: absolute;
  top: 0;
  left: 10px;
  right: 10px;
  border-radius: 12px;
  background: var(--brand-soft);
  box-shadow: inset 0 0 0 1px rgba(254, 18, 81, 0.14);
  pointer-events: none;
  z-index: 0;
  opacity: 0;
  will-change: transform, height;
}

.nav-active-slider.is-visible {
  opacity: 1;
}

.nav-active-slider.is-animated {
  transition:
    transform 0.34s cubic-bezier(0.22, 1, 0.36, 1),
    height 0.26s cubic-bezier(0.22, 1, 0.36, 1),
    opacity 0.2s ease;
}

.nav-active-bar {
  position: absolute;
  left: 0;
  top: 50%;
  transform: translateY(-50%);
  width: 3.5px;
  height: 20px;
  border-radius: 0 999px 999px 0;
  background: var(--brand);
}

.aside.is-collapsed .nav-active-slider {
  left: 13px;
  right: 13px;
}

.aside.is-collapsed .nav-active-bar {
  height: 18px;
}

/* ── 手风琴分组 ── */
.acc-group {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
}

.acc-trigger {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 9px;
  width: 100%;
  height: 38px;
  padding: 0 12px;
  border: 0;
  border-radius: 11px;
  background: transparent;
  color: #7c7c85;
  font: inherit;
  font-size: 12.5px;
  font-weight: 700;
  letter-spacing: 0.02em;
  cursor: pointer;
  transition: color 0.16s ease, background-color 0.16s ease;
}

.acc-trigger:hover {
  background: rgba(0, 0, 0, 0.032);
  color: var(--ink-strong);
}

.acc-group.has-active:not(.is-open) .acc-trigger {
  color: var(--brand);
}

.acc-group.has-active:not(.is-open) .acc-trigger:hover {
  background: transparent;
}

.acc-trigger-icon {
  display: grid;
  place-items: center;
  flex: none;
  color: currentColor;
  opacity: 0.85;
}

.acc-trigger-title {
  flex: 1;
  text-align: left;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.acc-chevron {
  display: grid;
  place-items: center;
  flex: none;
  color: #a1a1aa;
  transition: transform 0.28s cubic-bezier(0.22, 1, 0.36, 1), color 0.16s ease;
}

.acc-group.is-open .acc-chevron {
  transform: rotate(180deg);
  color: var(--ink);
}

/* CSS Grid 手风琴丝滑展开/收起 */
.acc-panel {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition:
    grid-template-rows 0.28s cubic-bezier(0.22, 1, 0.36, 1),
    opacity 0.22s ease;
}

.acc-group.is-open .acc-panel {
  grid-template-rows: 1fr;
  opacity: 1;
}

.acc-panel-inner {
  overflow: hidden;
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding-top: 3px;
  padding-bottom: 4px;
}

/* ── 导航菜单项 ── */
.nav-item {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 10px;
  height: 40px;
  padding: 0 12px 0 22px;
  border-radius: 12px;
  color: var(--muted);
  font-size: 13.5px;
  font-weight: 600;
  text-decoration: none;
  transition: background-color 0.15s ease, color 0.18s ease;
}

.nav-item:hover:not(.is-active) {
  background: rgba(0, 0, 0, 0.035);
  color: var(--ink-strong);
}

.nav-item.is-active {
  background: transparent;
  color: var(--brand);
  font-weight: 700;
}

.nav-item-icon {
  display: grid;
  place-items: center;
  color: #8a8a93;
  flex: none;
  transition: color 0.18s ease, transform 0.18s ease;
}

.nav-item:hover .nav-item-icon {
  color: var(--ink-strong);
}

.nav-item.is-active .nav-item-icon {
  color: var(--brand);
  transform: scale(1.06);
}

.nav-item-label {
  flex: 1;
  min-width: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.nav-badge {
  min-width: 20px;
  height: 20px;
  padding: 0 6px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 800;
  line-height: 20px;
  text-align: center;
  font-variant-numeric: tabular-nums;
}

.nav-badge--mini {
  min-width: 18px;
  height: 18px;
  line-height: 18px;
  font-size: 10.5px;
  padding: 0 5px;
}

.nav-badge--danger {
  background: var(--brand);
  color: #fff;
}

.nav-badge--warning {
  background: #fff0f4;
  color: var(--brand);
  box-shadow: inset 0 0 0 1px rgba(254, 18, 81, 0.24);
}

.nav-item.is-active .nav-badge--warning {
  background: var(--brand);
  color: #fff;
  box-shadow: none;
}

/* ── 收起态图标轨道 ── */
.mini-group {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.mini-group.has-divider {
  padding-top: 8px;
  margin-top: 4px;
  border-top: 1px solid var(--line);
}

.nav-item--mini {
  width: 46px;
  height: 44px;
  padding: 0;
  justify-content: center;
}

.mini-dot {
  position: absolute;
  top: 8px;
  right: 8px;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  box-shadow: 0 0 0 2px #fff;
}

.mini-dot--danger {
  background: var(--brand);
}

.mini-dot--warning {
  background: #ff5c8a;
}

/* ── 侧栏底部 ── */
.aside-footer {
  padding: 12px 10px;
  border-top: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.aside-profile {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 12px;
  background: var(--surface);
}

.aside.is-collapsed .aside-profile {
  justify-content: center;
  padding: 6px;
  background: transparent;
}

.aside-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  object-fit: cover;
  background: #fff;
  border: 1.5px solid #fda4bd;
  display: block;
  flex: none;
}

.aside-profile-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.aside-profile-meta strong {
  font-size: 13px;
  font-weight: 700;
  color: var(--ink-strong);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.aside-profile-meta span {
  font-size: 11px;
  color: var(--subtle);
}

.aside-storefront {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 36px;
  border-radius: 999px;
  border: 1px solid var(--line-strong);
  background: #fff;
  color: var(--ink);
  font-size: 12.5px;
  font-weight: 700;
  text-decoration: none;
  transition: all 0.15s ease;
}

.aside.is-collapsed .aside-storefront {
  width: 40px;
  height: 40px;
  margin: 0 auto;
  padding: 0;
}

.aside-storefront:hover {
  background: var(--ink-strong);
  border-color: var(--ink-strong);
  color: #fff;
}

/* ── 右侧主体 ── */
.admin-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.header {
  position: sticky;
  top: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  height: 64px;
  padding: 0 28px;
  background: rgba(255, 255, 255, 0.86);
  backdrop-filter: blur(12px);
  border-bottom: 1px solid var(--line);
}

.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.aside-toggle {
  display: none;
  place-items: center;
  width: 34px;
  height: 34px;
  border: 1px solid var(--line-strong);
  border-radius: 9px;
  background: #fff;
  color: var(--ink);
  cursor: pointer;
}

.desktop-collapse-btn {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border: 1px solid var(--line-strong);
  border-radius: 10px;
  background: #fff;
  color: var(--muted);
  cursor: pointer;
  transition: all 0.15s ease;
}

.desktop-collapse-btn:hover {
  background: var(--brand-soft);
  border-color: rgba(254, 18, 81, 0.3);
  color: var(--brand);
}

.crumb-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
}

.crumb-root {
  color: var(--subtle);
  font-weight: 500;
}

.crumb-sep {
  color: #cbd2df;
}

.crumb-current {
  color: var(--ink);
  font-weight: 700;
}

.header-date {
  padding: 3px 10px;
  border-radius: 999px;
  background: var(--surface);
  color: var(--muted);
  font-size: 12px;
  font-weight: 600;
}

.header-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.pending-alert-pill {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 32px;
  padding: 0 12px;
  border-radius: 999px;
  background: var(--brand-soft);
  border: 1px solid rgba(254, 18, 81, 0.22);
  color: var(--brand-deep);
  font-size: 12.5px;
  font-weight: 700;
  text-decoration: none;
  transition: all 0.15s ease;
}

.pending-alert-pill:hover {
  background: #ffe3ec;
}

.pulse-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--brand);
  box-shadow: 0 0 0 3px rgba(254, 18, 81, 0.22);
}

.header-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 34px;
  padding: 0 14px;
  border-radius: 999px;
  border: 1px solid var(--line-strong);
  background: #fff;
  color: var(--ink);
  font-family: inherit;
  font-size: 12.5px;
  font-weight: 700;
  text-decoration: none;
  cursor: pointer;
  transition: all 0.15s ease;
}

.header-btn:hover {
  background: var(--ink-strong);
  border-color: var(--ink-strong);
  color: #fff;
}

.header-btn--logout {
  color: var(--muted);
}

.header-btn--logout:hover {
  background: #fef2f2;
  border-color: #fecaca;
  color: #dc2626;
}

/* ── 主内容区 ── */
.main {
  flex: 1;
  padding: 26px 28px 40px;
  min-width: 0;
}

.main-inner {
  max-width: 1380px;
  margin: 0 auto;
}

.aside-mask {
  display: none;
}

@media (max-width: 900px) {
  .aside-toggle {
    display: grid;
  }
  .desktop-collapse-btn {
    display: none;
  }
  .aside,
  .aside.is-collapsed {
    position: fixed;
    inset: 0 auto 0 0;
    z-index: 40;
    width: 244px;
    transform: translateX(-100%);
    transition: transform 0.22s ease;
  }
  .aside.is-open {
    transform: none;
  }
  .aside-mask {
    display: block;
    position: fixed;
    inset: 0;
    z-index: 35;
    background: rgba(15, 19, 28, 0.45);
    backdrop-filter: blur(2px);
  }
  .header {
    padding: 0 16px;
  }
  .header-date {
    display: none;
  }
  .main {
    padding: 18px 16px 32px;
  }
}
</style>
