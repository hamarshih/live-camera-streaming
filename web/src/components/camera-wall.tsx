import { useCallback, useEffect, useState } from 'react'
import { LogOutIcon, PlusIcon } from 'lucide-react'
import { toast } from 'sonner'
import { api, ApiError, type Camera, type Session } from '@/api'
import { AddCameraDialog } from '@/components/add-camera-dialog'
import { CameraTile } from '@/components/camera-tile'
import { Button } from '@/components/ui/button'

const REFRESH_INTERVAL = 2_000

export function CameraWall({ session, onSignedOut }: { session: Session; onSignedOut: () => Promise<void> }) {
  const [cameras, setCameras] = useState<Camera[] | null>(null)
  const [offline, setOffline] = useState(false)
  const [adding, setAdding] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    let timer: number
    const refresh = async () => {
      try {
        setCameras(await api.cameras(controller.signal))
        setOffline(false)
      } catch (error) {
        if (controller.signal.aborted) return
        if (error instanceof ApiError && error.status === 401) {
          void onSignedOut()
          return
        }
        setOffline(true)
      }
      timer = window.setTimeout(refresh, REFRESH_INTERVAL)
    }
    void refresh()
    return () => {
      controller.abort()
      clearTimeout(timer)
    }
  }, [onSignedOut])

  const replace = useCallback((camera: Camera) => {
    setCameras((current) => {
      const known = current?.some(({ id }) => id === camera.id)
      return known ? current!.map((each) => (each.id === camera.id ? camera : each)) : [...(current ?? []), camera]
    })
  }, [])

  const remove = useCallback((id: string) => {
    setCameras((current) => current?.filter((camera) => camera.id !== id) ?? null)
  }, [])

  const signOut = async () => {
    try {
      await api.signOut()
      await onSignedOut()
    } catch (error) {
      toast.error((error as Error).message)
    }
  }

  return (
    <div className="mx-auto max-w-[120rem] px-4 pb-10 sm:px-6">
      <header className="flex items-center gap-4 py-4">
        <div className="sm:flex sm:items-baseline sm:gap-4">
          <h1 className="text-lg font-medium tracking-tight">Live cameras</h1>
          <p className="text-sm text-muted-foreground tabular-nums">{cameras && summarize(cameras)}</p>
        </div>
        <div className="ml-auto flex gap-2">
          {session.canManage && (
            <Button size="lg" onClick={() => setAdding(true)}>
              <PlusIcon />
              Add camera
            </Button>
          )}
          <Button size="lg" variant="ghost" onClick={() => void signOut()} aria-label={`Sign out ${session.username}`}>
            <LogOutIcon />
            <span className="max-sm:sr-only">Sign out</span>
          </Button>
        </div>
      </header>

      {offline && (
        <p role="status" className="mb-4 rounded-lg bg-waiting/15 px-3 py-2 text-sm text-waiting">
          The server is not answering. The status below may be out of date. Trying again.
        </p>
      )}

      {cameras === null ? (
        !offline && (
          <div className={GRID} aria-label="Loading cameras" role="status">
            {[0, 1, 2].map((key) => (
              <div key={key} className="aspect-video animate-pulse rounded-xl bg-card" />
            ))}
          </div>
        )
      ) : cameras.length === 0 ? (
        <div className="grid min-h-[60dvh] place-items-center">
          <div className="max-w-sm text-center">
            <h2 className="text-xl font-medium">No cameras yet</h2>
            <p className="mt-2 text-muted-foreground">
              {session.canManage
                ? 'Add the RTSP or HLS address of a camera to watch it here.'
                : 'Cameras appear here once an administrator adds them.'}
            </p>
            {session.canManage && (
              <Button size="lg" className="mt-5" onClick={() => setAdding(true)}>
                Add your first camera
              </Button>
            )}
          </div>
        </div>
      ) : (
        <ul className={GRID}>
          {cameras.map((camera) => (
            <CameraTile
              key={camera.id}
              camera={camera}
              canManage={session.canManage}
              onChanged={replace}
              onRemoved={remove}
            />
          ))}
        </ul>
      )}

      {session.canManage && <AddCameraDialog open={adding} onOpenChange={setAdding} onAdded={replace} />}
    </div>
  )
}

const GRID = 'grid gap-4 grid-cols-[repeat(auto-fill,minmax(min(100%,24rem),1fr))]'

function summarize(cameras: Camera[]) {
  if (cameras.length === 0) return ''
  const live = cameras.filter(({ status }) => status === 'LIVE').length
  const waiting = cameras.filter(({ status }) => status === 'CONNECTING' || status === 'RECONNECTING').length
  return [`${live} of ${cameras.length} live`, waiting > 0 && `${waiting} connecting`].filter(Boolean).join(', ')
}
