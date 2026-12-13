import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { it, expect, beforeEach, vi } from 'vitest'
import { validate, same, percent } from '../src/format'
import { Batch, request, Rejection } from '../src/api'
import { useGame } from '../src/store'
import Account from '../src/pages/Account.vue'
import GameButton from '../src/components/GameButton.vue'
import ProgressBar from '../src/components/ProgressBar.vue'

vi.mock('../src/api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../src/api')>()),
  request: vi.fn(),
}))
const api = vi.mocked(request)
const session = { authenticated: true, account: 'pilot', csrfToken: 'test-token', expiresAtMs: 99 }
const snapshot = { characterId: 'test-role', worldCode: 'default', stateVersion: '9', activity: null }
beforeEach(() => {
  setActivePinia(createPinia())
  api.mockReset()
})
it('validates Unicode code points without stripping password spaces', () => {
  expect(validate('name', '𠮷青')).toBeUndefined()
  expect(validate('name', '青 岚')).toBeTruthy()
  expect(validate('account', 'a12')).toBeTruthy()
  expect(validate('password', '😀'.repeat(11))).toBeTruthy()
  expect(validate('password', '😀'.repeat(11) + ' ')).toBeUndefined()
  expect(percent(5000)).toBe('0.5%')
  expect(same({ type: 'CRAFTING', targetCode: '铁锭' }, { type: 'CRAFTING', targetCode: '铁剑' })).toBe(false)
})
it('never exposes creation when the role query fails', async () => {
  api.mockResolvedValueOnce(session).mockRejectedValueOnce(new Error('offline'))
  const game = useGame()
  await game.init()
  const view = mount(Account)
  expect(view.text()).toContain('无法读取存档')
  expect(view.find('input[name="name"]').exists()).toBe(false)
})
it('requires explicit null to enable character creation', async () => {
  api.mockResolvedValueOnce(session).mockResolvedValueOnce({ snapshot: null })
  const game = useGame()
  await game.init()
  const view = mount(Account)
  await view.get('input').setValue('青')
  await view.get('form').trigger('submit')
  expect(view.text()).toContain('2～12')
  expect(api).toHaveBeenCalledTimes(2)
})
it('creates a character and retries the same action key without crypto.randomUUID', async () => {
  vi.stubGlobal('crypto', { getRandomValues: crypto.getRandomValues.bind(crypto) })
  try {
    api.mockResolvedValueOnce(session).mockResolvedValueOnce({ snapshot: null })
    const game = useGame()
    await game.init()
    api.mockResolvedValueOnce({ snapshot, created: true })
    await game.create('青岚')
    const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/
    const creationKey = api.mock.calls.at(-1)?.[3]
    expect(creationKey).toMatch(uuid)
    expect(game.phase).toBe('playing')

    api.mockRejectedValueOnce(new Error('timeout'))
    await game.act('/activities/start', { type: 'CULTIVATION', targetCode: null })
    const action = api.mock.calls.at(-1)!
    expect(action[3]).toMatch(uuid)
    expect(action[3]).not.toBe(creationKey)
    api.mockResolvedValueOnce(session).mockResolvedValueOnce({ snapshot }).mockResolvedValueOnce({ snapshot })
    await game.retry()
    expect(api.mock.calls.slice(-3).map(([url]) => url)).toEqual(['/auth/session', '/game/sync', '/activities/start'])
    expect(api.mock.calls.at(-1)).toEqual(action)
    expect(game.locked).toBe(false)
  } finally {
    vi.unstubAllGlobals()
  }
})
it('prevents a busy button from duplicate submissions', () => {
  const button = mount(GameButton, { props: { busy: true } })
  expect(button.get('button').element.disabled).toBe(true)
  const bar = mount(ProgressBar, { props: { title: '修为', value: '3', max: '4' } })
  expect(bar.get('[role="progressbar"]').attributes('aria-valuenow')).toBe('75')
})
async function enter() {
  api.mockResolvedValueOnce(session).mockResolvedValueOnce({ snapshot }).mockResolvedValueOnce({ snapshot })
  const game = useGame()
  await game.init()
  return game
}
it('retains one operation key while completing a batch and rejects a stale snapshot', async () => {
  const game = await enter()
  api
    .mockRejectedValueOnce(new Batch({ settledAtMs: 5, targetAtMs: 10, stateVersion: '10' }))
    .mockResolvedValueOnce({ snapshot: { ...snapshot, stateVersion: '10' } })
    .mockResolvedValueOnce({ snapshot })
  await game.act('/activities/start', { type: 'CULTIVATION', targetCode: null })
  const calls = api.mock.calls.slice(-3)
  expect(calls.map((c) => c[0])).toEqual(['/activities/start', '/game/sync', '/activities/start'])
  expect(calls[0][3]).toBeTruthy()
  expect(calls[0]).toEqual(calls[2])
  expect(game.saved?.stateVersion).toBe('10')
  expect(game.locked).toBe(false)
})
it('preserves committed rewards in a rejected action', async () => {
  const game = await enter()
  api.mockRejectedValueOnce(
    new Rejection('REQUIREMENT_NOT_MET', '缺料', {
      snapshot: { ...game.saved!, stateVersion: '10' },
      missing: [{ itemCode: '铁矿石', required: '3', owned: '1', shortage: '2' }],
    }),
  )
  await game.act('/activities/start', { type: 'CRAFTING', targetCode: '铁锭' })
  expect(game.saved?.stateVersion).toBe('10')
  expect(game.error).toContain('铁矿石 还缺 2')
})
it('drops a timed out request when another account logs in', async () => {
  const game = await enter()
  api.mockRejectedValueOnce(new Error('timeout'))
  await game.act('/activities/stop', { activityId: 'test-old' })
  expect(game.paused).toBe(true)
  const fresh = { ...session, account: 'pilot2', csrfToken: 'rotated' }
  api.mockResolvedValueOnce(fresh).mockResolvedValueOnce(fresh).mockResolvedValueOnce({ snapshot: null })
  await game.resume()
  expect(game.pending).toBeUndefined()
  expect(game.saved).toBeUndefined()
  expect(game.phase).toBe('create')
})

