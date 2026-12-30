import { api, serverNow, type Playback } from '@/api'
import { sleep, type Connection, type Stats } from './connection'
import { openHls } from './hls'
import { openWebRtc } from './webrtc'

export interface PlayerState {
  playing: boolean
  transport: Connection['transport'] | null
  stats: Stats | null
  /** Failed attempts in a row. */
  failures: number
}

export const initialPlayerState: PlayerState = { playing: false, transport: null, stats: null, failures: 0 }

const STATS_INTERVAL = 2_000
const RENEW_BEFORE = 60_000
const MAX_RETRY_DELAY = 15_000
/** A WebRTC connection that ends sooner than this is not usable, for example because of B-frames. */
const TOO_SHORT = 15_000

/**
 * Shows a live camera in a video element and keeps it there: WebRTC first, HLS if that does not
 * work, and a new connection whenever one is lost. Returns a function that ends it.
 */
export function play(video: HTMLVideoElement, cameraId: string, onChange: (state: PlayerState) => void) {
  const controller = new AbortController()
  const { signal } = controller
  let state = initialPlayerState
  let connection: Connection | null = null
  let webRtcWorks = 'RTCPeerConnection' in window

  const update = (change: Partial<PlayerState>) => {
    if (signal.aborted) return
    state = { ...state, ...change }
    onChange(state)
  }

  const connect = async (playback: Playback): Promise<Connection> => {
    if (webRtcWorks) {
      try {
        return await openWebRtc(video, playback, signal)
      } catch {
        signal.throwIfAborted()
        webRtcWorks = false
      }
    }
    return openHls(video, playback, signal)
  }

  const reportStats = async (current: Connection, stop: AbortSignal) => {
    while (!stop.aborted) {
      const stats = await current.stats()
      if (!stop.aborted) update({ stats })
      await sleep(STATS_INTERVAL, stop)
    }
  }

  /** Plays until the connection is lost, or until its token has to be replaced by a new connection. */
  const hold = async (current: Connection, playback: Playback) => {
    const done = new AbortController()
    const stop = AbortSignal.any([signal, done.signal])
    void reportStats(current, stop).catch(() => {})
    try {
      for (let active = playback; ; ) {
        const lifetime = Date.parse(active.expiresAt) - serverNow() - RENEW_BEFORE
        const outcome = await Promise.race([
          current.ended.then(() => 'ended' as const),
          sleep(Math.max(lifetime, RENEW_BEFORE / 2), stop).then(() => 'renew' as const),
        ])
        if (outcome === 'ended' || !current.renew) return outcome
        active = await api.playback(cameraId, signal)
        current.renew(active)
      }
    } finally {
      done.abort()
    }
  }

  const run = async () => {
    for (;;) {
      try {
        const playback = await api.playback(cameraId, signal)
        const next = await connect(playback)
        connection?.close()
        connection = next
        if (signal.aborted) return
        const startedAt = performance.now()
        update({ playing: true, transport: next.transport, failures: 0 })
        if ((await hold(next, playback)) === 'renew') continue
        if (next.transport === 'WebRTC' && performance.now() - startedAt < TOO_SHORT) webRtcWorks = false
      } catch {
        if (signal.aborted) return
      }
      connection?.close()
      connection = null
      update({ playing: false, stats: null, failures: state.failures + 1 })
      await sleep(Math.min(1_000 * 2 ** (state.failures - 1), MAX_RETRY_DELAY), signal)
    }
  }

  void run()
    .catch(() => {})
    .finally(() => connection?.close())

  return () => {
    controller.abort()
    connection?.close()
  }
}
