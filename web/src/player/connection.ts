import type { Playback } from '@/api'

export interface Stats {
  width: number
  height: number
  fps: number
  bitrateKbps: number
  droppedFrames: number
  /** WebRTC only. */
  lossPercent?: number
  jitterMs?: number
  roundTripMs?: number
  /** HLS only. */
  behindLiveSeconds?: number
}

/** One open video, whatever protocol carries it. */
export interface Connection {
  transport: 'WebRTC' | 'HLS'
  /** Resolves when the connection is lost. */
  ended: Promise<void>
  stats(): Promise<Stats | null>
  /** Continues with a new token without interruption. Absent if a new connection is needed. */
  renew?(playback: Playback): void
  close(): void
}

export const sleep = (ms: number, signal: AbortSignal) =>
  new Promise<void>((resolve, reject) => {
    signal.throwIfAborted()
    const abort = () => {
      clearTimeout(timer)
      reject(signal.reason)
    }
    const timer = setTimeout(() => {
      signal.removeEventListener('abort', abort)
      resolve()
    }, ms)
    signal.addEventListener('abort', abort, { once: true })
  })
