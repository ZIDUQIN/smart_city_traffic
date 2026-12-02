<template>
  <div>
    <div class="section-head">
      <h2>运维控制台</h2>
      <span class="hint">仅 ADMIN 可用 ｜ /api/instances/** 与库存预热都由后端鉴权拦截</span>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="这里的操作会改库存与实例状态，只在排查和演示时用"
      description="实例窗口负责生成并预热未来几天的班次库存；补窗口是幂等的；清理只删除已过期的实例。"
      style="margin-bottom: 18px; border-radius: 12px"
    />

    <el-tabs v-model="tab">
      <el-tab-pane label="实例窗口" name="window">
        <section class="panel panel--pad">
          <div class="op-row">
            <el-input v-model="windowQuery.trainNo" placeholder="车次号，如 G652" style="width: 200px" clearable @keyup.enter="loadWindow" />
            <el-input-number v-model="windowQuery.days" :min="1" :max="30" />
            <el-button type="primary" :loading="windowLoading" @click="loadWindow">查询窗口</el-button>
            <div style="flex: 1"></div>
            <el-button :loading="ensuring" @click="ensureWindow">
              <el-icon><Calendar /></el-icon> 补齐窗口
            </el-button>
            <el-button :loading="cleaning" @click="cleanup">
              <el-icon><Delete /></el-icon> 清理过期
            </el-button>
          </div>

          <div v-if="windowRows.length" class="window-meta">
            {{ windowQuery.trainNo }} 未来 {{ windowQuery.days }} 天：已生成 {{ windowRows.length }} 个实例
            <span v-if="missingCount" class="warn">，缺 {{ missingCount }} 天（窗口未补齐）</span>
          </div>

          <el-table v-if="windowRows.length" :data="windowRows" stripe style="margin-top: 12px">
            <el-table-column prop="instanceNo" label="实例编号" min-width="180" />
            <el-table-column prop="travelDate" label="运营日期" width="130" />
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <span class="status-tag" :class="row.status === 1 ? 'status-tag--ok' : 'status-tag--warn'">
                  {{ row.status === 1 ? '正常' : `状态 ${row.status}` }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="库存预热" width="120">
              <template #default="{ row }">
                <el-tag :type="row.stockPreheated === 1 ? 'success' : 'info'" effect="light" round>
                  {{ row.stockPreheated === 1 ? '已预热' : '未预热' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="updateTime" label="更新时间" min-width="180" />
            <el-table-column label="操作" width="120" align="right">
              <template #default="{ row }">
                <el-button link type="primary" :loading="preheating[row.instanceNo]" @click="preheatInstance(row)">
                  预热
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <div v-else class="empty">
            <div class="empty__title">还没有查询结果</div>
            <div>输入车次号后查询，能看到未来几天哪些实例已生成、是否预热过库存。</div>
          </div>
        </section>
      </el-tab-pane>

      <el-tab-pane label="库存预热" name="stock">
        <section class="panel panel--pad">
          <div class="op-grid">
            <el-form label-position="top">
              <el-form-item label="车次号">
                <el-input v-model="preheatForm.trainNo" placeholder="如 G652" />
              </el-form-item>
              <el-form-item label="运营日期">
                <el-date-picker v-model="preheatForm.travelDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
              </el-form-item>
              <el-form-item label="席别（可空，空则全席别）">
                <el-select v-model="preheatForm.seatNo" clearable placeholder="SECOND_CLASS" style="width: 100%">
                  <el-option v-for="s in seatOptions" :key="s.value" :label="s.label" :value="s.value" />
                </el-select>
              </el-form-item>
              <el-button type="primary" :loading="preheatLoading" @click="preheatStock">执行预热</el-button>
            </el-form>

            <div class="tip-card">
              <div class="tip-card__title">预热做了什么</div>
              <p>
                从 stock 表读当天实例库存写入 Redis Hash，用 HSETNX 只补缺失字段，
                <b>不会把已售余票覆盖回满票</b>。返回实际写入的字段数量。
              </p>
              <div v-if="preheatResult != null" class="tip-card__result">
                写入字段数：<b>{{ preheatResult }}</b>
              </div>
            </div>
          </div>
        </section>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { instanceApi, orderApi } from '../api'

const tab = ref('window')

const windowQuery = reactive({ trainNo: '', days: 7 })
const windowLoading = ref(false)
const rawWindow = ref([])
const ensuring = ref(false)
const cleaning = ref(false)
const preheating = reactive({})

const preheatForm = reactive({ trainNo: '', travelDate: '', seatNo: '' })
const preheatLoading = ref(false)
const preheatResult = ref(null)

const seatOptions = [
  { label: '二等座', value: 'SECOND_CLASS' },
  { label: '一等座', value: 'FIRST_CLASS' },
  { label: '商务座', value: 'BUSINESS' }
]

const windowRows = computed(() => rawWindow.value.filter(Boolean))
const missingCount = computed(() => rawWindow.value.length - windowRows.value.length)

function today() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

async function loadWindow() {
  if (!windowQuery.trainNo) {
    ElMessage.warning('请输入车次号')
    return
  }
  windowLoading.value = true
  try {
    rawWindow.value = (await instanceApi.window(windowQuery.trainNo.trim().toUpperCase(), windowQuery.days)) || []
  } finally {
    windowLoading.value = false
  }
}

async function ensureWindow() {
  ensuring.value = true
  try {
    const created = await instanceApi.ensure(windowQuery.days)
    ElMessage.success(`补齐完成，新建 ${created} 个实例`)
    if (windowQuery.trainNo) await loadWindow()
  } finally {
    ensuring.value = false
  }
}

async function cleanup() {
  try {
    await ElMessageBox.confirm('删除超过 2 天的过期实例，确定继续？', '清理过期实例', {
      confirmButtonText: '清理',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  cleaning.value = true
  try {
    const removed = await instanceApi.cleanup(2)
    ElMessage.success(`已清理 ${removed} 个过期实例`)
    if (windowQuery.trainNo) await loadWindow()
  } finally {
    cleaning.value = false
  }
}

async function preheatInstance(row) {
  preheating[row.instanceNo] = true
  try {
    const ok = await instanceApi.preheat(row.instanceNo)
    ElMessage.success(ok ? `实例 ${row.instanceNo} 预热成功` : `实例 ${row.instanceNo} 无需预热`)
    await loadWindow()
  } finally {
    preheating[row.instanceNo] = false
  }
}

async function preheatStock() {
  if (!preheatForm.trainNo) {
    ElMessage.warning('请输入车次号')
    return
  }
  preheatLoading.value = true
  try {
    preheatResult.value = await orderApi.preheat({
      trainNo: preheatForm.trainNo.trim().toUpperCase(),
      travelDate: preheatForm.travelDate || today(),
      seatNo: preheatForm.seatNo || undefined
    })
    ElMessage.success('预热完成')
  } finally {
    preheatLoading.value = false
  }
}
</script>

<style scoped>
.op-row {
  display: flex;
  gap: 10px;
  align-items: center;
  flex-wrap: wrap;
}
.op-grid {
  display: grid;
  grid-template-columns: 340px 1fr;
  gap: 26px;
  align-items: start;
}
.window-meta {
  margin-top: 14px;
  font-size: 13px;
  color: var(--muted);
}
.warn {
  color: #b45309;
}
.tip-card {
  background: #f7f9fe;
  border: 1px solid var(--line);
  border-radius: 12px;
  padding: 16px 18px;
  font-size: 13px;
  line-height: 1.9;
  color: var(--ink-2);
}
.tip-card__title {
  font-weight: 700;
  color: var(--ink);
  margin-bottom: 8px;
}
.tip-card p {
  margin: 0;
}
.tip-card__result {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--line);
}
@media (max-width: 900px) {
  .op-grid {
    grid-template-columns: 1fr;
  }
}
</style>
