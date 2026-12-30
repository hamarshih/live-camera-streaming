import { useCallback, useEffect, useState } from 'react'
import { api, type Session } from '@/api'
import { CameraWall } from '@/components/camera-wall'
import { SignIn } from '@/components/sign-in'
import { Button } from '@/components/ui/button'
import { Toaster } from '@/components/ui/sonner'
import { TooltipProvider } from '@/components/ui/tooltip'

export default function App() {
  const [session, setSession] = useState<Session | null>(null)
  const [unreachable, setUnreachable] = useState(false)

  const refresh = useCallback(
    () =>
      api.session().then(
        (current) => {
          setSession(current)
          setUnreachable(false)
        },
        () => setUnreachable(true),
      ),
    [],
  )

  useEffect(() => {
    void refresh()
  }, [refresh])

  return (
    <TooltipProvider>
      {session?.username ? (
        <CameraWall session={session} onSignedOut={refresh} />
      ) : session ? (
        <SignIn onSignedIn={refresh} />
      ) : (
        unreachable && (
          <main className="grid min-h-dvh place-items-center p-6">
            <div className="max-w-sm">
              <h1 className="text-xl font-medium">The server is not reachable</h1>
              <p className="mt-2 text-muted-foreground">
                Check that all services are running, then try again. After a restart this can take a minute.
              </p>
              <Button className="mt-5" size="lg" onClick={() => void refresh()}>
                Try again
              </Button>
            </div>
          </main>
        )
      )}
      <Toaster position="bottom-center" />
    </TooltipProvider>
  )
}
