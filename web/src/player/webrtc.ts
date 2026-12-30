import type { Playback } from '@/api'
import { sleep, type Connection } from './connection'

const CONNECT_TIMEOUT = 5_000
const FIRST_FRAME_TIMEOUT = 12_000
const INTERRUPTED_TIMEOUT = 3_000
const SILENCE_TIMEOUT = 10_000
const CHECK_INTERVAL = 1_000
const BROKEN = new Set<RTCPeerConnectionState>(['disconnected', 'failed', 'closed'])

interface Sample {
  at: number
  bytes: number
  packets: number
  lost: number
  decoded: number
}

/** Opens a camera with WHEP, the standard way to receive WebRTC over HTTP. */
export async function openWebRtc(video: HTMLVideoElement, playback: Playback, signal: AbortSignal): Promise<Connection> {
  const peer = new RTCPeerConnection()
  const authorization = { Authorization: `Bearer ${playback.token}` }
  let resource: string | null = null
  let stream: MediaStream | null = null
  let closed = false

  const close = () => {
    if (closed) return
    closed = true
    // A connected peer says goodbye itself.
    const connected = peer.connectionState === 'connected'
    peer.close()
    if (stream && video.srcObject === stream) video.srcObject = null
    if (resource && !connected) {
      void fetch(resource, { method: 'DELETE', headers: authorization, keepalive: true }).catch(() => {})
    }
  }

  const inbound = async () => {
    for (const report of (await peer.getStats()).values()) {
      if (report.type === 'inbound-rtp' && report.kind === 'video') return report as RTCInboundRtpStreamStats
    }
    return null
  }

  try {
    const { receiver } = peer.addTransceiver('video', { direction: 'recvonly' })
    stream = new MediaStream([receiver.track])
    await peer.setLocalDescription(await peer.createOffer())
    await gatherCandidates(peer, signal)

    const response = await fetch(playback.whepUrl, {
      method: 'POST',
      headers: { ...authorization, 'Content-Type': 'application/sdp' },
      body: peer.localDescription!.sdp,
      signal,
    })
    if (response.status !== 201) throw new Error(`WHEP answered ${response.status}`)
    resource = response.headers.get('Location')
    await peer.setRemoteDescription({ type: 'answer', sdp: await response.text() })

    // The old picture stays on screen until this connection has one of its own.
    const connectDeadline = performance.now() + CONNECT_TIMEOUT
    const deadline = performance.now() + FIRST_FRAME_TIMEOUT
    let packets = 0
    let lastPacket = performance.now()
    for (;;) {
      const report = await inbound()
      if (report?.framesDecoded) break
      const blocked = peer.connectionState !== 'connected' && performance.now() > connectDeadline
      if (blocked || BROKEN.has(peer.connectionState)) throw new Error('WebRTC is blocked')
      if (performance.now() > deadline) throw new Error('No picture over WebRTC')
      const received = report?.packetsReceived ?? 0
      if (received !== packets) {
        packets = received
        lastPacket = performance.now()
      } else if (packets > 0 && performance.now() - lastPacket > INTERRUPTED_TIMEOUT) {
        // The media server hangs up without a message when it finds B-frames in the video.
        throw new Error('The video stopped before the first picture')
      }
      await sleep(200, signal)
    }
    video.srcObject = stream
    void video.play().catch(() => {})
  } catch (error) {
    close()
    throw error
  }

  let previous: Sample | null = null

  return {
    transport: 'WebRTC',
    ended: watch(peer, inbound, () => closed),
    close,
    async stats() {
      const report = await inbound()
      if (!report) return null
      const pair = [...(await peer.getStats()).values()].find(
        (entry) => entry.type === 'candidate-pair' && entry.nominated && entry.state === 'succeeded',
      )
      const now: Sample = {
        at: report.timestamp,
        bytes: report.bytesReceived ?? 0,
        packets: report.packetsReceived ?? 0,
        lost: report.packetsLost ?? 0,
        decoded: report.framesDecoded ?? 0,
      }
      const before = previous ?? now
      previous = now
      const seconds = (now.at - before.at) / 1000
      const lost = Math.max(0, now.lost - before.lost)
      const expected = lost + now.packets - before.packets
      return {
        width: report.frameWidth ?? 0,
        height: report.frameHeight ?? 0,
        fps: seconds > 0 ? (now.decoded - before.decoded) / seconds : 0,
        bitrateKbps: seconds > 0 ? ((now.bytes - before.bytes) * 8) / seconds / 1000 : 0,
        droppedFrames: report.framesDropped ?? 0,
        lossPercent: expected > 0 ? (lost / expected) * 100 : 0,
        jitterMs: (report.jitter ?? 0) * 1000,
        roundTripMs: pair?.currentRoundTripTime === undefined ? undefined : pair.currentRoundTripTime * 1000,
      }
    },
  }
}

/** The offer is sent in one piece, so it has to contain the addresses of this browser. */
async function gatherCandidates(peer: RTCPeerConnection, signal: AbortSignal) {
  const deadline = performance.now() + 1_000
  while (peer.iceGatheringState !== 'complete' && performance.now() < deadline) {
    await sleep(20, signal)
  }
}

/** Resolves when no packets arrive any more, which also covers every way a connection can break. */
async function watch(
  peer: RTCPeerConnection,
  inbound: () => Promise<RTCInboundRtpStreamStats | null>,
  isClosed: () => boolean,
) {
  let packets = -1
  let lastProgress = performance.now()
  while (!isClosed() && peer.connectionState !== 'failed' && peer.connectionState !== 'closed') {
    const received = (await inbound())?.packetsReceived ?? 0
    if (received !== packets) {
      packets = received
      lastProgress = performance.now()
    } else if (performance.now() - lastProgress > SILENCE_TIMEOUT) {
      return
    }
    await new Promise((resolve) => setTimeout(resolve, CHECK_INTERVAL))
  }
}
