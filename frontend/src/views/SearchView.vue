<template>
  <div class="search-page">
    <!-- 语音购票：和查票放在同一页，老人一进来就能看见 -->
    <section class="voice-hero">
      <div class="voice-hero__left">
        <div class="voice-hero__badge">语音购票 · 不用打字</div>
        <h2>说不来普通话？说家乡话也能买票</h2>
        <p>
          四川话、关中话、东北话都听得懂。按住右边的蓝按钮说一句「从西安北到北京西，明天上午走」，
          松手就自动查车次。
        </p>
        <div class="voice-hero__samples">
          <button v-for="s in voiceSamples" :key="s" class="sample-chip" @click="askByText(s)">
            {{ s }}
          </button>
        </div>
      </div>

      <div class="voice-hero__right">
        <button
          class="talk-btn"
          :class="{ 'is-recording': talkState === 'recording', 'is-busy': talkState !== 'idle' && talkState !== 'recording' }"
          @pointerdown.prevent="startTalk"
          @pointerup.prevent="stopTalk"
          @pointerleave="stopTalk"
          @pointercancel="stopTalk"
        >
          <el-icon><Microphone /></el-icon>
          <span>{{ talkLabel }}</span>
        </button>
        <div class="talk-hint">{{ talkHint }}</div>
        <button class="talk-typing" @click="openFallback">不方便说话？改成打字</button>
      </div>
    </section>

    <!-- 听懂了什么：说错了一句就能看到，不用猜 -->
    <section v-if="heardText" class="heard-strip">
      <div class="heard-strip__main">
        <span class="heard-strip__label">我听到</span>
        <b>{{ heardText }}</b>
        <span v-if="heardSpeech" class="heard-strip__speech">{{ heardSpeech }}</span>
      </div>
      <button class="heard-strip__again" @click="resetVoice">重新说</button>
    </section>

    <!-- 查票面板 -->
    <section class="query-card">
      <div class="query-row">
        <div class="query-field">
          <label>出发</label>
          <el-select
            v-model="query.fromStation"
            filterable
            clearable
            placeholder="出发站"
            size="large"
            :loading="stationsLoading"
            style="width: 100%"
          >
            <el-option v-for="s in stations" :key="s.id" :label="s.stationName" :value="s.stationName">
              <span>{{ s.stationName }}</span>
              <span class="option-hint">{{ s.city }}</span>
            </el-option>
          </el-select>
        </div>

        <button class="query-swap" title="交换出发到达" @click="swapStations">
          <el-icon><Switch /></el-icon>
        </button>

        <div class="query-field">
          <label>到达</label>
          <el-select
            v-model="query.toStation"
            filterable
            clearable
            placeholder="到达站"
            size="large"
            :loading="stationsLoading"
            style="width: 100%"
          >
            <el-option v-for="s in stations" :key="s.id" :label="s.stationName" :value="s.stationName">
              <span>{{ s.stationName }}</span>
              <span class="option-hint">{{ s.city }}</span>
            </el-option>
          </el-select>
        </div>

        <el-button class="query-btn" type="primary" size="large" :loading="searching" @click="doSearch">
          查询车次
        </el-button>
      </div>

      <div class="date-strip">
        <span class="date-strip__label">出发日期</span>
        <div class="date-chips">
          <button
            v-for="d in dateStrip"
            :key="d.value"
            class="date-chip"
            :class="{ 'is-active': d.value === query.travelDate }"
            @click="pickDate(d.value)"
          >
            <span class="date-chip__top">{{ d.top }}</span>
            <span class="date-chip__sub">{{ d.sub }}</span>
          </button>
        </div>
      </div>

      <div class="hot-routes">
        <span class="hot-routes__label">热门线路</span>
        <button v-for="r in hotRoutes" :key="`${r.from}-${r.to}`" class="route-chip" @click="pickRoute(r)">
          {{ r.from }} → {{ r.to }}
        </button>
      </div>
    </section>

    <section v-if="searched" class="result-block">
      <div class="section-head">
        <h2>{{ query.fromStation }} → {{ query.toStation }}</h2>
        <span class="hint">{{ query.travelDate }} ｜ 共 {{ trains.length }} 趟 ｜ 余票为区段最小值</span>
      </div>

      <div v-if="searching" class="empty">正在查询余票…</div>

      <div v-else-if="trains.length" class="train-list">
        <article v-for="train in trains" :key="train.instanceNo || train.trainNo" class="train-card">
          <div class="train-card__main">
            <div class="train-card__no">{{ train.trainNo }}</div>
            <div class="train-card__times">
              <span>{{ train.departTime }}</span>
              <el-icon class="train-card__arrow"><Right /></el-icon>
              <span>{{ train.arriveTime }}</span>
            </div>
            <div class="train-card__duration">{{ durationText(train.durationMinutes) }}</div>
            <div class="train-card__stations">
              {{ train.fromStation }} → {{ train.toStation }}
              <div class="muted" style="margin-top: 2px">站序 {{ train.fromSeq }} → {{ train.toSeq }}</div>
            </div>
          </div>

          <div class="seat-grid">
            <button
              v-for="seat in train.seats"
              :key="seat.seatNo"
              class="seat-chip"
              :class="{ 'is-disabled': seatDisabled(seat) }"
              :title="seatDisabled(seat) ? '该席别本次行程不可售（售罄或未配票价）' : '点击预订该席别'"
              @click="openBooking(train, seat)"
            >
              <div class="seat-chip__name">{{ seat.seatName }}</div>
              <div class="seat-chip__price"><small>¥</small>{{ seat.price != null ? seat.price : '—' }}</div>
              <div
                class="seat-chip__remain"
                :class="{ 'is-low': seat.remain > 0 && seat.remain <= 5, 'is-none': seat.remain <= 0 }"
              >
                {{ seat.remain > 0 ? `余 ${seat.remain} 张` : '无票' }}
              </div>
            </button>
          </div>
        </article>
      </div>

      <div v-else class="empty">
        <div class="empty__title">这一天这条线路没有可售车次</div>
        <div>换个日期，或确认出发/到达站是否为同一运营窗口内的车站。</div>
      </div>
    </section>

    <section v-else class="guide">
      <div class="guide__item">
        <strong>1</strong>
        <div>
          <b>先说一句或选站</b>
          <span>按着蓝色按钮说，松手自动填好出发、到达和日期</span>
        </div>
      </div>
      <div class="guide__item">
        <strong>2</strong>
        <div>
          <b>看余票和票价</b>
          <span>售罄或没配票价的席别会置灰，点不动</span>
        </div>
      </div>
      <div class="guide__item">
        <strong>3</strong>
        <div>
          <b>选乘车人下单支付</b>
          <span>15 分钟内没支付，座位会自动退回</span>
        </div>
      </div>
    </section>

    <!-- 确认订单 -->
    <el-dialog v-model="booking.visible" title="确认订单" width="520px" destroy-on-close>
      <div v-if="booking.train" class="booking-sum">
        <div class="booking-sum__train">
          <span class="train-card__no">{{ booking.train.trainNo }}</span>
          <span class="muted">{{ booking.train.fromStation }} → {{ booking.train.toStation }}</span>
        </div>
        <div class="booking-sum__grid">
          <div><span class="muted">出发日期</span><b>{{ query.travelDate }}</b></div>
          <div><span class="muted">时刻</span><b>{{ booking.train.departTime }} → {{ booking.train.arriveTime }}</b></div>
          <div><span class="muted">席别</span><b>{{ booking.seat?.seatName }}</b></div>
          <div><span class="muted">票价</span><b class="accent">¥{{ booking.seat?.price }}</b></div>
        </div>
      </div>

      <el-form label-position="top" style="margin-top: 6px">
        <el-form-item label="乘车人">
          <el-select
            v-model="booking.passengerId"
            placeholder="选择乘车人"
            size="large"
            style="width: 100%"
            :loading="passengerLoading"
            no-data-text="还没有乘车人，先去添加"
          >
            <el-option
              v-for="p in passengers"
              :key="p.id"
              :label="`${p.passengerName}（${typeText(p.passengerType)}）`"
              :value="p.id"
            >
              <span>{{ p.passengerName }}</span>
              <span class="option-hint mono">{{ p.idCard }}</span>
            </el-option>
          </el-select>
          <div class="booking-tip">
            没有乘车人？<router-link to="/passengers" class="link">去乘车人页面添加</router-link>
          </div>
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="booking.visible = false">取消</el-button>
        <el-button type="primary" :loading="booking.submitting" @click="submitOrder">提交订单</el-button>
      </template>
    </el-dialog>

    <!-- 站名没拿准时先让用户点一下，老人分不清「咸阳」和「咸阳秦都」 -->
    <el-dialog v-model="stationDialog.visible" title="先确认站名" width="560px" destroy-on-close>
      <div class="station-confirm__tip">这句话里的站名我拿不太准，您点一下要去的站：</div>

      <div class="station-confirm__group">
        <div class="station-confirm__label">出发站</div>
        <div class="station-confirm__cands">
          <button
            v-for="c in stationDialog.from"
            :key="`from-${c.stationName}`"
            class="station-cand"
            :class="{ 'is-picked': stationDialog.pickedFrom === c.stationName }"
            @click="stationDialog.pickedFrom = c.stationName"
          >
            <b>{{ c.stationName }}</b>
            <span>{{ c.city }}<i v-if="c.hasTrain === false">这条路没车</i></span>
          </button>
        </div>
      </div>

      <div class="station-confirm__group">
        <div class="station-confirm__label">到达站</div>
        <div class="station-confirm__cands">
          <button
            v-for="c in stationDialog.to"
            :key="`to-${c.stationName}`"
            class="station-cand"
            :class="{ 'is-picked': stationDialog.pickedTo === c.stationName }"
            @click="stationDialog.pickedTo = c.stationName"
          >
            <b>{{ c.stationName }}</b>
            <span>{{ c.city }}<i v-if="c.hasTrain === false">这条路没车</i></span>
          </button>
        </div>
      </div>

      <template #footer>
        <el-button @click="stationDialog.visible = false">改成自己选</el-button>
        <el-button type="primary" :loading="stationDialog.loading" @click="applyStations">就按这两个站查</el-button>
      </template>
    </el-dialog>

    <!-- 识别不到时给一条活路：打字说同一句话 -->
    <el-dialog v-model="fallback.visible" title="打成一句话也一样" width="520px" destroy-on-close>
      <div class="fallback__tip">比如：我要从西安北到北京西，明天上午走，二等座</div>
      <el-input
        v-model="fallback.text"
        type="textarea"
        :rows="3"
        maxlength="120"
        show-word-limit
        placeholder="在这里写您想怎么走"
      />
      <div v-if="fallback.error" class="fallback__error">{{ fallback.error }}</div>
      <template #footer>
        <el-button @click="fallback.visible = false">取消</el-button>
        <el-button type="primary" :loading="fallback.loading" @click="submitFallback">查车次</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { orderApi, passengerApi, ticketApi, voiceApi } from '../api'
