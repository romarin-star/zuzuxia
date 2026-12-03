import { createRouter, createWebHistory } from 'vue-router'

/**
 * 路由表。
 *
 * 约定：
 *   - meta.requiresAuth : 需要登录（默认 true，登录页显式设为 false）
 *   - meta.role         : 需要的角色，如 'ADMIN'
 *
 * 课程演示业务页面，细粒度权限由后端再次校验。
 */
const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/Login.vue'),
    meta: { requiresAuth: false, title: '登录' }
  },
  {
    path: '/',
    component: () => import('@/layouts/UserLayout.vue'),
    children: [
      {
        path: '',
        name: 'home',
        component: () => import('@/views/user/Discovery.vue'),
        meta: { title: '物品大厅',requiresAuth:false }
      },
      {path:'items',component:()=>import('@/views/user/ItemList.vue'),meta:{title:'全部物品',requiresAuth:false}},
      {path:'items/mine',component:()=>import('@/views/user/ItemList.vue'),meta:{title:'我的发布'}},
      {path:'items/:id',component:()=>import('@/views/user/ItemDetail.vue'),meta:{title:'物品详情',requiresAuth:false}},
      {path:'favorites',component:()=>import('@/views/user/ItemList.vue'),meta:{title:'我的收藏'}},
      {path:'publish',component:()=>import('@/views/user/Publish.vue'),meta:{title:'发布闲置'}},
      {path:'orders',component:()=>import('@/views/user/OrderList.vue'),meta:{title:'订单中心'}},
      {path:'wallet',component:()=>import('@/views/user/Wallet.vue'),meta:{title:'我的钱包'}},
      {path:'profile',component:()=>import('@/views/user/Profile.vue'),meta:{title:'个人中心'}},
      {path:'credit/:id',component:()=>import('@/views/user/Credit.vue'),meta:{title:'信用档案'}},
      {path:'notifications',component:()=>import('@/views/user/Notifications.vue'),meta:{title:'站内通知'}}
    ]
  },
  {
    path: '/admin',
    component: () => import('@/layouts/AdminLayout.vue'),
    meta: { requiresAuth: true, role: 'ADMIN' },
    children: [
      {
        path: '',
        name: 'admin-home',
        component: () => import('@/views/admin/Management.vue'),
        meta: { title: '管理后台' }
      },
      ...['users','items','orders','categories'].map(path=>({path,component:()=>import('@/views/admin/Management.vue'),meta:{title:({users:'用户管理',items:'物品管理',orders:'订单管理',categories:'分类管理'})[path]}})),
      {path:'audits',component:()=>import('@/views/admin/Audits.vue'),meta:{title:'审核中心'}}
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('@/views/NotFound.vue'),
    meta: { requiresAuth: false, title: '页面不存在' }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

/**
 * 全局前置守卫。
 *
 * 只做"有没有 token / 角色够不够"的粗判，真正的权限校验以后端为准 ——
 * 前端守卫只是体验优化，绝不能当作安全边界。
 */
router.beforeEach((to) => {
  const token = localStorage.getItem('token')

  if (to.meta.requiresAuth !== false && !token) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }

  if (to.meta.role) {
    let role = null
    try {
      role = JSON.parse(localStorage.getItem('userInfo') || '{}').role
    } catch {
      role = null
    }
    if (role !== to.meta.role) {
      return { path: '/' }
    }
  }

  return true
})

router.afterEach((to) => {
  document.title = to.meta.title ? `${to.meta.title} - 租租侠` : '租租侠租赁平台'
})

export default router
