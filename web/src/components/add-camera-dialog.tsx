import { useState, type SubmitEvent } from 'react'
import { api, ApiError, type Camera } from '@/api'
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
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'

/** Traffic cameras that the California Department of Transportation publishes for everyone. */
const EXAMPLES = [
  { name: 'I-105 at Prairie Ave, Hawthorne', camera: 304 },
  { name: 'I-110 at Gaffey St, Long Beach', camera: 963 },
  { name: 'I-110 at Torrance Blvd', camera: 800 },
].map(({ name, camera }) => ({ name, url: `https://wzmedia.dot.ca.gov/D7/CCTV-${camera}.stream/playlist.m3u8` }))

interface Props {
  open: boolean
  onOpenChange: (open: boolean) => void
  onAdded: (camera: Camera) => void
}

export function AddCameraDialog({ open, onOpenChange, onAdded }: Props) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Add a camera</DialogTitle>
          <DialogDescription>The stream starts as soon as the camera is added.</DialogDescription>
        </DialogHeader>
        <AddCameraForm
          onAdded={(camera) => {
            onAdded(camera)
            onOpenChange(false)
          }}
        />
      </DialogContent>
    </Dialog>
  )
}

function AddCameraForm({ onAdded }: Pick<Props, 'onAdded'>) {
  const [name, setName] = useState('')
  const [url, setUrl] = useState('')
  const [error, setError] = useState<{ message: string; field?: string } | null>(null)
  const [duplicateOf, setDuplicateOf] = useState('')
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)

  const add = async (allowDuplicate: boolean) => {
    setBusy(true)
    setError(null)
    try {
      onAdded(await api.addCamera(name, url, allowDuplicate))
    } catch (failure) {
      setBusy(false)
      if (failure instanceof ApiError && failure.duplicateOf !== undefined) {
        setDuplicateOf(failure.duplicateOf)
        setConfirming(true)
        return
      }
      setError({ message: (failure as Error).message, field: failure instanceof ApiError ? failure.field : undefined })
    }
  }

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    void add(false)
  }

  return (
    <form onSubmit={submit} className="grid gap-4">
      <div className="grid gap-2">
        <Label htmlFor="camera-name">Name</Label>
        <Input
          id="camera-name"
          className="h-10"
          value={name}
          onChange={(event) => setName(event.target.value)}
          maxLength={80}
          aria-invalid={error?.field === 'name'}
          autoComplete="off"
          required
        />
      </div>
      <div className="grid gap-2">
        <Label htmlFor="camera-url">Stream URL</Label>
        <Input
          id="camera-url"
          className="h-10"
          value={url}
          onChange={(event) => setUrl(event.target.value)}
          placeholder="rtsp://user:password@camera.example.com/stream"
          aria-invalid={error?.field === 'url'}
          aria-describedby="camera-url-help"
          autoComplete="off"
          autoCapitalize="none"
          spellCheck={false}
          required
        />
        <p id="camera-url-help" className="text-sm text-muted-foreground">
          An rtsp:// or rtsps:// address, or an HLS playlist that ends in .m3u8. It is stored encrypted, and the
          password is never shown again.
        </p>
      </div>
      <div>
        <p className="text-sm text-muted-foreground">No camera at hand? Try a public traffic camera.</p>
        <div className="mt-2 flex flex-wrap gap-2">
          {EXAMPLES.map((example) => (
            <Button
              key={example.url}
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => {
                setName(example.name)
                setUrl(example.url)
              }}
            >
              {example.name}
            </Button>
          ))}
        </div>
      </div>
      <p role="alert" className="text-sm text-destructive empty:hidden">
        {error?.message}
      </p>
      <DialogFooter>
        <DialogClose render={<Button variant="outline" size="lg" />}>Cancel</DialogClose>
        <Button type="submit" size="lg" disabled={busy}>
          {busy ? 'Adding' : 'Add camera'}
        </Button>
      </DialogFooter>
      <AlertDialog open={confirming} onOpenChange={setConfirming}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>This camera is already added</AlertDialogTitle>
            <AlertDialogDescription className="wrap-anywhere">
              It is on your wall as “{duplicateOf}”. Do you want to add it again?
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>Cancel</AlertDialogCancel>
            <AlertDialogAction
              onClick={() => {
                setConfirming(false)
                void add(true)
              }}
            >
              Add anyway
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </form>
  )
}
