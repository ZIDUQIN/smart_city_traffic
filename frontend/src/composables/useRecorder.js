import { onBeforeUnmount, ref } from 'vue'

/**
 * 按住说话录音器：AudioWorklet 收原始 PCM，松手后统一重采样成后端认的 16k/单声道/16bit WAV。
 * 后端 VoiceController.checkWav 会校验格式，所以这里转换不能省。
 */
export function useRecorder({ workletUrl = '/js/pcm-worklet.js', maxSeconds = 20 } = {}) {
  const phase = ref('IDLE') // IDLE | STARTING | RECORDING
  const seconds = ref(0)

  let rec = null
  let timer = null
  let startedAt = 0
  let wantStop = false

  function setPhase(next) {
    phase.value = next
  }

  function release() {
    const current = rec
    rec = null
    if (timer) {
      clearInterval(timer)
      timer = null
    }
    seconds.value = 0
    if (!current) return
    try {
      current.node.port.onmessage = null
      current.source.disconnect()
      current.node.disconnect()
    } catch {
      /* 忽略 */
    }
    try {
      current.stream.getTracks().forEach((track) => track.stop())
    } catch {
      /* 忽略 */
    }
    try {
      current.ctx.close()
    } catch {
      /* 忽略 */
    }
  }

  async function start() {
    if (phase.value === 'RECORDING' || phase.value === 'STARTING') return
    if (!window.isSecureContext) {
      throw new Error('当前地址不能录音，请用 localhost 打开或直接打字')
    }

    wantStop = false
    setPhase('STARTING')
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true }
    })
    const ctx = new (window.AudioContext || window.webkitAudioContext)()
    await ctx.audioWorklet.addModule(workletUrl)
    const source = ctx.createMediaStreamSource(stream)
    const node = new AudioWorkletNode(ctx, 'pcm-processor')
    const chunks = []
    node.port.onmessage = (event) => chunks.push(event.data)
    source.connect(node)

    rec = { stream, ctx, node, source, chunks, rate: ctx.sampleRate }
    startedAt = Date.now()
    seconds.value = 0
    setPhase('RECORDING')
    timer = setInterval(() => {
      if (phase.value !== 'RECORDING') {
        clearInterval(timer)
        timer = null
        return
      }
      seconds.value = Math.floor((Date.now() - startedAt) / 1000)
      if (seconds.value >= maxSeconds) stop()
    }, 200)

    if (wantStop) {
      wantStop = false
      return stop()
    }
    return null
  }

  /** 松手调用：返回 { blob, durationMs }，太短或没录到返回 null */
  async function stop() {
    if (phase.value === 'STARTING') {
      wantStop = true
      return null
    }
    if (phase.value !== 'RECORDING') return null

    const current = rec
    const durationMs = Date.now() - startedAt
    release()
    setPhase('IDLE')
    if (!current || durationMs < 1000) return null

    const blob = encodeWav(current.chunks, current.rate)
    if (!blob) return null
    return { blob, durationMs }
  }

  function cancel() {
    if (phase.value === 'STARTING') {
      wantStop = true
    }
    release()
    if (phase.value === 'RECORDING') setPhase('IDLE')
  }

  onBeforeUnmount(() => cancel())

  return { phase, seconds, start, stop, cancel }
}

/** 合帧 -> 下采样到 16k -> Int16 -> 44 字节 WAV 头 */
export function encodeWav(chunks, rate) {
  try {
    let total = 0
    for (const chunk of chunks) total += chunk.length
    if (!total) return null

    const merged = new Float32Array(total)
    let offset = 0
    for (const chunk of chunks) {
      merged.set(chunk, offset)
      offset += chunk.length
    }

    const targetRate = 16000
    const ratio = rate / targetRate
    const outLen = Math.max(1, Math.floor(total / ratio))
    const pcm = new Int16Array(outLen)
    for (let s = 0; s < outLen; s++) {
      const start = Math.floor(s * ratio)
      const end = Math.min(total, Math.floor((s + 1) * ratio))
      let sum = 0
      let count = 0
      for (let j = start; j < end; j++) {
        sum += merged[j]
        count++
      }
      let sample = count ? sum / count : 0
      sample = Math.max(-1, Math.min(1, sample))
      pcm[s] = sample < 0 ? sample * 0x8000 : sample * 0x7fff
    }

    const dataBytes = pcm.length * 2
    const buffer = new ArrayBuffer(44 + dataBytes)
    const view = new DataView(buffer)
    writeAscii(view, 0, 'RIFF')
    view.setUint32(4, 36 + dataBytes, true)
    writeAscii(view, 8, 'WAVE')
    writeAscii(view, 12, 'fmt ')
    view.setUint32(16, 16, true)
    view.setUint16(20, 1, true)
    view.setUint16(22, 1, true)
    view.setUint32(24, targetRate, true)
    view.setUint32(28, targetRate * 2, true)
    view.setUint16(32, 2, true)
    view.setUint16(34, 16, true)
    writeAscii(view, 36, 'data')
    view.setUint32(40, dataBytes, true)
    new Int16Array(buffer, 44, pcm.length).set(pcm)

    return new Blob([buffer], { type: 'audio/wav' })
  } catch {
    return null
  }
}

function writeAscii(view, offset, text) {
  for (let i = 0; i < text.length; i++) {
    view.setUint8(offset + i, text.charCodeAt(i))
  }
}
