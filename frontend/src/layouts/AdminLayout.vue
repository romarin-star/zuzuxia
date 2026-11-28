<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import '@/styles/admin-theme.css'
import '@/styles/admin-theme.css'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const menus = [
  { path: '/admin', label: '概览', icon: 'DataLine' },
  { path: '/admin/users', label: '用户管理', icon: 'User' },
  { path: '/admin/items', label: '物品管理', icon: 'Goods' },
  { path: '/admin/orders', label: '订单管理', icon: 'Tickets' },
  { path: '/admin/categories', label: '分类管理', icon: 'Menu' }
]

const activeMenu = computed(() => route.path)
const pageTitle = computed(() => {
  const hit = menus.find((m) => m.path === route.path)
  return hit ? hit.label : route.meta.title || '概览'
})

async function handleLogout() {
  try {
    await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
  } catch {
    return
  }
  userStore.logout()
  ElMessage.success('已退出登录')
  router.push('/login')
}
</script>

<template>
  <el-container class="admin-layout">
    <el-aside width="200px" class="aside">
      <div class="brand">
        <svg class="brand-mark" viewBox="0 0 40 40" aria-hidden="true">
          <path d="M30.5 12.4A12.6 12.6 0 0 0 8.4 18.6" fill="none" stroke="currentColor" stroke-width="5.4" stroke-linecap="round" />
          <path d="M9.5 27.6a12.6 12.6 0 0 0 22.1-6.2" fill="none" stroke="currentColor" stroke-width="5.4" stroke-linecap="round" />
          <circle cx="31.6" cy="17.4" r="2.9" fill="currentColor" />
        </svg>
        <span class="brand-text">租租侠<i>管理后台</i></span>
      </div>

      <el-menu :default-active="activeMenu" router class="aside-menu">
        <el-menu-item v-for="m in menus" :key="m.path" :index="m.path">
          <el-icon><component :is="m.icon" /></el-icon>
          <span>{{ m.label }}</span>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="header">
        <div class="header-left">
          <el-breadcrumb separator="/">
            <el-breadcrumb-item>管理后台</el-breadcrumb-item>
            <el-breadcrumb-item>{{ pageTitle }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        <div class="header-right">
          <span class="admin-name">{{ userStore.nickname }}</span>
          <router-link class="pill-link" to="/">
            <el-icon><Back /></el-icon>
            返回前台
          </router-link>
          <button type="button" class="pill-link pill-link--quiet" @click="handleLogout">退出</button>
        </div>
      </el-header>

      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.admin-layout {
  min-height: 100vh;
  background: var(--surface);
}

/* ── 侧栏 ── */
.aside {
  display: flex;
  flex-direction: column;
  background: var(--ink-strong);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 64px;
  padding: 0 20px;
  color: var(--brand);
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}

.brand-mark {
  width: 26px;
  height: 26px;
  flex: none;
}

.brand-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
  font-family: var(--font-display);
  font-size: 16px;
  font-weight: 900;
  letter-spacing: -0.04em;
  color: #fff;
  white-space: nowrap;
}

.brand-text i {
  font-family: var(--font-ui);
  font-size: 10.5px;
  font-style: normal;
  font-weight: 600;
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: rgba(255, 255, 255, 0.42);
}

.aside-menu {
  flex: 1;
  padding: 14px 10px;
  border-right: none;
  background: transparent;
}

.aside-menu :deep(.el-menu-item) {
  height: 42px;
  margin-bottom: 4px;
  padding-left: 12px !important;
  border-radius: 10px;
  color: rgba(255, 255, 255, 0.66);
  font-size: 13.5px;
  font-weight: 600;
}

.aside-menu :deep(.el-menu-item:hover) {
  background: rgba(255, 255, 255, 0.08);
  color: #fff;
}

.aside-menu :deep(.el-menu-item.is-active) {
  background: var(--brand);
  color: #fff;
}

.aside-menu :deep(.el-icon) {
  font-size: 17px;
}

/* ── 头部 ── */
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 64px;
  padding: 0 28px;
  background: #fff;
  border-bottom: 1px solid var(--line);
}

.header :deep(.el-breadcrumb) {
  font-size: 13px;
}

.header :deep(.el-breadcrumb__inner) {
  color: var(--subtle);
  font-weight: 500;
}

.header :deep(.el-breadcrumb__item:last-child .el-breadcrumb__inner) {
  color: var(--ink);
  font-weight: 700;
}

.header-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.admin-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
}

.pill-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 14px;
  border: 1.5px solid var(--ink);
  border-radius: var(--radius-pill);
  background: #fff;
  font-family: var(--font-ui);
  font-size: 12.5px;
  font-weight: 700;
  color: var(--ink);
  cursor: pointer;
  transition: background-color 0.16s ease, color 0.16s ease, border-color 0.16s ease;
}

.pill-link:hover {
  background: var(--ink-strong);
  border-color: var(--ink-strong);
  color: #fff;
}

.pill-link--quiet {
  border-color: transparent;
  color: var(--muted);
}

.pill-link--quiet:hover {
  background: var(--brand);
  border-color: var(--brand);
  color: #fff;
}

/* ── 内容区 ── */
.main {
  padding: 28px;
  background: var(--surface);
}

.main :deep(> *) {
  max-width: 1360px;
}
</style>
