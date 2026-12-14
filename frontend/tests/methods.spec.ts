import { mount, flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { expect, it, vi } from 'vitest'
import { request } from '../src/api'
import { useGame } from '../src/store'
import MethodLibrary from '../src/components/MethodLibrary.vue'

vi.mock('vue-router', () => ({ useRoute: () => ({ query: {} }) }))
vi.mock('../src/api', async (original) => ({
  ...(await original<typeof import('../src/api')>()), request: vi.fn(),
}))

it('previews without spending, confirms learning, compares equipment and studies a non-primary method', async () => {
  setActivePinia(createPinia())
  const game = useGame()
  const api = vi.mocked(request)
  const attributes = { defense: 6, maxQi: 55, qi: 51, cultivationPerMinute: '66' }
  const level = { level: 1, xp: '0', requiredXp: '10' }
  const skill = { ...level, effectPpm: 1500000, cost: 9, cooldownMs: 6000 }
  const basic = {
    learned: true, available: false, grade: '黄阶低级', style: '基础', element: '无',
    bonuses: { maxQi: 50000 }, nextBonuses: { maxQi: 60000 },
    effectPpm: 100000, nextEffectPpm: 110000, passive: '斗技少耗 1 点斗气',
    skill, after: attributes, materials: [],
  }
  const iron = {
    ...basic, learned: false, available: true, style: '磐石', grade: '黄阶中级', element: '土',
    bonuses: { defense: 150000 }, nextBonuses: { defense: 170000 }, passive: '受伤减少 1',
    stage: '斗之气中期', stageMet: true, skill: { ...skill, cost: 10 },
    materials: [{ itemCode: '铁锭', required: '5', owned: '5', shortage: '0' }],
  }
  const snapshot = {
    characterId: 'test', worldCode: 'default', stateVersion: '1', equippedMethod: '纳气诀',
    equippedSkill: '碎石掌', arts: { 纳气诀: level, 碎石掌: skill }, attributes, availableActivities: [],
    methodCatalog: { 纳气诀: basic, 铁壁诀: iron },
  }
  const learned = {
    ...snapshot, stateVersion: '2', arts: { ...snapshot.arts, 铁壁诀: level },
    methodCatalog: { 纳气诀: basic, 铁壁诀: {
      ...iron, learned: true, available: false, after: { ...attributes, defense: 7, maxQi: 53 },
    } },
  }
  api.mockResolvedValueOnce({ authenticated: true, account: 'test', csrfToken: 'token' })
    .mockResolvedValueOnce({ snapshot }).mockResolvedValueOnce({ snapshot })
  await game.init()
  const wrapper = mount(MethodLibrary, {
    global: { stubs: { Modal: { template: '<div><slot /></div>' } } },
  })
  async function click(text: string) {
    const button = wrapper.findAll('button').find(b => b.text() === text)
    expect(button, text).toBeTruthy()
    await button!.trigger('click')
    await flushPromises()
  }
  const before = api.mock.calls.length
  await click('功法阁')
  await click('可解锁')
  await click('学习功法')
  expect(wrapper.text()).toContain('铁锭 × 5')
  expect(api.mock.calls).toHaveLength(before)
  api.mockResolvedValueOnce({ snapshot: learned })
  await click('确认学习')
  expect(api.mock.calls.at(-1)?.slice(0, 2)).toEqual(['/arts/learn', { targetCode: '铁壁诀' }])
  expect(game.saved?.equippedMethod).toBe('纳气诀')
  api.mockResolvedValueOnce({ snapshot: learned })
  await click('开始参悟')
  expect(api.mock.calls.at(-1)?.slice(0, 2)).toEqual(['/activities/start', { type: 'STUDY', targetCode: '铁壁诀' }])
  await click('装备')
  expect(wrapper.text()).toContain('6 → 7')
  expect(wrapper.text()).toContain('9 → 10')
  expect(game.saved?.equippedMethod).toBe('纳气诀')
  api.mockResolvedValueOnce({ snapshot: { ...learned, stateVersion: '3', equippedMethod: '铁壁诀' } })
  await click('确认装备')
  expect(api.mock.calls.at(-1)?.slice(0, 2)).toEqual(['/arts/equip', { targetCode: '铁壁诀' }])
  expect(wrapper.text()).toContain('主修 · 铁壁诀')
  wrapper.unmount()
})