it('registers once and clears credentials before returning from the recovery screen', async () => {
  api.mockResolvedValueOnce({ ...session, authenticated: false, account: null })
  const game = useGame()
  await game.init()
  const view = mount(Account)
  await view.get('.tabs button:nth-child(2)').trigger('click')
  await view.get('input[name="account"]').setValue('  pilot  ')
  await view.get('input[name="password"]').setValue('test-password-123')
  expect(view.get('form button').attributes('type')).toBe('submit')
  api.mockResolvedValueOnce({ account: 'pilot', recoveryCode: 'test-only-token' })
  await view.get('form').trigger('submit')
  await vi.waitFor(() => expect(view.get('textarea').element.value).toBe('test-only-token'))
  expect(api).toHaveBeenCalledWith(
    '/auth/register',
    { account: 'pilot', password: 'test-password-123' },
    session.csrfToken,
  )
  await view.get('button.primary').trigger('click')
  expect(view.find('textarea').exists()).toBe(false)
  expect((view.get('input[name="password"]').element as HTMLInputElement).value).toBe('')
  expect(api).toHaveBeenCalledTimes(2)
})

it('binds the login token to character creation and drops it on logout', async () => {
  api.mockResolvedValueOnce({ ...session, authenticated: false, account: null, csrfToken: 'before' })
  const game = useGame()
  await game.init()
  api.mockResolvedValueOnce(session).mockResolvedValueOnce({ snapshot: null })
  await game.auth('login', { account: 'pilot', password: 'test-password-123' })
  api.mockResolvedValueOnce({ snapshot, created: true })
  await game.create('青岚')
  expect(api.mock.calls.at(-1)).toEqual([
    '/characters',
    { name: '青岚' },
    session.csrfToken,
    expect.any(String),
  ])
  expect(game.phase).toBe('playing')
  api
    .mockResolvedValueOnce(null)
    .mockResolvedValueOnce({ ...session, authenticated: false, account: null, csrfToken: 'after' })
  await game.auth('logout', {})
  expect(game.phase).toBe('anonymous')
  expect(game.saved).toBeUndefined()
  expect(game.session?.csrfToken).toBe('after')
})

it('ignores snapshots from a different character and serializes concurrent syncs', async () => {
  const game = await enter()
  api.mockResolvedValueOnce({ snapshot: { ...snapshot, stateVersion: '10', characterId: 'another' } })
  const count = api.mock.calls.length
  await Promise.all([game.synchronize(), game.synchronize()])
  expect(api.mock.calls.length).toBe(count + 1)
  expect(game.saved?.characterId).toBe(snapshot.characterId)
})
