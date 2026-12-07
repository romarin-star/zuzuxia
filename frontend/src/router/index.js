import { createRouter, createWebHistory } from 'vue-router'
import { getAuthToken, getAuthUserInfo } from '@/utils/authStorage'

/**
 * 路由表。
 *
 * 约定：
 *   - meta.requiresAuth : 需要登录（默认 true，公开页显式设为 false）
 *   - meta.role         : 需要的角色，如 'ADMIN'
 *   - meta.authTip      : 未登录拦截时在登录弹窗中展示的提示文案
 *
 * 课程演示业务页面，细粒度权限由后端再次校验。
 */
const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/Login.vue'),
    meta: { requiresAuth: false, title: '登录 / 注册' }
  },
  {
    path: '/register',
    redirect: { path: '/login', query: { mode: 'register' } }
  },
  {
    path: '/',
    component: () => import('@/layouts/UserLayout.vue'),
    children: [
      {
        path: '',
        name: 'home',
        component: () => import('@/views/user/Discovery.vue'),
        meta: { title: '物品大厅', requiresAuth: false }
      },
      {path:'address',component:()=>import('@/views/user/Address.vue'),meta:{title:'地址信息',authTip:'请先登录后管理地址信息'}},
      {path:'address/new',component:()=>import('@/views/user/AddressEdit.vue'),meta:{title:'添加地址',authTip:'请先登录后添加地址'}},
      {path:'address/:id/edit',component:()=>import('@/views/user/AddressEdit.vue'),meta:{title:'修改地址',authTip:'请先登录后修改地址'}},
      {path:'location',redirect:'/address'},
      {path:'items',component:()=>import('@/views/user/ItemList.vue'),meta:{title:'全部物品',requiresAuth:false}},
      {path:'popular',name:'popular',component:()=>import('@/views/user/Popular.vue'),meta:{title:'大家都在看',requiresAuth:false}},
      {path:'items/mine',component:()=>import('@/views/user/ItemList.vue'),meta:{title:'我的发布',authTip:'请先登录后查看我的发布'}},
      {path:'items/:id',component:()=>import('@/views/user/ItemDetail.vue'),meta:{title:'物品详情',requiresAuth:false}},
      {path:'favorites',component:()=>import('@/views/user/ItemList.vue'),meta:{title:'我的收藏',authTip:'请先登录后查看收藏列表'}},
      {path:'follows',component:()=>import('@/views/user/Following.vue'),meta:{title:'我的关注',authTip:'请先登录后查看关注列表'}},
      {path:'publish',component:()=>import('@/views/user/Publish.vue'),meta:{title:'发布闲置',authTip:'请先登录后发布闲置'}},
      {path:'orders',component:()=>import('@/views/user/OrderList.vue'),meta:{title:'订单中心',authTip:'请先登录后查看订单中心'}},
      {path:'orders/:id',component:()=>import('@/views/user/OrderDetail.vue'),meta:{title:'订单详情',authTip:'请先登录后查看订单详情'}},
      {path:'messages',component:()=>import('@/views/user/Messages.vue'),meta:{title:'消息',authTip:'请先登录后查看消息'}},
      {path:'wallet',component:()=>import('@/views/user/Wallet.vue'),meta:{title:'我的钱包',authTip:'请先登录后查看我的钱包'}},
      {path:'profile',component:()=>import('@/views/user/Profile.vue'),meta:{title:'个人中心',authTip:'请先登录后查看个人中心'}},
      {path:'credit/:id',component:()=>import('@/views/user/Credit.vue'),meta:{title:'用户主页',authTip:'请先登录后查看用户主页'}},
      {path:'notifications',component:()=>import('@/views/user/Notifications.vue'),meta:{title:'站内通知',authTip:'请先登录后查看站内通知'}},
      {path:'help',redirect:'/help/about',meta:{requiresAuth:false}},
      {path:'help/:topic',name:'help',component:()=>import('@/views/user/HelpCenter.vue'),meta:{title:'帮助中心',requiresAuth:false}}
    ]
  },
  {
    path: '/admin',
    component: () => import('@/layouts/AdminLayout.vue'),
    meta: { requiresAuth: true, role: 'ADMIN', authTip: '请先登录管理员账号' },
    children: [
      {
        path: '',
        name: 'admin-home',
        component: () => import('@/views/admin/Management.vue'),
        meta: { title: '管理后台' }
      },
      ...['users', 'items', 'orders', 'categories'].map(path => ({ path, component: () => import('@/views/admin/Management.vue'), meta: { title: ({ users: '用户管理', items: '物品管理', orders: '订单管理', categories: '分类管理' })[path] } })),
      { path: 'audits', component: () => import('@/views/admin/Audits.vue'), meta: { title: '审核中心' } },
      { path: 'disputes', component: () => import('@/views/admin/Disputes.vue'), meta: { title: '争议仲裁' } }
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
 * 未登录访问需要鉴权的页面时，弹出登录弹窗并提示登录，登录成功后自动前往目标页；
 * 真正的权限校验以后端为准。
 */
router.beforeEach((to, from) => {
  const token = getAuthToken()

  if (to.path === '/login' && token) {
    const raw = typeof to.query.redirect === 'string' ? to.query.redirect : ''
    const target = raw.startsWith('/') && !raw.startsWith('//') ? raw : '/'
    return { path: target.split('?')[0], query: Object.fromEntries(new URLSearchParams(target.split('?')[1] || '')), replace: true }
  }

  if (to.meta.requiresAuth !== false && !token) {
    const reason = to.meta.authTip || (to.meta.title ? `请先登录后查看${to.meta.title}` : '请先登录后继续操作')
    return {
      path: '/login',
      query: { reason, redirect: to.fullPath }
    }
  }

  if (to.meta.role) {
    const role = getAuthUserInfo()?.role || null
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