import { useRecorder } from '../composables/useRecorder'

const router = useRouter()
const route = useRoute()

const stations = ref([])
const stationsLoading = ref(false)
const query = reactive({ fromStation: '', toStation: '', travelDate: today() })

const trains = ref([])
const searching = ref(false)
const searched = ref(false)

const passengers = ref([])
const passengerLoading = ref(false)

const booking = reactive({ visible: false, train: null, seat: null, passengerId: null, submitting: false })

const voiceSamples = [
  '从西安北到北京西，明天上午走',
  '后天从宝鸡到西安，最早的一趟',
  '今晚去北京，两个人'
]

const hotRoutes = [
  { from: '西安北', to: '北京西' },
  { from: '西安北', to: '上海虹桥' },
  { from: '北京西', to: '广州南' },
  { from: '上海虹桥', to: '南京南' },
  { from: '成都东', to: '重庆北' },
  { from: '广州南', to: '长沙南' }
]

/* ---------------- 日期条 ---------------- */
const weekNames = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const dateStrip = computed(() => {
  const list = []
  const base = new Date()
  for (let i = 0; i < 7; i++) {
    const d = new Date(base.getFullYear(), base.getMonth(), base.getDate() + i)
    list.push({
      value: toISO(d),
      top: i === 0 ? '今天' : `${d.getMonth() + 1}/${d.getDate()}`,
      sub: weekNames[d.getDay()]
    })
  }
  return list
})

