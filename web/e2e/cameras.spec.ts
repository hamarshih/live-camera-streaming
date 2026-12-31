import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { expect, test, type Locator, type Page } from '@playwright/test'

const root = path.resolve(import.meta.dirname, '../..')
const DEMO_CAMERA = 'rtsp://demo-camera:8554/test'

const compose = (...args: string[]) =>
  execFileSync('docker', ['compose', '--profile', 'demo', ...args], { cwd: root, stdio: 'pipe' })

function adminPassword() {
  const fromFile = () => readFileSync(path.join(root, '.env'), 'utf8').match(/^ADMIN_PASSWORD=(.*)$/m)?.[1]
  return process.env.ADMIN_PASSWORD ?? fromFile() ?? ''
}

async function signIn(page: Page) {
  await page.goto('/')
  await page.getByLabel('Username').fill('admin')
  await page.getByLabel('Password').fill(adminPassword())
  await page.getByRole('button', { name: 'Sign in' }).click()
}

async function addCamera(page: Page, name: string, url: string) {
  await page.getByRole('button', { name: 'Add camera' }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('Name').fill(name)
  await dialog.getByLabel('Stream URL').fill(url)
  await dialog.getByRole('button', { name: 'Add camera' }).click()
}

async function expectMovingPicture(camera: Locator) {
  const position = () => camera.locator('video').evaluate((video: HTMLVideoElement) => video.currentTime)
  await expect.poll(position).toBeGreaterThan(0)
  const before = await position()
  await expect.poll(position).toBeGreaterThan(before + 1)
}

async function remove(page: Page, camera: Locator) {
  await camera.getByRole('button', { name: 'Remove' }).click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Remove' }).click()
  await expect(camera).toHaveCount(0)
}

test('a camera plays over WebRTC, survives an outage and can be stopped', async ({ page }) => {
  const name = `Demo ${Date.now()}`
  await signIn(page)
  await addCamera(page, name, DEMO_CAMERA)
  const camera = page.getByRole('listitem').filter({ hasText: name })

  await expect(camera.getByText('WebRTC, 720p')).toBeVisible()
  await expectMovingPicture(camera)

  const download = page.waitForEvent('download')
  await camera.getByRole('button', { name: 'Save snapshot' }).click()
  expect((await download).suggestedFilename()).toMatch(/^Demo .*\.jpg$/)

  compose('stop', '--timeout', '1', 'demo-camera')
  await expect(camera.getByText('Reconnecting', { exact: true })).toBeVisible()
  compose('start', 'demo-camera')
  await expect(camera.getByText('Live', { exact: true })).toBeVisible({ timeout: 60_000 })
  await expectMovingPicture(camera)

  await camera.getByRole('button', { name: 'Stop', exact: true }).click()
  await expect(camera.getByText('Stopped', { exact: true })).toBeVisible()
  await remove(page, camera)
})

test('a browser without WebRTC gets HLS', async ({ page }) => {
  await page.addInitScript(() => Reflect.deleteProperty(window, 'RTCPeerConnection'))
  const name = `Fallback ${Date.now()}`
  await signIn(page)
  await addCamera(page, name, DEMO_CAMERA)
  const camera = page.getByRole('listitem').filter({ hasText: name })

  await expect(camera.getByText('HLS, 720p')).toBeVisible()
  await expectMovingPicture(camera)
  await remove(page, camera)
})

test('adding a camera that already exists asks first', async ({ page }) => {
  const name = `Original ${Date.now()}`
  const copy = `Copy ${Date.now()}`
  await signIn(page)
  await addCamera(page, name, DEMO_CAMERA)
  const cameras = page.getByRole('listitem')
  await expect(cameras.filter({ hasText: name })).toBeVisible()

  await addCamera(page, copy, DEMO_CAMERA)
  const question = page.getByRole('alertdialog')
  await expect(question).toContainText(name)
  await question.getByRole('button', { name: 'Cancel' }).click()
  await expect(question).toBeHidden()
  await expect(page.getByRole('dialog').getByLabel('Name')).toHaveValue(copy)

  await page.getByRole('dialog').getByRole('button', { name: 'Add camera' }).click()
  await question.getByRole('button', { name: 'Add anyway' }).click()
  await expect(page.getByRole('dialog')).toBeHidden()
  await expectMovingPicture(cameras.filter({ hasText: copy }))
  await remove(page, cameras.filter({ hasText: copy }))
  await remove(page, cameras.filter({ hasText: name }))
})

test('an address on a private network is refused', async ({ page }) => {
  await signIn(page)
  await addCamera(page, 'Router', 'http://192.168.1.1/stream.m3u8')
  await expect(page.getByRole('alert')).toContainText('private network')
})
