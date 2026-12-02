<template>
  <div class="login-wrap">
    <aside class="login-aside">
      <div>
        <div class="brand" style="margin-bottom: 46px">
          <span class="brand__mark"><el-icon><Van /></el-icon></span>
          <span>
            <span class="brand__name">城际通</span>
            <span class="brand__sub">SMART TRAFFIC</span>
          </span>
        </div>

        <div class="login-aside__title">一张票，<br />从选车次到出票<br />都在同一条流水线上。</div>
        <div class="login-aside__desc">
          实时余票按区段取最小值，下单走 Redis Lua 原子扣减，订单 15 分钟未支付自动释放库存。
          登录后可查询车次、维护乘车人、支付与退票。
        </div>

        <div class="login-aside__facts">
          <div class="login-fact">
            <strong>6</strong>
            <span>业务模块</span>
          </div>
          <div class="login-fact">
            <strong>15'</strong>
            <span>支付超时释放</span>
          </div>
          <div class="login-fact">
            <strong>区段</strong>
            <span>余票最小口径</span>
          </div>
        </div>
      </div>

      <div class="ticket-stub">XI'AN BEIJING · G652 · 2026</div>
    </aside>

    <section class="login-form">
      <div class="login-form__inner">
        <div class="login-card panel panel--pad">
        <div class="section-head" style="margin-bottom: 6px">
          <h2>{{ mode === 'login' ? '登录' : '注册' }}</h2>
          <span class="hint">{{ mode === 'login' ? '用账号密码换取令牌' : '新用户创建账号后自动登录' }}</span>
        </div>

        <el-segmented v-model="mode" :options="modeOptions" block style="margin: 14px 0 22px" />

        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent>
          <el-form-item label="用户名" prop="username">
            <el-input v-model="form.username" size="large" placeholder="请输入用户名" clearable>
              <template #prefix><el-icon><User /></el-icon></template>
            </el-input>
          </el-form-item>

          <el-form-item v-if="mode === 'register'" label="昵称" prop="nickname">
            <el-input v-model="form.nickname" size="large" placeholder="显示在页头的名字" clearable>
              <template #prefix><el-icon><Postcard /></el-icon></template>
            </el-input>
          </el-form-item>

          <el-form-item label="密码" prop="password">
            <el-input
              v-model="form.password"
              size="large"
              type="password"
              show-password
              placeholder="请输入密码"
              @keyup.enter="submit"
            >
              <template #prefix><el-icon><Lock /></el-icon></template>
            </el-input>
          </el-form-item>

          <el-button
            type="primary"
            size="large"
            style="width: 100%; margin-top: 6px"
            :loading="loading"
            @click="submit"
          >
            {{ mode === 'login' ? '登录并进入订票' : '注册并登录' }}
          </el-button>
        </el-form>

        <div class="login-tip">
          演示账号：<span class="mono">admin / 123456</span>（管理员，可用运维控制台）
        </div>
        </div>

        <div class="login-perks">
          <div class="login-perk">
            <el-icon><Microphone /></el-icon>
            <div>
              <b>说一句就能买</b>
              <span>方言也听得懂，老人不用打字</span>
            </div>
          </div>
          <div class="login-perk">
            <el-icon><Tickets /></el-icon>
            <div>
              <b>余票实算</b>
              <span>按区段取最小值，售罄席别自动置灰</span>
            </div>
          </div>
          <div class="login-perk">
            <el-icon><Wallet /></el-icon>
            <div>
              <b>15 分钟锁座</b>
              <span>没支付自动退回库存，不会白占座</span>
            </div>
          </div>
        </div>
      </div>
    </section>
  </div>
</template>

<script setup>
import { reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const mode = ref('login')
const modeOptions = [
  { label: '登录', value: 'login' },
  { label: '注册', value: 'register' }
]

const loading = ref(false)
const formRef = ref()
const form = reactive({ username: '', password: '', nickname: '' })

const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' }
  ],
  nickname: [{ required: true, message: '请输入昵称', trigger: 'blur' }]
}

watch(mode, () => {
  formRef.value?.clearValidate()
})

async function submit() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return

  loading.value = true
  try {
    if (mode.value === 'register') {
      await auth.register({
        username: form.username,
        password: form.password,
        nickname: form.nickname
      })
      ElMessage.success('注册成功，正在登录')
    }
    await auth.login({ username: form.username, password: form.password })
    ElMessage.success('登录成功')
    router.replace(route.query.redirect || '/search')
  } catch {
    // 错误提示由 http 拦截器统一给出
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-form__inner {
  width: min(408px, 100%);
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.login-perks {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 0 4px;
}

.login-perk {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  font-size: 12.5px;
  color: var(--muted);
}

.login-perk .el-icon {
  color: var(--brand);
  font-size: 17px;
  margin-top: 2px;
}

.login-perk b {
  display: block;
  font-size: 13px;
  color: var(--ink);
  margin-bottom: 2px;
}

.login-tip {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px dashed var(--line);
  font-size: 12px;
  color: var(--muted);
}
</style>
