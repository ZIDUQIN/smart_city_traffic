import { defineStore } from 'pinia'
import { authApi } from '../api'
import { ACCESS_KEY, REFRESH_KEY, USER_KEY } from '../api/http'

function readUser() {
  try {
    return JSON.parse(localStorage.getItem(USER_KEY) || 'null')
  } catch {
    return null
  }
}

export const useAuthStore = defineStore('auth', {
  state: () => ({
    accessToken: localStorage.getItem(ACCESS_KEY) || '',
    refreshToken: localStorage.getItem(REFRESH_KEY) || '',
    user: readUser()
  }),

  getters: {
    isLogin: (state) => Boolean(state.accessToken),
    isAdmin: (state) => state.user?.role === 'ADMIN',
    displayName: (state) => state.user?.nickname || state.user?.username || '旅客'
  },

  actions: {
    async login(payload) {
      const data = await authApi.login(payload)
      this.setTokens(data)
      await this.loadMe()
      return data
    },

    async register(payload) {
      return authApi.register(payload)
    },

    setTokens(data) {
      this.accessToken = data.accessToken || ''
      this.refreshToken = data.refreshToken || ''
      localStorage.setItem(ACCESS_KEY, this.accessToken)
      if (this.refreshToken) localStorage.setItem(REFRESH_KEY, this.refreshToken)
    },

    async loadMe() {
      const me = await authApi.me()
      this.user = me
      localStorage.setItem(USER_KEY, JSON.stringify(me))
      return me
    },

    async logout() {
      try {
        await authApi.logout(this.refreshToken)
      } catch {
        // 令牌可能已失效，退出以本地清理为准
      }
      this.clear()
    },

    clear() {
      this.accessToken = ''
      this.refreshToken = ''
      this.user = null
      localStorage.removeItem(ACCESS_KEY)
      localStorage.removeItem(REFRESH_KEY)
      localStorage.removeItem(USER_KEY)
    }
  }
})
