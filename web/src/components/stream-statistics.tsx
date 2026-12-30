import type { Camera } from '@/api'
import type { PlayerState } from '@/player/player'

export function StreamStatistics({ camera, player }: { camera: Camera; player: PlayerState }) {
  const { video } = camera
  const { stats } = player
  const viewer: [string, string | undefined][] = stats
    ? [
        ['Protocol', player.transport ?? undefined],
        ['Frame rate', `${Math.round(stats.fps)} fps`],
        ['Bitrate', bitrate(stats.bitrateKbps)],
        ['Dropped frames', String(stats.droppedFrames)],
        ['Packet loss', stats.lossPercent === undefined ? undefined : `${stats.lossPercent.toFixed(1)} %`],
        ['Jitter', milliseconds(stats.jitterMs)],
        ['Round trip', milliseconds(stats.roundTripMs)],
        ['Behind live', stats.behindLiveSeconds === undefined ? undefined : `${stats.behindLiveSeconds.toFixed(1)} s`],
      ]
    : []
  const source: [string, string | undefined][] = [
    ['Protocol', camera.protocol],
    ['Picture', video?.width ? `${video.width} x ${video.height}` : undefined],
    ['Codec', video?.codec ?? undefined],
    ['Bitrate', video ? bitrate(video.bitrateKbps) : undefined],
    ['Viewers', video ? String(video.viewers) : undefined],
    ['Lost connections', String(camera.reconnects)],
    [camera.status === 'LIVE' ? 'Live since' : 'Status since', new Date(camera.since).toLocaleTimeString()],
  ]
  return (
    <div className="grid grid-cols-2 gap-6 border-t p-3 text-sm">
      <Figures title="Camera to server" rows={source} />
      <Figures title="Server to you" rows={viewer} empty="No video is playing." />
    </div>
  )
}

function Figures({ title, rows, empty }: { title: string; rows: [string, string | undefined][]; empty?: string }) {
  return (
    <section>
      <h3 className="font-medium">{title}</h3>
      {rows.length === 0 && <p className="mt-1.5 text-muted-foreground">{empty}</p>}
      <dl className="mt-1.5 grid gap-1">
        {rows.map(
          ([label, value]) =>
            value !== undefined && (
              <div key={label} className="flex justify-between gap-2">
                <dt className="text-muted-foreground">{label}</dt>
                <dd className="text-right tabular-nums">{value}</dd>
              </div>
            ),
        )}
      </dl>
    </section>
  )
}

const bitrate = (kbps: number) => (kbps >= 1000 ? `${(kbps / 1000).toFixed(1)} Mbit/s` : `${Math.round(kbps)} kbit/s`)

const milliseconds = (value: number | undefined) => (value === undefined ? undefined : `${Math.round(value)} ms`)
