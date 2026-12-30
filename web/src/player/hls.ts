import type { Playback } from '@/api'
import type { Connection } from './connection'

const FIRST_FRAME_TIMEOUT = 20_000

/** Opens a camera with HLS: a few seconds behind, but it plays wherever web pages load. */
export async function openHls(video: HTMLVideoElement, playback: Playback, signal: AbortSignal): Promise<Connection> {
  // The library is large and most viewers never need it.
  const { default: Hls } = await import('hls.js')
  signal.throwIfAborted()
  if (!Hls.isSupported()) throw new Error('This browser cannot play HLS')

  let token = playback.token
  let receivedBytes = 0
  const hls = new Hls({
    lowLatencyMode: false,
    liveSyncDurationCount: 2,
    liveMaxLatencyDurationCount: 6,
    maxLiveSyncPlaybackRate: 1.2,
    backBufferLength: 10,
    xhrSetup: (request) => request.setRequestHeader('Authorization', `Bearer ${token}`),
  })
  hls.on(Hls.Events.FRAG_LOADED, (_, data) => {
    receivedBytes += data.frag.stats.total
  })
  let recovered = false
  const ended = new Promise<void>((resolve) => {
    hls.on(Hls.Events.ERROR, (_, data) => {
      if (!data.fatal) return
      if (data.type === Hls.ErrorTypes.MEDIA_ERROR && !recovered) {
        recovered = true
        hls.recoverMediaError()
      } else {
        resolve()
      }
    })
  })

  try {
    await new Promise<void>((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error('No picture over HLS')), FIRST_FRAME_TIMEOUT)
      const settle = (action: () => void) => () => {
        clearTimeout(timer)
        action()
      }
      signal.addEventListener('abort', settle(() => reject(signal.reason)), { once: true })
      video.addEventListener('loadeddata', settle(resolve), { once: true })
      void ended.then(settle(() => reject(new Error('HLS failed'))))
      // A WebRTC stream that is still attached would win over the HLS source.
      video.srcObject = null
      hls.loadSource(playback.hlsUrl)
      hls.attachMedia(video)
    })
    void video.play().catch(() => {})
  } catch (error) {
    hls.destroy()
    throw error
  }

  let previous: { at: number; bytes: number; frames: number } | null = null

  return {
    transport: 'HLS',
    ended,
    close: () => hls.destroy(),
    renew: (next) => {
      token = next.token
    },
    async stats() {
      const quality = video.getVideoPlaybackQuality()
      const now = { at: performance.now(), bytes: receivedBytes, frames: quality.totalVideoFrames }
      const before = previous ?? now
      previous = now
      const seconds = (now.at - before.at) / 1000
      return {
        width: video.videoWidth,
        height: video.videoHeight,
        fps: seconds > 0 ? (now.frames - before.frames) / seconds : 0,
        bitrateKbps: seconds > 0 ? ((now.bytes - before.bytes) * 8) / seconds / 1000 : 0,
        droppedFrames: quality.droppedVideoFrames,
        behindLiveSeconds: hls.latency,
      }
    },
  }
}
