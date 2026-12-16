import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, expect, it, vi } from 'vitest'
import Breakthrough from '../src/components/Breakthrough.vue'
import { useGame } from '../src/store'
import type { Snapshot } from '../src/types'

beforeEach(() => { setActivePinia(createPinia()) })

function setup(realm: string, masterOpen: boolean) {
  const game = useGame()
  game.saved = {
    realm, failures: 0, inventory: [],
    availableActivities: masterOpen ? [{ type: 'CRAFTING', targetCode: '筑基丹' }] : [],
  } as unknown as Snapshot
  const act = vi.spyOn(game, 'act').mockResolvedValue(undefined)
  return { game, act, view: mount(Breakthrough) }
}

it('keeps the legacy cap and first breakthrough separate', async () => {
  const { game, view, act } = setup('斗之气', false)
  await view.get('input').setValue(true)
  expect(act).toHaveBeenCalledWith('/breakthrough/preview', { pillCode: '聚气散' })
  game.saved = { ...game.saved!, realm: '斗者' }
  await flushPromises()
  expect(view.text()).toContain('开放至斗者后期')
  expect(view.find('button').exists()).toBe(false)
})

it('previews both materials, switches pills and hides the action after success', async () => {
  const { game, view, act } = setup('斗之气', true)
  await view.get('input').setValue(true)
  game.saved = { ...game.saved!, realm: '斗者' }
  await flushPromises()
  expect(view.get('input').element.checked).toBe(false)
  expect(view.text()).toContain('使用筑基丹')
  const plan = {
    targetRealm: '斗师', successPpm: 950000, basePpm: 750000, pillPpm: 200000, pityPpm: 0,
    requiredCultivation: '197510', loss: '9876',
    materials: [
      { itemCode: '聚灵草', owned: '40', required: '40', shortage: '0' },
      { itemCode: '铁锭', owned: '7', required: '10', shortage: '3' },
    ],
  }
  act.mockResolvedValueOnce({ ...plan, snapshot: game.saved! })
  await view.get('input').setValue(true)
  await flushPromises()
  expect(act).toHaveBeenCalledWith('/breakthrough/preview', { pillCode: '筑基丹' })
  expect(view.text()).toContain('95%')
  expect(view.text()).toContain('聚灵草 40 / 40')
  expect(view.text()).toContain('铁锭 7 / 10')
  expect(view.text()).toContain('缺少 3')
  expect(view.text()).not.toContain('确认突破')
  game.saved = { ...game.saved!, realm: '斗师' }
  await flushPromises()
  expect(view.text()).toContain('开放至斗师后期')
  expect(view.text()).not.toContain('缺少')
  expect(view.find('button').exists()).toBe(false)
})
