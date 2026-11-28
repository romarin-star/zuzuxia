import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '@/router'
import { backendDown } from '@/utils/backendHealth'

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
    const token = localStorage.getItem('token')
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


/** 把 axios 的英文报错换成能直接照做的中文提示 */
function describeNetworkError(error) {
  const status = error.response?.status
  if (error.code === 'ECONNABORTED') return '请求超时：后端响应太慢，确认服务没卡住'
  if (!error.response) return '连不上后端服务：先启动后端（双击「启动租租侠.bat」），再刷新页面'
  if (status === 502 || status === 503 || status === 504) {
    return `${status}：后端没在运行或正在重启。启动后端后刷新本页`
  }
  if (status === 500) return '后端内部报错（500），请看后端日志里的具体异常'
  if (status === 404) return '接口不存在（404）：前端与后端版本可能不一致'
  return error.message || '网络异常'
}

let redirecting = false

/** 401 统一处理：清登录态并跳登录页，同时防止多个并发请求弹出多次提示 */
function handleUnauthorized() {
  if (redirecting) return
  redirecting = true

  localStorage.removeItem('token')
  localStorage.removeItem('userInfo')
  ElMessage.error('登录已过期，请重新登录')

  const current = router.currentRoute.value
  router
    .push({ path: '/login', query: { redirect: current.fullPath } })
    .finally(() => {
      redirecting = false
    })
}

export default request
