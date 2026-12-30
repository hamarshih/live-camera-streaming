import { useEffect, useRef, useState, type ReactNode } from 'react'
import { ActivityIcon, CameraIcon, LoaderCircleIcon, MaximizeIcon, PlayIcon, SquareIcon, Trash2Icon } from 'lucide-react'
import { toast } from 'sonner'
import { api, serverNow, type Camera } from '@/api'
import { StreamStatistics } from '@/components/stream-statistics'
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import { Button } from '@/components/ui/button'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { initialPlayerState, play } from '@/player/player'
import { saveSnapshot } from '@/player/snapshot'

interface Props {
  camera: Camera
  canManage: boolean
  onChanged: (camera: Camera) => void
  onRemoved: (id: string) => void
}

const STATUS = {
  LIVE: { label: 'Live', color: 'bg-live' },
  CONNECTING: { label: 'Connecting', color: 'bg-waiting' },
  RECONNECTING: { label: 'Reconnecting', color: 'bg-waiting' },
  STOPPED: { label: 'Stopped', color: 'bg-muted-foreground' },
}

export function CameraTile({ camera, canManage, onChanged, onRemoved }: Props) {
  const tile = useRef<HTMLLIElement>(null)
  const video = useRef<HTMLVideoElement>(null)
  const visible = useVisible(tile)
  const [player, setPlayer] = useState(initialPlayerState)
  const [showStatistics, setShowStatistics] = useState(false)
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)

  const { id, name, status, since } = camera
  const live = status === 'LIVE'

  // `since` changes with every new connection to the camera, even one shorter than the polling interval.
  useEffect(() => {
    if (!live || !visible || !video.current) return
    const stop = play(video.current, id, setPlayer)
    return () => {
      stop()
      setPlayer(initialPlayerState)
    }
  }, [id, live, since, visible])

  const change = async (action: () => Promise<void>) => {
    setBusy(true)
    try {
      await action()
    } catch (error) {
      toast.error((error as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const toggle = () => change(async () => onChanged(await (camera.running ? api.stop(id) : api.start(id))))

  const remove = () =>
    change(async () => {
      await api.remove(id)
      onRemoved(id)
      toast.success(`${name} was removed.`)
    })

  const snapshot = async () => {
    try {
      await saveSnapshot(video.current!, name)
    } catch (error) {
      toast.error((error as Error).message)
    }
  }

  return (
    <li ref={tile} className="overflow-hidden rounded-xl bg-card">
      <div className="relative aspect-video bg-black">
        <video ref={video} className="size-full object-contain" aria-label={`Live video from ${name}`} muted playsInline />
        {!(live && player.playing) && (
          <div className="absolute inset-0 grid place-items-center p-4 text-center text-sm" aria-live="polite">
            <Placeholder camera={camera} failures={player.failures}>
              {canManage && (
                <Button variant="secondary" size="lg" onClick={() => void toggle()} disabled={busy}>
                  <PlayIcon />
                  Start
                </Button>
              )}
            </Placeholder>
          </div>
        )}
      </div>

      <div className="flex items-start gap-3 px-3 pt-3">
        <div className="min-w-0 flex-1">
          <h2 className="truncate font-medium" title={name}>
            {name}
          </h2>
          <p className="truncate text-sm text-muted-foreground" title={camera.source}>
            {camera.source}
          </p>
        </div>
        <p className="flex shrink-0 items-center gap-1.5 text-sm">
          <span className={`size-2 rounded-full ${STATUS[status].color}`} aria-hidden />
          {STATUS[status].label}
        </p>
      </div>

      <div className="flex items-center gap-1 p-2">
        {canManage && (
          <Action label={camera.running ? 'Stop' : 'Start'} onClick={() => void toggle()} disabled={busy}>
            {camera.running ? <SquareIcon className="fill-current" /> : <PlayIcon />}
          </Action>
        )}
        <Action label="Save snapshot" onClick={() => void snapshot()} disabled={!player.playing}>
          <CameraIcon />
        </Action>
        <Action
          label="Statistics"
          onClick={() => setShowStatistics(!showStatistics)}
          expanded={showStatistics}
        >
          <ActivityIcon />
        </Action>
        <Action label="Full screen" onClick={() => void enterFullscreen(video.current!)} disabled={!player.playing}>
          <MaximizeIcon />
        </Action>
        {canManage && (
          <Action label="Remove" onClick={() => setConfirming(true)} disabled={busy}>
            <Trash2Icon />
          </Action>
        )}
        <p className="ml-auto truncate pr-1 text-sm text-muted-foreground tabular-nums">
          {player.playing && player.transport}
          {player.stats && player.stats.height > 0 && `, ${player.stats.height}p`}
        </p>
      </div>

      {showStatistics && <StreamStatistics camera={camera} player={player} />}

      <AlertDialog open={confirming} onOpenChange={setConfirming}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>Remove {name}?</AlertDialogTitle>
            <AlertDialogDescription>
              Its stream stops for everyone. To watch it again you have to enter its URL again.
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>Keep</AlertDialogCancel>
            <AlertDialogAction
              variant="destructive"
              onClick={() => {
                setConfirming(false)
                void remove()
              }}
            >
              Remove
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </li>
  )
}

function Placeholder({ camera, failures, children }: { camera: Camera; failures: number; children: ReactNode }) {
  switch (camera.status) {
    case 'STOPPED':
      return children || <p className="text-muted-foreground">This camera is stopped.</p>
    case 'LIVE':
      return failures > 0 ? (
        <Message title="Opening the video again" detail="The camera is live, but its video did not reach this browser." spinning />
      ) : (
        <Message title="Opening the video" spinning />
      )
    case 'CONNECTING':
      return <Message title="Connecting to the camera" detail={camera.detail} spinning />
    case 'RECONNECTING':
      return (
        <Message
          title={<Countdown until={camera.nextRetryAt} />}
          detail={camera.detail}
          note={camera.attempt > 1 ? `${camera.attempt} attempts failed` : undefined}
        />
      )
  }
}

function Message(props: { title: ReactNode; detail?: string | null; note?: string; spinning?: boolean }) {
  return (
    <div className="grid max-w-72 justify-items-center gap-1 text-balance">
      {props.spinning && <LoaderCircleIcon className="mb-1 size-5 animate-spin text-muted-foreground" aria-hidden />}
      <p className="font-medium tabular-nums">{props.title}</p>
      {props.detail && <p className="text-muted-foreground">{props.detail}</p>}
      {props.note && <p className="text-muted-foreground">{props.note}</p>}
    </div>
  )
}

function Countdown({ until }: { until: string | null }) {
  const [now, setNow] = useState(serverNow)
  useEffect(() => {
    const timer = setInterval(() => setNow(serverNow()), 500)
    return () => clearInterval(timer)
  }, [])
  const seconds = until ? Math.ceil((Date.parse(until) - now) / 1000) : 0
  // Announcing every second would make screen readers unusable.
  return seconds > 0 ? (
    <>
      Reconnecting<span aria-hidden> in {seconds} s</span>
    </>
  ) : (
    <>Reconnecting</>
  )
}

interface ActionProps {
  label: string
  onClick: () => void
  disabled?: boolean
  expanded?: boolean
  children: ReactNode
}

function Action({ label, onClick, disabled, expanded, children }: ActionProps) {
  return (
    <Tooltip>
      <TooltipTrigger
        render={
          <Button
            variant="ghost"
            size="icon-lg"
            aria-label={label}
            aria-expanded={expanded}
            onClick={onClick}
            disabled={disabled}
          />
        }
      >
        {children}
      </TooltipTrigger>
      <TooltipContent>{label}</TooltipContent>
    </Tooltip>
  )
}

/** Only tiles on screen play, so a long list of cameras does not overload the browser. */
function useVisible(element: React.RefObject<HTMLElement | null>) {
  const [visible, setVisible] = useState(false)
  useEffect(() => {
    const observer = new IntersectionObserver(([entry]) => setVisible(entry.isIntersecting), { rootMargin: '200px' })
    observer.observe(element.current!)
    return () => observer.disconnect()
  }, [element])
  return visible
}

async function enterFullscreen(video: HTMLVideoElement) {
  if (video.requestFullscreen) {
    await video.requestFullscreen().catch(() => toast.error('Full screen is not available here.'))
  } else {
    // iPhones only offer their own full-screen player.
    ;(video as HTMLVideoElement & { webkitEnterFullscreen?: () => void }).webkitEnterFullscreen?.()
  }
}