/* ---------------- 语音 ---------------- */
const recorder = useRecorder()
const talkState = ref('idle') // idle | recording | recognizing | thinking
const heardText = ref('')
const heardSpeech = ref('')

const stationDialog = reactive({
  visible: false,
  loading: false,
  from: [],
  to: [],
  pickedFrom: '',
  pickedTo: ''
})

const fallback = reactive({ visible: false, text: '', loading: false, error: '' })

const talkLabel = computed(() => {
  if (talkState.value === 'recording') return '正在听…松开结束'
  if (talkState.value === 'recognizing') return '正在认字…'
  if (talkState.value === 'thinking') return '正在查车次…'
  return '按住说话'
})

const talkHint = computed(() => {
  if (talkState.value === 'recording') return `已经录了 ${recorder.seconds.value} 秒，说完松手`
  if (talkState.value === 'recognizing') return '马上就好'
  if (talkState.value === 'thinking') return '在查这条线路有没有票'
  return '按住不放，说一句话（最长 20 秒）'
})

async function startTalk() {
  if (talkState.value !== 'idle') return
  try {
    await recorder.start()
    if (recorder.phase.value === 'RECORDING') {
      talkState.value = 'recording'
    } else {
      talkState.value = 'idle'
      ElMessage.warning('手指松得太快了，按住多说一会儿')
    }
  } catch (e) {
    talkState.value = 'idle'
    fallback.error = e?.message || '没拿到麦克风权限'
    openFallback()
  }
}

