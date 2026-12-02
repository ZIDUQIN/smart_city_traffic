<template>
  <div>
    <div class="section-head">
      <h2>语音购票</h2>
      <span class="hint">说话或打字都行 ｜ 站名没拿准时会要求你先确认，不会静默替你做决定</span>
    </div>

    <div class="voice-grid">
      <section class="panel panel--pad">
        <el-form label-position="top">
          <el-form-item label="说一句购票需求">
            <el-input
              v-model="text"
              type="textarea"
              :rows="3"
              maxlength="120"
              show-word-limit
              placeholder="例：我要从西安北到北京西，明天上午走，二等座，两个人"
            />
          </el-form-item>

          <div class="voice-actions">
            <el-button type="primary" :loading="interpreting" @click="interpret()">
              <el-icon><Microphone /></el-icon> 解析这句话
            </el-button>

            <el-select v-model="dialect" style="width: 130px">
              <el-option label="自动识别" value="auto" />
              <el-option label="陕西话" value="shaanxi" />
              <el-option label="四川话" value="sichuan" />
              <el-option label="粤语" value="yue" />
              <el-option label="东北话" value="northeast" />
            </el-select>

            <el-upload
              :show-file-list="false"
              :http-request="uploadAudio"
              accept="audio/*"
              :disabled="recognizing"
            >
              <el-button :loading="recognizing">
                <el-icon><Upload /></el-icon> 上传录音识别
              </el-button>
            </el-upload>
          </div>

          <div v-if="asrInfo" class="asr-info">
            识别结果：<b>{{ asrInfo.rawText || '（空）' }}</b>
            <span class="muted">｜来源 {{ asrInfo.provider }} ｜方言 {{ asrInfo.dialect }} ｜{{ asrInfo.elapsedMs }} ms</span>
          </div>
        </el-form>

        <div class="samples">
          <span class="muted">试试：</span>
          <button v-for="s in samples" :key="s" class="sample" @click="text = s">{{ s }}</button>
        </div>
      </section>

      <aside class="panel panel--pad result" v-if="result">
        <div class="result__head">
          <span class="result__title">解析结果</span>
          <span v-if="result.modelUsed" class="badge badge--model">模型兜底</span>
          <span v-if="result.modelFallback" class="badge badge--warn">模型失败已退回规则</span>
        </div>

        <div class="speech">{{ result.speech || result.correctedText || '没有识别出有效需求' }}</div>

        <div class="intent">
          <div><span class="muted">出发</span><b>{{ result.intent?.fromStation || '未定' }}</b></div>
          <div><span class="muted">到达</span><b>{{ result.intent?.toStation || '未定' }}</b></div>
          <div><span class="muted">日期</span><b>{{ result.intent?.travelDate || '未指定' }}</b></div>
          <div><span class="muted">席别</span><b>{{ result.intent?.seatPreference || '不限' }}</b></div>
          <div><span class="muted">人数</span><b>{{ result.intent?.passengerCount ?? 1 }}</b></div>
          <div><span class="muted">时段</span><b>{{ result.intent?.departTimePreference || '不限' }}</b></div>
        </div>

        <div v-if="result.needStationConfirm" class="confirm-block">
          <div class="confirm-block__title">先确认站名（当前方案被拦下）</div>
          <div class="cands">
            <div class="cands__col">
              <div class="muted">出发站候选</div>
              <button
                v-for="c in result.stationCandidates?.from || []"
                :key="`from-${c.stationName}`"
                class="cand"
                @click="pickStation('from', c.stationName)"
              >
                {{ c.stationName }}
                <span class="muted">{{ c.city }}</span>
              </button>
            </div>
            <div class="cands__col">
              <div class="muted">到达站候选</div>
              <button
                v-for="c in result.stationCandidates?.to || []"
                :key="`to-${c.stationName}`"
                class="cand"
                @click="pickStation('to', c.stationName)"
              >
                {{ c.stationName }}
                <span class="muted">{{ c.city }}</span>
              </button>
            </div>
          </div>
        </div>

        <div v-if="result.emptyReason" class="empty-reason">
          {{ emptyText(result.emptyReason) }}
          <el-button v-if="result.canAskTomorrow" size="small" type="primary" plain style="margin-top: 10px" @click="lookTomorrow">
            看看明天的（{{ result.soldOutTrainCount || 0 }} 趟今天售罄）
          </el-button>
        </div>

        <div v-if="result.trains?.length" class="voice-trains">
          <div class="voice-trains__title">
            共 {{ result.trains.length }} 趟
            <span v-if="result.recommendedTrain" class="muted">
              ｜推荐 {{ result.recommendedTrain.trainNo }}（{{ reasonText(result.recommendReason) }}）
            </span>
          </div>

          <div
            v-for="train in result.trains"
            :key="train.instanceNo || train.trainNo"
            class="voice-train"
            :class="{ 'is-recommended': train.trainNo === result.recommendedTrain?.trainNo }"
          >
            <div>
              <span class="train-card__no">{{ train.trainNo }}</span>
              <span class="muted" style="margin-left: 8px">{{ train.departTime }} → {{ train.arriveTime }}</span>
            </div>
            <div class="voice-train__seats">
              <span
                v-for="seat in train.seats"
                :key="seat.seatNo"
                class="seat-pill"
                :class="{ 'is-off': seat.remain <= 0 || seat.price == null, 'is-pick': seat.seatNo === result.recommendSeatNo }"
              >
                {{ seat.seatName }} ¥{{ seat.price ?? '—' }} · {{ seat.remain > 0 ? `余${seat.remain}` : '无票' }}
              </span>
            </div>
            <el-button size="small" type="primary" plain @click="goSearch(train, result.intent)">去订票</el-button>
          </div>
        </div>
      </aside>

      <aside v-else class="panel panel--pad tips">
        <div class="tips__title">这条链路怎么走</div>
        <ol class="tips__list">
          <li>录音 → <span class="mono">/api/voice/recognize</span> 拿原始文字（供应商可 mock）。</li>
          <li>文字 → <span class="mono">/api/voice/interpret</span> 做站名纠错、意图解析、车次查询与推荐。</li>
          <li>站名候选不确定时返回 <span class="mono">needStationConfirm</span>，前端必须先让用户点选。</li>
          <li>解析出的车次与 <span class="mono">/api/ticket/search</span> 同构，可直接进订票流程。</li>
        </ol>
      </aside>
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { voiceApi } from '../api'

