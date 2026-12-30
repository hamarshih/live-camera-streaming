/** Saves the picture on screen in the resolution of the camera. */
export async function saveSnapshot(video: HTMLVideoElement, cameraName: string) {
  const canvas = document.createElement('canvas')
  canvas.width = video.videoWidth
  canvas.height = video.videoHeight
  canvas.getContext('2d')?.drawImage(video, 0, 0)
  const image = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.92))
  if (!image) throw new Error('The snapshot could not be saved.')

  const link = document.createElement('a')
  link.href = URL.createObjectURL(image)
  link.download = `${fileName(cameraName)} ${localTime(new Date())}.jpg`
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 10_000)
}

const fileName = (name: string) => name.replace(/[^\p{L}\p{N} _-]/gu, '').trim() || 'Camera'

function localTime(date: Date) {
  const local = new Date(date.getTime() - date.getTimezoneOffset() * 60_000)
  return local.toISOString().slice(0, 19).replace('T', ' ').replaceAll(':', '-')
}
