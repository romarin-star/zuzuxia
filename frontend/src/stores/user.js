import { defineStore } from 'pinia'
import { login as loginApi, getMe } from '@/api/auth'
import {
  clearAuth,
  getAuthToken,
  getAuthUserInfo,
  saveAuth,
  saveAuthUserInfo
} from '@/utils/authStorage'

export const useUserStore = defineStore('user', {
  state: () => ({
    token: getAuthToken(),
    userInfo: getAuthUserInfo()
  }),

  getters: {
    isLogin: (state) => !!state.token,
    isAdmin: (state) => state.userInfo?.role === 'ADMIN',
    nickname: (state) => state.userInfo?.nickname || state.userInfo?.username || '未登录',
    balance: (state) => Number(state.userInfo?.balance ?? 0),
    frozenBalance: (state) => Number(state.userInfo?.frozenBalance ?? 0)
  },

  actions: {
    /** 登录：成功后持久化 token 与用户信息（当前浏览器会话内有效） */
    async login(form) {
      const data = await loginApi(form)
      this.token = data.token
      this.userInfo = data.userInfo
      saveAuth(data.token, data.userInfo)
      return data
    },

    /** 拉取最新用户信息（余额、信用分等会随业务变化，进入个人中心时应刷新） */
    async fetchMe() {
      const data = await getMe()
      this.userInfo = data
      saveAuthUserInfo(data)
      return data
    },

    /** 仅更新本地缓存的用户信息，供业务成功后局部刷新使用 */
    patchUserInfo(patch) {
      this.userInfo = { ...(this.userInfo || {}), ...patch }
      saveAuthUserInfo(this.userInfo)
    },

    logout() {
      this.token = ''
      this.userInfo = null
      clearAuth()
    }
  }
})
