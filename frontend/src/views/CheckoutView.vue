<template>
  <div>
    <div class="section-head">
      <h2>收银台</h2>
      <span class="hint">订单 {{ orderNo }} ｜ 模拟渠道，支付回调由后端验签</span>
    </div>

    <div class="pay-grid">
      <section class="panel panel--pad">
        <div v-if="loading" class="empty">读取订单状态…</div>

        <template v-else>
          <div class="order-head">
            <span class="status-tag" :class="statusClass">{{ orderStatus || '未知' }}</span>
            <span class="countdown" v-if="!paid && orderStatus !== '已取消'">
              支付剩余 <strong>{{ countdownText }}</strong>，超时后库存自动释放
            </span>
          </div>

          <div class="amount-row" v-if="prepayInfo">
            <div class="pay-amount"><small>¥</small>{{ prepayInfo.amount }}</div>
            <span class="muted">应付金额</span>
          </div>

          <dl class="kv" style="margin-top: 18px">
            <dt>订单号</dt><dd class="mono">{{ orderNo }}</dd>
            <dt>车次</dt><dd>{{ detail.trainNo || '—' }}</dd>
            <dt>席别</dt><dd>{{ detail.seatNo || '—' }}</dd>
            <dt>乘车人 ID</dt><dd>{{ detail.passengerId ?? '—' }}</dd>
            <dt>当前状态</dt><dd>{{ orderStatus || '—' }}</dd>
            <dt v-if="prepayInfo">支付单号</dt>
            <dd v-if="prepayInfo" class="mono">{{ prepayInfo.paymentNo }}</dd>
          </dl>

          <div class="actions">
            <el-button
              v-if="!paid && orderStatus !== '已取消' && !prepayInfo"
              type="primary"
              size="large"
              :loading="prepaying"
              @click="handlePrepay"
            >
              确认支付 ¥{{ amountText }}
            </el-button>

            <el-button
              v-if="!paid && prepayInfo && !paying"
              type="primary"
              size="large"
              @click="handleConfirm"
            >
              模拟渠道付款
            </el-button>

            <el-button v-if="!paid && orderStatus !== '已取消'" size="large" :loading="canceling" @click="handleCancel">
              取消订单
            </el-button>

            <el-button v-if="paid" type="primary" size="large" @click="$router.push('/orders')">
              查看我的订单
            </el-button>

            <el-button v-if="paid" size="large" @click="$router.push('/search')">继续购票</el-button>
          </div>

          <div v-if="paying" class="paying">
            <el-icon class="is-loading"><Loading /></el-icon>
            渠道回调处理中，正在轮询支付状态…
          </div>
        </template>
      </section>

      <aside class="panel panel--pad tips">
        <div class="tips__title">这里发生了什么</div>
        <ol class="tips__list">
          <li>下单只完成「建单 + 扣 Redis 库存」，订单此时是<b>待确认</b>。</li>
          <li>DB 库存真正扣减后才变<b>已确认</b>，这时才允许支付。</li>
          <li>支付走 Mock 渠道：<span class="mono">prepay</span> 拿 payToken → <span class="mono">mock/confirm</span> → 等回调改订单状态。</li>
          <li>15 分钟未支付，定时任务回收库存，订单变<b>已取消</b>。</li>
        </ol>
        <div class="tips__note">前端不做乐观判断：一切以 <span class="mono">/api/pay/status</span> 的返回为准。</div>
      </aside>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { orderApi, payApi } from '../api'

const route = useRoute()
const router = useRouter()

const orderNo = computed(() => String(route.params.orderNo))
const loading = ref(true)
const paying = ref(false)
const prepaying = ref(false)
const canceling = ref(false)
const paid = ref(false)

const detail = reactive({ trainNo: '', seatNo: '', passengerId: null, status: '' })
const prepayInfo = ref(null)
const payStatus = reactive({ orderStatus: '', paymentStatus: '' })

const orderStatus = computed(() => payStatus.orderStatus || detail.status || '')
const amountText = computed(() => prepayInfo.value?.amount ?? '—')

const statusClass = computed(() => {
  if (orderStatus.value === '已支付' || orderStatus.value === '已确认') return 'status-tag--ok'
  if (orderStatus.value === '已取消') return 'status-tag--bad'
  if (orderStatus.value === '待确认') return 'status-tag--info'
  return 'status-tag--warn'
})