async function stopTalk() {
  if (talkState.value !== 'recording') {
    if (recorder.phase.value === 'STARTING') recorder.cancel()
    return
  }

  const audio = await recorder.stop()
  talkState.value = 'idle'
  if (!audio) {
    ElMessage.warning('说话太短了，按住多说一会儿')
    return
  }

  talkState.value = 'recognizing'
  try {
    const form = new FormData()
    form.append('audio', audio.blob, 'voice.wav')
    form.append('dialect', 'auto')
    const asr = await voiceApi.recognize(form)
    const text = (asr?.rawText || '').trim()
    if (!text) throw new Error('没听清，请再说一遍')
    await handleHeard(text)
  } catch (e) {
    talkState.value = 'idle'
    fallback.error = e?.message || '识别失败，可以打字说同一句话'
    openFallback()
  }
}

async function handleHeard(text) {
  heardText.value = text
  heardSpeech.value = ''
  talkState.value = 'thinking'
  try {
    const data = await voiceApi.interpret({
      text,
      todayHint: today(),
      lastUsedFrom: localStorage.getItem('sct_last_from') || undefined
    })
    applyVoiceResult(data)
  } catch {
    talkState.value = 'idle'
    fallback.text = text
    openFallback()
    return
  }
  talkState.value = 'idle'
}

function applyVoiceResult(data) {
  if (!data) return
  const intent = data.intent || {}
  if (intent.fromStation || intent.toStation || intent.travelDate) {
    if (intent.fromStation) query.fromStation = intent.fromStation
    if (intent.toStation) query.toStation = intent.toStation
    if (intent.travelDate) query.travelDate = intent.travelDate
  }
  heardSpeech.value = data.speech || ''

  if (data.needStationConfirm) {
    stationDialog.from = data.stationCandidates?.from || []
    stationDialog.to = data.stationCandidates?.to || []
    stationDialog.pickedFrom = stationDialog.from[0]?.stationName || ''
    stationDialog.pickedTo = stationDialog.to[0]?.stationName || ''
    stationDialog.visible = true
    return
  }

  if (data.emptyReason) {
    searched.value = false
    ElMessage.warning(data.speech || '这条线路暂时查不到车次')
    return
  }

  if (intent.fromStation) localStorage.setItem('sct_last_from', intent.fromStation)
  const first = data.trains?.[0]
  if (first) {
    query.fromStation = first.fromStation || query.fromStation
    query.toStation = first.toStation || query.toStation
  }
  doSearch()
}

async function applyStations() {
  stationDialog.loading = true
  try {
    const data = await voiceApi.interpret({
      text: heardText.value,
      todayHint: today(),
      fromStation: stationDialog.pickedFrom || undefined,
      toStation: stationDialog.pickedTo || undefined
    })
    stationDialog.visible = false
    applyVoiceResult(data)
  } finally {
    stationDialog.loading = false
  }
}

function openFallback() {
  fallback.visible = true
  fallback.error = fallback.error || ''
}

async function submitFallback() {
  const text = fallback.text.trim()
  if (!text) {
    fallback.error = '先写一句您想怎么走'
    return
  }
  fallback.loading = true
  fallback.error = ''
  try {
    await handleHeard(text)
    if (!stationDialog.visible) fallback.visible = false
  } finally {
    fallback.loading = false
  }
}

