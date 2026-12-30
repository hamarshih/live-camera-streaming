import { useState, type SubmitEvent } from 'react'
import { api, ApiError } from '@/api'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'

const MESSAGES: Record<number, string> = {
  401: 'The username or password is wrong.',
  429: 'Too many failed attempts. Wait a minute, then try again.',
}

export function SignIn({ onSignedIn }: { onSignedIn: () => Promise<void> }) {
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const submit = async (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setBusy(true)
    setError(null)
    try {
      await api.signIn(String(form.get('username')), String(form.get('password')))
      await onSignedIn()
    } catch (failure) {
      const status = failure instanceof ApiError ? failure.status : 0
      setError(MESSAGES[status] ?? (failure as Error).message)
      setBusy(false)
    }
  }

  return (
    <main className="grid min-h-dvh place-items-center p-6">
      <form onSubmit={submit} className="w-full max-w-80">
        <h1 className="text-2xl font-medium tracking-tight">Live cameras</h1>
        <p className="mt-1 text-muted-foreground">Sign in to watch.</p>
        <div className="mt-8 grid gap-2">
          <Label htmlFor="username">Username</Label>
          <Input id="username" name="username" autoComplete="username" autoCapitalize="none" className="h-10" required autoFocus />
        </div>
        <div className="mt-4 grid gap-2">
          <Label htmlFor="password">Password</Label>
          <Input id="password" name="password" type="password" autoComplete="current-password" className="h-10" required />
        </div>
        <p role="alert" className="mt-3 min-h-5 text-sm text-destructive">
          {error}
        </p>
        <Button type="submit" className="mt-2 h-10 w-full" disabled={busy}>
          {busy ? 'Signing in' : 'Sign in'}
        </Button>
      </form>
    </main>
  )
}