// 展示用倒计时：服务端按 900 秒判超时，这里只做提示，不作为业务依据
const remainSeconds = ref(900)
let timer = null
let pollTimer = null

const countdownText = computed(() => {
  const m = Math.floor(remainSeconds.value / 60)
  const s = remainSeconds.value % 60
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
})

async function refreshDetail() {
  const data = await orderApi.detail(orderNo.value)
  detail.trainNo = data?.trainNo || ''
  detail.seatNo = data?.seatNo || ''
  detail.passengerId = data?.passengerId ?? null
  detail.status = data?.status || ''
  return data
}

async function refreshPayStatus() {
  const data = await payApi.status(orderNo.value)
  payStatus.orderStatus = data?.orderStatus || ''
  payStatus.paymentStatus = data?.paymentStatus || ''
  if (payStatus.orderStatus === '已支付') {
    paid.value = true
  }
  return data
}

async function handlePrepay() {
  prepaying.value = true
  try {
    prepayInfo.value = await payApi.prepay(orderNo.value)
    ElMessage.success('已生成支付凭证，可进行模拟付款')
  } finally {
    prepaying.value = false
  }
}

async function handleConfirm() {
  if (!prepayInfo.value?.payToken) return
  paying.value = true
  try {
    await payApi.confirm(prepayInfo.value.payToken)
    // 回调是异步的，轮询到终态为止
    let tries = 0
    while (tries < 20) {
      await sleep(1200)
      const status = await refreshPayStatus()
      if (status?.orderStatus === '已支付' || status?.orderStatus === '已取消') break
      tries += 1
    }
    if (paid.value) {
      ElMessage.success('支付成功，出票完成')
    } else {
      ElMessage.warning('还没收到支付结果，稍后到「我的订单」再查一次')
    }
  } finally {
    paying.value = false
  }
}

async function handleCancel() {
  try {
    await ElMessageBox.confirm('取消后 Redis 与 DB 库存都会回补，确定取消这笔订单？', '取消订单', {
      confirmButtonText: '确定取消',
      cancelButtonText: '再想想'
    })
  } catch {
    return
  }

  canceling.value = true
  try {
    await orderApi.cancel(orderNo.value)
    ElMessage.success('订单已取消')
    router.push('/orders')
  } finally {
    canceling.value = false
  }
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

onMounted(async () => {
  try {
    const data = await refreshDetail()

    // 待确认时继续查，最多查几次，避免页面一直挂在“处理中”
    if (data?.status === '待确认') {
      let tries = 0
      while (tries < 5 && detail.status === '待确认') {
        await sleep(900)
        await refreshDetail()
        tries += 1
      }
    }

    await refreshPayStatus()
  } catch {
    // 拦截器已提示
  } finally {
    loading.value = false
  }

  timer = setInterval(() => {
    if (remainSeconds.value > 0 && !paid.value && orderStatus.value !== '已取消') {
      remainSeconds.value -= 1
    }
  }, 1000)

  // 收银台挂着时兜底轮询支付状态
  pollTimer = setInterval(() => {
    if (!paid.value && orderStatus.value !== '已取消') {
      refreshPayStatus().catch(() => {})
    }
  }, 5000)
})

onBeforeUnmount(() => {
  clearInterval(timer)
  clearInterval(pollTimer)
})
</script>

<style scoped>
.order-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.amount-row {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-top: 16px;
}
.actions {
  display: flex;
  gap: 10px;
  margin-top: 22px;
  flex-wrap: wrap;
}
.paying {
  margin-top: 16px;
  font-size: 13px;
  color: var(--brand);
  display: flex;
  align-items: center;
  gap: 8px;
}
.tips__title {
  font-size: 14px;
  font-weight: 700;
  margin-bottom: 12px;
}
.tips__list {
  margin: 0;
  padding-left: 18px;
  font-size: 12.5px;
  line-height: 2;
  color: var(--ink-2);
}
.tips__list b {
  color: var(--brand);
}
.tips__note {
  margin-top: 14px;
  padding: 10px 12px;
  background: #f5f8ff;
  border-radius: 10px;
  font-size: 12px;
  color: var(--muted);
  line-height: 1.7;
}
</style>
