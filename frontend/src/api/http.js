import axios from 'axios'
import { ElMessage } from 'element-plus'

export const ACCESS_KEY = 'sct_access'
export const REFRESH_KEY = 'sct_refresh'
export const USER_KEY = 'sct_user'

const http = axios.create({
  baseURL: '/api',
  timeout: 20000
})

// 同一时刻只放一个刷新请求，其余请求排队等它，避免 refreshToken 被并发刷废
let refreshing = null

http.interceptors.request.use((config) => {
  const token = localStorage.getItem(ACCESS_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (response) => {
    const body = response.data
    // 后端统一 { code, message, data }，这里只把 data 交给页面
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 200) return body.data
      const error = new Error(body.message || '请求失败')
      error.code = body.code
      ElMessage.error(error.message)
      return Promise.reject(error)
    }
    return body
  },
  async (error) => {
    const config = error.config || {}
    const status = error.response?.status

    if (status === 401 && !config._retried) {
      const refreshToken = localStorage.getItem(REFRESH_KEY)
      if (refreshToken) {
        try {
          refreshing =
            refreshing ||
            axios.post('/api/auth/refresh', { refreshToken }).finally(() => {
              setTimeout(() => {
                refreshing = null
              }, 0)
            })
          const res = await refreshing
          const data = res.data?.data
          if (data?.accessToken) {
            localStorage.setItem(ACCESS_KEY, data.accessToken)
            if (data.refreshToken) localStorage.setItem(REFRESH_KEY, data.refreshToken)
            config._retried = true
            config.headers = { ...(config.headers || {}), Authorization: `Bearer ${data.accessToken}` }
            return http(config)
          }
        } catch (e) {
          refreshing = null
        }
      }
      localStorage.removeItem(ACCESS_KEY)
      localStorage.removeItem(REFRESH_KEY)
      localStorage.removeItem(USER_KEY)
      ElMessage.warning('登录已过期，请重新登录')
    }

    const message =
      error.response?.data?.message || (status ? `请求失败（${status}）` : error.message) || '网络异常'
    if (status !== 401) ElMessage.error(message)
    return Promise.reject(error)
  }
)

export default http
