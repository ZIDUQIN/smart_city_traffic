<template>
  <div>
    <div class="section-head">
      <h2>我的订单</h2>
      <span class="hint">共 {{ orders.length }} 笔 ｜ 只有「已支付」可以退票，退款进度单独查</span>
      <div style="flex: 1"></div>
      <el-button :loading="loading" @click="load">
        <el-icon><Refresh /></el-icon> 刷新
      </el-button>
    </div>

    <el-tabs v-model="tab" class="order-tabs">
      <el-tab-pane v-for="t in tabs" :key="t.value" :label="`${t.label}（${countOf(t.value)}）`" :name="t.value" />
    </el-tabs>

    <div v-if="loading" class="empty">正在读取订单…</div>

    <div v-else-if="visibleOrders.length === 0" class="empty">
      <div class="empty__title">这里还没有订单</div>
      <div>去车票预订页查一趟车，选个席别下单吧。</div>
      <el-button type="primary" style="margin-top: 16px" @click="$router.push('/search')">去订票</el-button>
    </div>

    <div v-else class="order-list">
      <article v-for="order in visibleOrders" :key="order.orderNo" class="order-card">
        <div class="order-card__head">
          <div class="order-card__trip">
            <span class="train-card__no">{{ order.trainNo }}</span>
            <span class="order-card__route">
              {{ order.fromStation || `站序 ${order.fromSeq}` }}
              <el-icon><Right /></el-icon>
              {{ order.toStation || `站序 ${order.toSeq}` }}
            </span>
            <span class="muted mono">{{ order.travelDate }}</span>
            <span class="order-card__seat">{{ seatName(order.seatNo) }}</span>
          </div>
          <span class="status-tag" :class="statusClass(order.status)">{{ order.status }}</span>
        </div>

        <div class="order-card__body">
          <dl class="kv">
            <dt>订单号</dt><dd class="mono">{{ order.orderNo }}</dd>
            <dt>乘车人</dt><dd>{{ passengerName(order.passengerId) }}</dd>
            <dt>金额</dt><dd class="accent">¥{{ order.amount ?? '—' }}</dd>
            <dt>下单时间</dt><dd>{{ order.createTime || '—' }}</dd>
            <dt v-if="refundMap[order.orderNo]">退款</dt>
            <dd v-if="refundMap[order.orderNo]">
              {{ refundMap[order.orderNo].status }} · 退 ¥{{ refundMap[order.orderNo].refundAmount ?? '—' }}
            </dd>
          </dl>

          <div class="order-card__actions">
            <el-button v-if="order.status === '待确认'" size="small" :loading="busy[order.orderNo]" @click="refreshOne(order)">
              刷新状态
            </el-button>
            <el-button v-if="order.status === '已确认'" type="primary" size="small" @click="$router.push(`/checkout/${order.orderNo}`)">
              去支付
            </el-button>
            <el-button v-if="order.status === '已确认' || order.status === '待确认'" size="small" @click="cancel(order)">
              取消
            </el-button>
            <el-button v-if="order.status === '已支付'" type="danger" plain size="small" @click="openRefund(order)">
              退票
            </el-button>
            <el-button v-if="order.status === '退款中' || order.status === '已退款' || order.status === '已支付'" size="small" @click="checkRefund(order)">
              退款进度
            </el-button>
          </div>
        </div>
      </article>
    </div>

    <el-dialog v-model="refund.visible" title="申请退票" width="460px">
      <div class="refund-sum">
        <span class="muted">订单</span><b class="mono">{{ refund.order?.orderNo }}</b>
        <span class="muted">车次</span><b>{{ refund.order?.trainNo }} · {{ seatName(refund.order?.seatNo) }}</b>
        <span class="muted">金额</span><b class="accent">¥{{ refund.order?.amount ?? '—' }}</b>
      </div>
      <el-form label-position="top">
        <el-form-item label="退票原因（可选，会写进退款单）">
          <el-input v-model="refund.reason" type="textarea" :rows="3" maxlength="80" show-word-limit placeholder="行程变更 / 买错车次 / 其他" />
        </el-form-item>
      </el-form>
      <div class="refund-tip">退票按票款扣手续费，实际退回金额以后端返回的 refundAmount 为准。</div>

      <template #footer>
        <el-button @click="refund.visible = false">取消</el-button>
        <el-button type="danger" :loading="refund.submitting" @click="submitRefund">确认退票</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { orderApi, passengerApi } from '../api'

const loading = ref(true)
const orders = ref([])
const passengers = ref([])
const busy = reactive({})
const refundMap = reactive({})
const refund = reactive({ visible: false, order: null, reason: '', submitting: false })

const tab = ref('all')
const tabs = [
  { label: '全部', value: 'all' },
  { label: '待支付', value: 'payable' },
  { label: '已支付', value: 'paid' },
  { label: '退款中', value: 'refunding' },
  { label: '已结束', value: 'closed' }
]