function askByText(text) {
  fallback.text = text
  fallback.visible = false
  handleHeard(text)
}

function resetVoice() {
  heardText.value = ''
  heardSpeech.value = ''
  talkState.value = 'idle'
}

/* ---------------- 查票 ---------------- */
function today() {
  return toISO(new Date())
}

function toISO(date) {
  const p = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())}`
}

function durationText(minutes) {
  if (minutes == null) return ''
  const h = Math.floor(minutes / 60)
  const m = minutes % 60
  return h ? `历时 ${h} 小时 ${m} 分` : `历时 ${m} 分`
}

function seatDisabled(seat) {
  return seat.remain <= 0 || seat.price == null
}

function typeText(type) {
  return { 1: '成人', 2: '学生', 3: '儿童' }[type] || '成人'
}

function swapStations() {
  const from = query.fromStation
  query.fromStation = query.toStation
  query.toStation = from
}

function pickDate(value) {
  query.travelDate = value
}

function pickRoute(r) {
  query.fromStation = r.from
  query.toStation = r.to
  doSearch()
}

async function loadStations() {
  stationsLoading.value = true
  try {
    stations.value = (await ticketApi.stations()) || []
  } finally {
    stationsLoading.value = false
  }
}

async function doSearch() {
  if (!query.fromStation || !query.toStation) {
    ElMessage.warning('请先选择出发站和到达站')
    return
  }
  if (query.fromStation === query.toStation) {
    ElMessage.warning('出发站与到达站不能相同')
    return
  }

  searching.value = true
  searched.value = true
  try {
    trains.value =
      (await ticketApi.search({
        fromStation: query.fromStation,
        toStation: query.toStation,
        travelDate: query.travelDate
      })) || []
  } finally {
    searching.value = false
  }
}

async function loadPassengers() {
  passengerLoading.value = true
  try {
    passengers.value = (await passengerApi.list()) || []
  } finally {
    passengerLoading.value = false
  }
}

async function openBooking(train, seat) {
  if (seatDisabled(seat)) return
  booking.train = train
  booking.seat = seat
  booking.passengerId = null
  booking.visible = true
  await loadPassengers()
}

async function submitOrder() {
  if (!booking.passengerId) {
    ElMessage.warning('请选择乘车人')
    return
  }

  booking.submitting = true
  try {
    const result = await orderApi.create({
      passengerId: booking.passengerId,
      trainNo: booking.train.trainNo,
      travelDate: query.travelDate,
      seatNo: booking.seat.seatNo,
      fromSeq: booking.train.fromSeq,
      toSeq: booking.train.toSeq
    })

    let orderNo = result?.orderNo
    let status = result?.status

    // UNKNOWN 表示本地事务还在跑，继续查两三次再决定去哪一页
    let tries = 0
    while (status === 'UNKNOWN' && orderNo && tries < 6) {
      await sleep(800)
      const detail = await orderApi.detail(orderNo)
      status = detail?.status
      orderNo = detail?.orderNo || orderNo
      tries += 1
    }

    if (!orderNo) {
      ElMessage.error(result?.message || '下单失败，请重试')
      return
    }

    booking.visible = false

    if (status === '已取消' || status === '失败') {
      ElMessage.error(result?.message || '占座失败，库存已回补')
      return
    }

    ElMessage.success(status === '已确认' ? '占座成功，去支付' : '订单已建，去收银台确认')
    router.push(`/checkout/${orderNo}`)
  } catch {
    // 拦截器已提示
  } finally {
    booking.submitting = false
  }
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

onMounted(async () => {
  await loadStations()
  // 从语音页/其他入口带参数过来时直接出结果
  if (route.query.fromStation && route.query.toStation) {
    query.fromStation = String(route.query.fromStation)
    query.toStation = String(route.query.toStation)
    if (route.query.travelDate) query.travelDate = String(route.query.travelDate)
    doSearch()
  }
})

onBeforeUnmount(() => {
  recorder.cancel()
})
</script>

<style scoped>
.search-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

/* ---------- 语音购票 ---------- */
.voice-hero {
  display: grid;
  grid-template-columns: 1fr 260px;
  gap: 24px;
  align-items: center;
  padding: 24px 28px;
  border-radius: 16px;
  border: 1px solid #dbe8ff;
  background: linear-gradient(120deg, #eef4ff 0%, #f7fbff 60%, #ffffff 100%);
}

.voice-hero__badge {
  display: inline-block;
  font-size: 12px;
  font-weight: 700;
  color: var(--brand);
  background: #e2ecff;
  border-radius: 999px;
  padding: 3px 12px;
  letter-spacing: 0.5px;
}

.voice-hero h2 {
  margin: 10px 0 8px;
  font-size: 24px;
  letter-spacing: 0.3px;
}

.voice-hero p {
  margin: 0;
  font-size: 14px;
  line-height: 1.8;
  color: var(--ink-2);
  max-width: 620px;
}

.voice-hero__samples {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 14px;
}

.sample-chip {
  border: 1px solid #d8e5ff;
  background: #fff;
  color: var(--ink-2);
  font-size: 13px;
  border-radius: 999px;
  padding: 7px 14px;
  cursor: pointer;
  transition: all 0.16s;
}

.sample-chip:hover {
  border-color: var(--brand);
  color: var(--brand);
}

.voice-hero__right {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.talk-btn {
  width: 100%;
  height: 76px;
  border: none;
  border-radius: 999px;
  background: linear-gradient(135deg, #1657d6, #2f86ff);
  color: #fff;
  font-size: 21px;
  font-weight: 700;
  letter-spacing: 1px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  cursor: pointer;
  box-shadow: 0 10px 24px rgba(22, 87, 214, 0.32);
  transition: transform 0.12s, box-shadow 0.18s, background 0.18s;
  user-select: none;
  touch-action: none;
}

.talk-btn .el-icon {
  font-size: 26px;
}

.talk-btn:hover {
  box-shadow: 0 14px 30px rgba(22, 87, 214, 0.4);
}

.talk-btn:active {
  transform: scale(0.985);
}

.talk-btn.is-recording {
  background: linear-gradient(135deg, #ff5a3c, #ff8f4d);
  box-shadow: 0 10px 26px rgba(255, 90, 60, 0.38);
  animation: talk-pulse 1.2s ease-in-out infinite;
}

.talk-btn.is-busy {
  opacity: 0.75;
  cursor: progress;
}

@keyframes talk-pulse {
  0%, 100% { transform: scale(1); }
  50% { transform: scale(1.015); }
}

.talk-hint {
  font-size: 12.5px;
  color: var(--muted);
  text-align: center;
  min-height: 18px;
}

.talk-typing {
  border: none;
  background: none;
  color: var(--brand);
  font-size: 12.5px;
  text-decoration: underline;
  cursor: pointer;
}

/* ---------- 听到的话 ---------- */
.heard-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 12px 18px;
  border-radius: 12px;
  background: #f0f7ff;
  border: 1px solid #d9e8ff;
}

.heard-strip__main {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
  font-size: 14px;
}

.heard-strip__label {
  font-size: 12px;
  color: var(--muted);
  border: 1px solid #cfe0ff;
  border-radius: 6px;
  padding: 1px 6px;
}

.heard-strip__speech {
  color: var(--brand-dark);
  font-size: 13px;
}

.heard-strip__again {
  border: 1px solid #cfe0ff;
  background: #fff;
  color: var(--brand);
  border-radius: 999px;
  padding: 6px 14px;
  font-size: 13px;
  cursor: pointer;
  white-space: nowrap;
}

/* ---------- 查票面板 ---------- */
.query-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--shadow-sm);
  padding: 20px 24px 18px;
}

.query-row {
  display: grid;
  grid-template-columns: 1fr 46px 1fr 148px;
  gap: 14px;
  align-items: end;
}

.query-field label {
  display: block;
  font-size: 13px;
  color: var(--muted);
  margin-bottom: 6px;
}

.query-swap {
  height: 42px;
  border-radius: 50%;
  border: 1px solid var(--line);
  background: #fff;
  color: var(--brand);
  cursor: pointer;
  display: grid;
  place-items: center;
  transition: all 0.18s;
  margin-bottom: 1px;
}

.query-swap:hover {
  border-color: var(--brand);
  background: var(--brand-soft);
}

.query-btn {
  height: 42px;
  font-size: 15px;
  font-weight: 600;
}

.date-strip {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 18px;
  padding-bottom: 16px;
  border-bottom: 1px dashed var(--line);
}

.date-strip__label {
  font-size: 13px;
  color: var(--muted);
  white-space: nowrap;
}

.date-chips {
  display: flex;
  gap: 10px;
  overflow-x: auto;
  padding-bottom: 2px;
}

.date-chip {
  min-width: 92px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fff;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 3px;
  transition: all 0.16s;
}

.date-chip__top {
  font-size: 15px;
  font-weight: 700;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.date-chip__sub {
  font-size: 12px;
  color: var(--muted);
}

.date-chip:hover {
  border-color: #b9cdf6;
}

.date-chip.is-active {
  background: var(--brand);
  border-color: var(--brand);
  box-shadow: 0 6px 14px rgba(22, 87, 214, 0.26);
}

.date-chip.is-active .date-chip__top,
.date-chip.is-active .date-chip__sub {
  color: #fff;
}

.hot-routes {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 14px;
}

.hot-routes__label {
  font-size: 13px;
  color: var(--muted);
}

.route-chip {
  border: none;
  background: #f1f5fd;
  color: var(--ink-2);
  font-size: 13px;
  border-radius: 999px;
  padding: 7px 14px;
  cursor: pointer;
  transition: all 0.16s;
}

.route-chip:hover {
  background: var(--brand-soft);
  color: var(--brand);
}

/* ---------- 结果 ---------- */
.result-block {
  margin-top: 6px;
}

.guide {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 16px;
}

.guide__item {
  display: flex;
  gap: 12px;
  padding: 18px 20px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: 13px;
  color: var(--ink-2);
}

.guide__item strong {
  width: 26px;
  height: 26px;
  flex: 0 0 auto;
  border-radius: 50%;
  background: var(--brand-soft);
  color: var(--brand);
  display: grid;
  place-items: center;
  font-size: 14px;
}

.guide__item b {
  display: block;
  color: var(--ink);
  font-size: 14px;
  margin-bottom: 4px;
}

.option-hint {
  float: right;
  color: var(--muted);
  font-size: 12px;
  margin-left: 10px;
}

/* ---------- 弹窗内部 ---------- */
.booking-sum {
  background: #f7f9fe;
  border: 1px solid var(--line);
  border-radius: 12px;
  padding: 14px 16px;
  margin-bottom: 14px;
}

.booking-sum__train {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 10px;
}

.booking-sum__grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px 16px;
  font-size: 13px;
}

.booking-sum__grid span {
  display: block;
  font-size: 12px;
  margin-bottom: 2px;
}

.accent {
  color: var(--accent);
}

.booking-tip {
  margin-top: 8px;
  font-size: 12px;
  color: var(--muted);
}

.link {
  color: var(--brand);
  text-decoration: underline;
}

.station-confirm__tip {
  font-size: 14px;
  color: var(--ink-2);
  margin-bottom: 14px;
}

.station-confirm__group {
  margin-bottom: 14px;
}

.station-confirm__label {
  font-size: 12px;
  color: var(--muted);
  margin-bottom: 8px;
}

.station-confirm__cands {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.station-cand {
  min-width: 132px;
  text-align: left;
  border: 1px solid var(--line);
  background: #fff;
  border-radius: 10px;
  padding: 10px 14px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 3px;
  transition: all 0.16s;
}

.station-cand b {
  font-size: 15px;
  color: var(--ink);
}

.station-cand span {
  font-size: 12px;
  color: var(--muted);
}

.station-cand span i {
  color: #b45309;
  font-style: normal;
  margin-left: 6px;
}

.station-cand:hover,
.station-cand.is-picked {
  border-color: var(--brand);
  background: var(--brand-soft);
}

.fallback__tip {
  font-size: 13px;
  color: var(--muted);
  margin-bottom: 10px;
}

.fallback__error {
  margin-top: 10px;
  font-size: 12.5px;
  color: #b42318;
}

/* ---------- 响应式 ---------- */
@media (max-width: 1024px) {
  .voice-hero {
    grid-template-columns: 1fr;
  }
  .voice-hero__right {
    align-items: stretch;
  }
  .talk-btn {
    height: 68px;
  }
}

@media (max-width: 900px) {
  .query-row {
    grid-template-columns: 1fr;
  }
  .query-swap {
    transform: rotate(90deg);
    margin: 0 auto;
  }
  .guide {
    grid-template-columns: 1fr;
  }
}
</style>
