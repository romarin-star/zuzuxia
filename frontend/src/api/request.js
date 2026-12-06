import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '@/router'
import { backendDown } from '@/utils/backendHealth'
import { clearAuth, getAuthToken } from '@/utils/authStorage'

/**
 * 全局唯一的 axios 实例。
 *
 * 约定（详见设计文档 8.1 / 9.2）：
 *   - 所有请求走 /api 前缀，由 Vite proxy 转发到后端 :8080
 *   - 后端统一返回 { code, message, data }
 *   - 业务成功时，拦截器直接返回 data，业务代码拿到的就是数据本体
 *   - 业务失败时，拦截器统一弹错误提示并 reject，业务代码只需 try/catch
 */
const request = axios.create({
  baseURL: '/api',
  timeout: 15000
})

/* ---------------- 请求拦截器：统一带 token ---------------- */
request.interceptors.request.use(
  (config) => {
    const token = getAuthToken()
    if (token) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  },
  (error) => Promise.reject(error)
)

/* ---------------- 响应拦截器：统一判 code ---------------- */
request.interceptors.response.use(
  (response) => {
    const res = response.data

    // 后端未按约定返回（例如直接返回了文件流），原样透传
    if (res == null || typeof res.code === 'undefined') {
      return response.data
    }

    if (res.code === 200) {
      backendDown.value = false
      return res.data
    }

    if (res.code === 401) {
      handleUnauthorized()
      return Promise.reject(new Error(res.message || '登录已过期'))
    }

    if (res.code === 1009) {
      handleUnauthorized(res.message || '账号已被封禁，已自动退出登录')
      return Promise.reject(new Error(res.message || '账号已被封禁'))
    }

    // 其他业务错误：后端返回的 message 就是给用户看的中文提示
    if (!response.config.silent) ElMessage.error(res.message || '操作失败')
    return Promise.reject(new Error(res.message || '操作失败'))
  },
  (error) => {
    if (error.response?.status === 401) {
      handleUnauthorized()
      return Promise.reject(error)
    }

    const msg = describeNetworkError(error)
    if (!error.response || [502, 503, 504].includes(error.response.status)) backendDown.value = true
    if (!error.config?.silent) ElMessage.error(msg)
    return Promise.reject(error)
  }
)


/** 把 axios 的英文报错换成友好的中文提示 */
function describeNetworkError(error) {
  const status = error.response?.status
  if (error.code === 'ECONNABORTED') return '请求超时，请检查网络或稍后重试'
  if (!error.response) return '暂时无法连接服务器，请检查网络或服务状态后重试'
  if (status === 502 || status === 503 || status === 504) {
    return '服务正在维护或重启中，请稍后刷新页面'
  }
  if (status === 500) return '服务器开小差了，请稍后重试'
  if (status === 404) return '请求的资源不存在，请刷新页面后重试'
  return error.message || '网络异常，请稍后重试'
}

let redirecting = false
let redirectingTimer = null

/** 401 / 账号封禁统一处理：清登录态（含 Pinia 内存态）并弹出登录弹窗，同时防止并发请求重复弹窗 */
export function handleUnauthorized(message = '登录已过期，请重新登录') {
  if (redirecting) return
  redirecting = true
  clearTimeout(redirectingTimer)

  clearAuth()
  ElMessage.error(message)

  const current = router.currentRoute.value
  const onLoginPage = current.path === '/login'
  const needsRedirect = current.meta?.requiresAuth !== false
  const redirectTarget = needsRedirect ? current.fullPath : ''

  Promise.all([
    import('@/stores/user').then(({ useUserStore }) => useUserStore().logout()),
    onLoginPage
      ? Promise.resolve()
      : router.replace({
          path: '/login',
          query: {
            reason: message,
            ...(redirectTarget ? { redirect: redirectTarget } : {})
          }
        })
  ])
    .catch(() => {})
    .finally(() => {
      redirectingTimer = setTimeout(() => {
        redirecting = false
      }, 800)
    })
}

export default request