const visibleOrders = computed(() => {
  if (tab.value === 'all') return orders.value
  if (tab.value === 'payable') return orders.value.filter((o) => ['待确认', '已确认'].includes(o.status))
  if (tab.value === 'paid') return orders.value.filter((o) => o.status === '已支付')
  if (tab.value === 'refunding') return orders.value.filter((o) => o.status === '退款中')
  return orders.value.filter((o) => ['已退款', '已取消'].includes(o.status))
})

function countOf(value) {
  const snapshot = { value }
  if (value === 'all') return orders.value.length
  if (value === 'payable') return orders.value.filter((o) => ['待确认', '已确认'].includes(o.status)).length
  if (value === 'paid') return orders.value.filter((o) => o.status === '已支付').length
  if (value === 'refunding') return orders.value.filter((o) => o.status === '退款中').length
  return orders.value.filter((o) => ['已退款', '已取消'].includes(o.status)).length
}

function seatName(seatNo) {
  return (
    {
      SECOND_CLASS: '二等座',
      FIRST_CLASS: '一等座',
      BUSINESS: '商务座',
      SOFT_SLEEPER: '软卧',
      HARD_SLEEPER: '硬卧',
      HARD_SEAT: '硬座',
      NO_SEAT: '无座'
    }[seatNo] || seatNo || '—'
  )
}

function statusClass(status) {
  if (status === '已支付' || status === '已退款') return 'status-tag--ok'
  if (status === '已取消') return 'status-tag--bad'
  if (status === '待确认') return 'status-tag--info'
  return 'status-tag--warn'
}

function passengerName(id) {
  const p = passengers.value.find((item) => item.id === id)
  return p ? p.passengerName : `乘车人 ${id ?? '—'}`
}

async function load() {
  loading.value = true
  try {
    const [list, pList] = await Promise.all([orderApi.my(), passengerApi.list()])
    orders.value = (list || []).sort((a, b) => String(b.createTime || '').localeCompare(String(a.createTime || '')))
    passengers.value = pList || []
  } finally {
    loading.value = false
  }
}

async function refreshOne(order) {
  busy[order.orderNo] = true
  try {
    const data = await orderApi.detail(order.orderNo)
    order.status = data?.status || order.status
    ElMessage.success(`状态：${order.status}`)
  } catch {
    // 已提示
  } finally {
    busy[order.orderNo] = false
  }
}

async function cancel(order) {
  try {
    await ElMessageBox.confirm('取消后库存回补，订单不可恢复。确定取消？', '取消订单', {
      confirmButtonText: '确定取消',
      cancelButtonText: '再想想'
    })
  } catch {
    return
  }
  await orderApi.cancel(order.orderNo)
  ElMessage.success('已取消')
  await load()
}

function openRefund(order) {
  refund.order = order
  refund.reason = ''
  refund.visible = true
}

async function submitRefund() {
  refund.submitting = true
  try {
    const data = await orderApi.refund(refund.order.orderNo, refund.reason || undefined)
    refundMap[refund.order.orderNo] = data
    ElMessage.success(`退票已受理，实退 ¥${data?.refundAmount ?? '—'}`)
    refund.visible = false
    await load()
  } finally {
    refund.submitting = false
  }
}

async function checkRefund(order) {
  const data = await orderApi.refundStatus(order.orderNo)
  refundMap[order.orderNo] = data
  ElMessage.info(`退款状态：${data?.status || '未知'}`)
  await load()
}

onMounted(load)
</script>

<style scoped>
.order-tabs :deep(.el-tabs__header) {
  margin-bottom: 16px;
}
.order-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.order-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--shadow-sm);
  overflow: hidden;
}
.order-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 18px;
  background: #f8faff;
  border-bottom: 1px solid var(--line);
}
.order-card__trip {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  font-size: 13px;
}
.order-card__route {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--ink-2);
  font-weight: 600;
}
.order-card__seat {
  padding: 1px 8px;
  border-radius: 6px;
  background: var(--brand-soft);
  color: var(--brand);
  font-size: 12px;
  font-weight: 600;
}
.order-card__body {
  display: grid;
  grid-template-columns: 1fr auto;
  gap: 18px;
  padding: 16px 18px;
  align-items: end;
}
.order-card__actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  justify-content: flex-end;
}
.accent {
  color: var(--accent);
  font-weight: 700;
}
.refund-sum {
  display: grid;
  grid-template-columns: 64px 1fr;
  gap: 8px 12px;
  font-size: 13px;
  padding: 12px 14px;
  background: #f8faff;
  border-radius: 10px;
  margin-bottom: 14px;
}
.refund-tip {
  font-size: 12px;
  color: var(--muted);
}
@media (max-width: 900px) {
  .order-card__body {
    grid-template-columns: 1fr;
  }
}
</style>