const router = useRouter()

const text = ref('')
const dialect = ref('auto')
const interpreting = ref(false)
const recognizing = ref(false)
const result = ref(null)
const asrInfo = ref(null)

const samples = [
  '我要从西安北到北京西，明天上午走，二等座',
  '后天从宝鸡到西安，最早的一趟',
  '今晚去北京，两个人'
]

function today(offset = 0) {
  const d = new Date()
  d.setDate(d.getDate() + offset)
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

async function interpret(extra = {}) {
  if (!text.value.trim()) {
    ElMessage.warning('先说说你想怎么走，或上传一段录音')
    return
  }
  interpreting.value = true
  try {
    result.value = await voiceApi.interpret({
      text: text.value.trim(),
      todayHint: today(),
      lastUsedFrom: localStorage.getItem('sct_last_from') || undefined,
      ...extra
    })
    const intent = result.value?.intent
    if (intent?.fromStation) localStorage.setItem('sct_last_from', intent.fromStation)
  } catch {
    // 拦截器已提示
  } finally {
    interpreting.value = false
  }
}

async function uploadAudio({ file }) {
  recognizing.value = true
  try {
    const form = new FormData()
    form.append('audio', file)
    form.append('dialect', dialect.value)
    asrInfo.value = await voiceApi.recognize(form)
    if (asrInfo.value?.rawText) {
      text.value = asrInfo.value.rawText
      ElMessage.success('识别完成，可以直接解析')
    } else {
      ElMessage.warning('没识别出文字，换段录音或直接打字')
    }
  } catch {
    // 拦截器已提示
  } finally {
    recognizing.value = false
  }
}

function pickStation(direction, name) {
  const intent = { ...(result.value?.intent || {}) }
  if (direction === 'from') intent.fromStation = name
  else intent.toStation = name

  interpret({ fromStation: intent.fromStation, toStation: intent.toStation })
    .then(() => {
      ElMessage.success(`已按 ${name} 重新解析`)
    })
    .catch(() => {})
}

function lookTomorrow() {
  const tomorrow = today(1)
  interpret({ travelDate: tomorrow }).then(() => {
    ElMessage.info(`已改查 ${tomorrow}`)
  })
}

function emptyText(reason) {
  return (
    {
      STATION_UNCONFIRMED: '站名还没确认，请先点选候选车站。',
      NO_ROUTE: '这两个站之间没有可售车次，换个站或换日期。',
      SOLD_OUT: '今天这些车次都没票了。',
      DATE_OUT_OF_WINDOW: '这个日期还没开放的运营窗口，换个近一点的日期。'
    }[reason] || '没有匹配到可售车次。'
  )
}

function reasonText(reason) {
  return (
    {
      DEFAULT: '默认推荐',
      ASAP: '最快出发',
      PERIOD: '符合你说的时段',
      CLOCK: '符合你说的时刻',
      NO_MATCH: '没有完全匹配，给了最接近的'
    }[reason] || '推荐'
  )
}

function goSearch(train, intent) {
  router.push({
    path: '/search',
    query: {
      fromStation: train.fromStation || intent?.fromStation,
      toStation: train.toStation || intent?.toStation,
      travelDate: intent?.travelDate || today()
    }
  })
}
</script>

<style scoped>
.voice-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 18px;
  align-items: start;
}
.voice-actions {
  display: flex;
  gap: 10px;
  align-items: center;
  flex-wrap: wrap;
}
.asr-info {
  margin-top: 12px;
  font-size: 12px;
  color: var(--ink-2);
  background: #f7f9fe;
  border-radius: 10px;
  padding: 10px 12px;
}
.samples {
  margin-top: 16px;
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  align-items: center;
  font-size: 12px;
}
.sample {
  border: 1px solid var(--line);
  background: #fff;
  border-radius: 999px;
  padding: 5px 12px;
  cursor: pointer;
  font-size: 12px;
  color: var(--ink-2);
}
.sample:hover {
  border-color: var(--brand);
  color: var(--brand);
}
.result__head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.result__title {
  font-weight: 700;
}
.badge {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--brand-soft);
  color: var(--brand);
}
.badge--warn {
  background: #fff4e5;
  color: #b45309;
}
.speech {
  font-size: 15px;
  line-height: 1.7;
  padding: 12px 14px;
  border-radius: 10px;
  background: #f4f8ff;
  color: var(--brand-dark);
  font-weight: 600;
}
.intent {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px 14px;
  margin-top: 14px;
  font-size: 13px;
}
.intent span {
  display: block;
  font-size: 11px;
}
.confirm-block {
  margin-top: 14px;
  padding: 12px 14px;
  border: 1px solid #ffe2c2;
  background: #fff9f2;
  border-radius: 10px;
}
.confirm-block__title {
  font-size: 13px;
  font-weight: 700;
  color: #b45309;
  margin-bottom: 10px;
}
.cands {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}
.cands__col {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
}
.cand {
  display: flex;
  justify-content: space-between;
  border: 1px solid var(--line);
  background: #fff;
  border-radius: 8px;
  padding: 6px 10px;
  cursor: pointer;
  font-size: 12.5px;
}
.cand:hover {
  border-color: var(--brand);
  color: var(--brand);
}
.empty-reason {
  margin-top: 14px;
  font-size: 13px;
  color: #b45309;
  background: #fffbf4;
  border: 1px dashed #f4d3a8;
  border-radius: 10px;
  padding: 12px 14px;
}
.voice-trains {
  margin-top: 16px;
}
.voice-trains__title {
  font-size: 12px;
  color: var(--ink-2);
  margin-bottom: 8px;
}
.voice-train {
  display: grid;
  grid-template-columns: 1fr auto;
  gap: 8px;
  align-items: center;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  margin-bottom: 8px;
  background: #fff;
}
.voice-train.is-recommended {
  border-color: #b9cdf6;
  background: #f8faff;
}
.voice-train__seats {
  grid-column: 1 / -1;
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
.seat-pill {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  background: #f1f4fa;
  color: var(--ink-2);
}
.seat-pill.is-off {
  opacity: 0.5;
  text-decoration: line-through;
}
.seat-pill.is-pick {
  background: var(--brand-soft);
  color: var(--brand);
  font-weight: 700;
}
.tips__title {
  font-weight: 700;
  font-size: 14px;
  margin-bottom: 10px;
}
.tips__list {
  margin: 0;
  padding-left: 18px;
  font-size: 12.5px;
  line-height: 2;
  color: var(--ink-2);
}
@media (max-width: 900px) {
  .voice-grid {
    grid-template-columns: 1fr;
  }
}
</style>
