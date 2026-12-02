<template>
  <div>
    <div class="section-head">
      <h2>乘车人</h2>
      <span class="hint">只能看到自己名下的乘车人 ｜ 身份证在列表里脱敏，编辑时必须重新填完整号</span>
      <div style="flex: 1"></div>
      <el-button type="primary" @click="openCreate">
        <el-icon><Plus /></el-icon> 新增乘车人
      </el-button>
    </div>

    <div v-if="loading" class="empty">正在读取乘车人…</div>

    <div v-else-if="passengers.length === 0" class="empty">
      <div class="empty__title">还没有乘车人</div>
      <div>下单前必须先添加乘车人，实名信息填写一次即可复用。</div>
      <el-button type="primary" style="margin-top: 16px" @click="openCreate">添加第一个乘车人</el-button>
    </div>

    <el-table v-else :data="passengers" stripe class="passenger-table">
      <el-table-column prop="passengerName" label="姓名" min-width="120" />
      <el-table-column label="身份证号" min-width="190">
        <template #default="{ row }">
          <span class="mono">{{ row.idCard }}</span>
        </template>
      </el-table-column>
      <el-table-column label="类型" width="110">
        <template #default="{ row }">
          <el-tag :type="typeTag(row.passengerType)" effect="light" round>
            {{ typeText(row.passengerType) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="id" label="乘车人 ID" min-width="180">
        <template #default="{ row }"><span class="mono muted">{{ row.id }}</span></template>
      </el-table-column>
      <el-table-column label="操作" width="150" align="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialog.visible" :title="dialog.id ? '编辑乘车人' : '新增乘车人'" width="460px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="姓名" prop="passengerName">
          <el-input v-model="form.passengerName" size="large" maxlength="20" placeholder="与证件一致" />
        </el-form-item>

        <el-form-item label="身份证号" prop="idCard">
          <el-input v-model="form.idCard" size="large" maxlength="18" placeholder="18 位，末位可为 X" />
          <div v-if="dialog.id" class="form-tip">页面不回填脱敏值，修改时请重新输入完整身份证号</div>
        </el-form-item>

        <el-form-item label="乘车人类型" prop="passengerType">
          <el-radio-group v-model="form.passengerType">
            <el-radio-button :value="1">成人</el-radio-button>
            <el-radio-button :value="2">学生</el-radio-button>
            <el-radio-button :value="3">儿童</el-radio-button>
          </el-radio-group>
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.submitting" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { passengerApi } from '../api'

const loading = ref(true)
const passengers = ref([])
const formRef = ref()

const dialog = reactive({ visible: false, id: null, submitting: false })
const form = reactive({ passengerName: '', idCard: '', passengerType: 1 })

const rules = {
  passengerName: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  idCard: [
    { required: true, message: '请输入身份证号', trigger: 'blur' },
    {
      pattern: /^[1-9]\d{16}[\dXx]$/,
      message: '身份证号需为 18 位，最后一位可为 X',
      trigger: 'blur'
    }
  ],
  passengerType: [{ required: true, message: '请选择类型', trigger: 'change' }]
}

function typeText(type) {
  return { 1: '成人', 2: '学生', 3: '儿童' }[type] || '成人'
}

function typeTag(type) {
  return { 1: 'primary', 2: 'warning', 3: 'success' }[type] || 'info'
}

async function load() {
  loading.value = true
  try {
    passengers.value = (await passengerApi.list()) || []
  } finally {
    loading.value = false
  }
}

function openCreate() {
  dialog.id = null
  form.passengerName = ''
  form.idCard = ''
  form.passengerType = 1
  dialog.visible = true
}

function openEdit(row) {
  dialog.id = row.id
  form.passengerName = row.passengerName
  form.idCard = ''
  form.passengerType = row.passengerType || 1
  dialog.visible = true
}

async function submit() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return

  dialog.submitting = true
  try {
    const payload = {
      passengerName: form.passengerName.trim(),
      idCard: form.idCard.trim().toUpperCase(),
      passengerType: form.passengerType
    }
    if (dialog.id) {
      await passengerApi.update(dialog.id, payload)
      ElMessage.success('已保存')
    } else {
      await passengerApi.create(payload)
      ElMessage.success('已添加')
    }
    dialog.visible = false
    await load()
  } catch {
    // 拦截器已提示
  } finally {
    dialog.submitting = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`删除乘车人 ${row.passengerName}？已出票的历史订单不受影响。`, '删除乘车人', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  await passengerApi.remove(row.id)
  ElMessage.success('已删除')
  await load()
}

onMounted(load)
</script>

<style scoped>
.passenger-table {
  border-radius: var(--radius);
  overflow: hidden;
  box-shadow: var(--shadow-sm);
}
.form-tip {
  margin-top: 6px;
  font-size: 12px;
  color: var(--muted);
}
</style>
