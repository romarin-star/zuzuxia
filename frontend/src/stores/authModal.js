import { ref } from 'vue'
import { defineStore } from 'pinia'
import router from '@/router'

export const useAuthModalStore = defineStore('authModal', () => {
  const mode = ref('login') // 'login' | 'register'
  const reason = ref('')
  const redirect = ref('')
  const onSuccess = ref(null)

  /** 跳转至独立左右分屏登录 / 注册页（/login），登录成功后自动回到原页面 */
  function open(options = {}) {
    mode.value = options.mode === 'register' ? 'register' : 'login'
    reason.value = options.reason || ''
    const currentPath = router.currentRoute.value?.fullPath || '/'
    const fallbackRedirect = currentPath.startsWith('/login') ? '/' : currentPath
    redirect.value = options.redirect || fallbackRedirect
    onSuccess.value = typeof options.onSuccess === 'function' ? options.onSuccess : null

    const query = {}
    if (mode.value === 'register') query.mode = 'register'
    if (reason.value) query.reason = reason.value
    if (redirect.value && redirect.value !== '/') query.redirect = redirect.value
    router.push({ path: '/login', query })
  }

  function close() {
    reason.value = ''
    redirect.value = ''
    onSuccess.value = null
  }

  function completeLogin(targetRouter = router) {
    const target = redirect.value
    const callback = onSuccess.value
    close()
    if (target && targetRouter && typeof target === 'string' && target.startsWith('/') && !target.startsWith('//')) {
      targetRouter.replace(target)
      if (callback) setTimeout(callback, 120)
      return true
    }
    if (callback) {
      callback()
      return true
    }
    return false
  }

  return {
    mode,
    reason,
    redirect,
    open,
    close,
    completeLogin
  }
})
