import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '../stores/auth'

const routes = [
  { path: '/login', name: 'login', component: () => import('../views/LoginView.vue'), meta: { public: true } },
  { path: '/', redirect: '/search' },
  { path: '/search', name: 'search', component: () => import('../views/SearchView.vue'), meta: { title: '车票预订' } },
  { path: '/checkout/:orderNo', name: 'checkout', component: () => import('../views/CheckoutView.vue'), meta: { title: '收银台' } },
  { path: '/orders', name: 'orders', component: () => import('../views/OrdersView.vue'), meta: { title: '我的订单' } },
  { path: '/passengers', name: 'passengers', component: () => import('../views/PassengersView.vue'), meta: { title: '乘车人' } },
  { path: '/voice', name: 'voice', component: () => import('../views/VoiceView.vue'), meta: { title: '语音购票' } },
  {
    path: '/admin',
    name: 'admin',
    component: () => import('../views/AdminView.vue'),
    meta: { title: '运维控制台', admin: true }
  },
  { path: '/:pathMatch(.*)*', redirect: '/search' }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()

  if (to.meta.public) return true

  if (!auth.isLogin) {
    return { name: 'login', query: to.fullPath !== '/search' ? { redirect: to.fullPath } : {} }
  }

  // 有令牌但没有用户信息（刷新页面后）时补拉一次
  if (!auth.user) {
    try {
      await auth.loadMe()
    } catch {
      auth.clear()
      return { name: 'login' }
    }
  }

  if (to.meta.admin && !auth.isAdmin) {
    return { name: 'search' }
  }

  return true
})

export default router
