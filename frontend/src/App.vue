<template>
  <div class="app-shell">
    <header v-if="!isLoginPage" class="app-header">
      <div class="app-header__inner">
        <router-link class="brand" to="/search">
          <span class="brand__mark"><el-icon><Van /></el-icon></span>
          <span>
            <span class="brand__name">城际通</span>
            <span class="brand__sub">SMART TRAFFIC</span>
          </span>
        </router-link>

        <nav class="nav">
          <router-link
            v-for="item in navItems"
            :key="item.path"
            class="nav__item"
            :class="{ 'is-active': isActive(item.path) }"
            :to="item.path"
          >
            {{ item.label }}
            <span v-if="item.admin" class="nav__admin">ADMIN</span>
          </router-link>
        </nav>

        <el-dropdown trigger="click">
          <span class="user-chip">
            <el-avatar :size="26" class="user-chip__avatar">{{ avatarText }}</el-avatar>
            <span class="user-chip__name">{{ auth.displayName }}</span>
            <el-icon><ArrowDown /></el-icon>
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item disabled>
                {{ auth.user?.username }} · {{ auth.isAdmin ? '管理员' : '普通用户' }}
              </el-dropdown-item>
              <el-dropdown-item divided @click="handleLogout">退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </header>

    <main class="app-main" :class="{ 'is-login': isLoginPage }">
      <router-view />
    </main>

    <footer v-if="!isLoginPage" class="app-footer">
      城际通 · 铁路订票系统演示环境 ｜ 库存走 Redis Lua 原子扣减，支付为模拟渠道 ｜ 请勿用于真实购票
    </footer>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from './stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const isLoginPage = computed(() => route.name === 'login')

const navItems = computed(() =>
  [
    { path: '/search', label: '车票预订' },
    { path: '/orders', label: '我的订单' },
    { path: '/passengers', label: '乘车人' },
    { path: '/voice', label: '语音购票' },
    { path: '/admin', label: '运维控制台', admin: true, hide: !auth.isAdmin }
  ].filter((item) => !item.hide)
)

const avatarText = computed(() => (auth.displayName || '旅').slice(0, 1))

function isActive(path) {
  return route.path === path || route.path.startsWith(`${path}/`)
}

async function handleLogout() {
  await auth.logout()
  router.replace('/login')
}
</script>

<style scoped>
.user-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  border-radius: 999px;
  cursor: pointer;
  color: var(--ink-2);
  font-size: 13px;
  transition: background 0.18s;
}
.user-chip:hover {
  background: var(--brand-soft);
}
.user-chip__avatar {
  background: linear-gradient(135deg, var(--brand), #2f86ff);
  font-size: 12px;
}
.user-chip__name {
  max-width: 92px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.app-main.is-login {
  max-width: none;
  padding: 0;
  display: flex;
}
.app-main.is-login > * {
  flex: 1;
  min-width: 0;
}
</style>
