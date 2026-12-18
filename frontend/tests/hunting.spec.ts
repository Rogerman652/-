import { it, expect } from 'vitest'
import type { Activity, HuntRound, Item } from '../src/types'
import { forecast, huntComparison, elapsed } from '../src/hunting'

const plan: HuntRound = {
  periodMs: 20000, costCenti: 665, rewardPpm: 2000000, extraHidePpm: 0,
  drops: { 魔兽皮: 1000000, 一阶魔核: 100000, 铁甲: 50000, 狼牙坠: 10000 },
}
const pill: Item = {
  stackId: 's', itemCode: '回血丹', name: '回血丹', category: '消耗品', quantity: '1',
  slot: null, equipSlot: null, quality: null, stat: null, value: 100,
  tier: 1, speedPpm: 0, successPpm: 0,
}
const s = { inventory: [pill], pillCenti: 10000, supplyCenti: 0, settledAtMs: 0, activity: null }
it('estimates full rounds from whole pills and the saved remainder', () => {
  expect(forecast(s, plan)).toMatchObject({ kills: 180, doses: 11.97, rounds: '15', time: '00:05:00' })
  expect(forecast({ ...s, inventory: [], supplyCenti: 25 }, plan).rounds).toBe('0')
  expect(forecast({ ...s, inventory: [], supplyCenti: 665 }, plan).rounds).toBe('1')
})
it('honors the locked cost and remaining time before applying the new method', () => {
  const activity: Activity = {
    type: 'HUNTING', targetCode: '灰狼', activityId: 'a', startedAtMs: 0, gains: {},
    roundNo: '0', huntRound: plan, periodMs: 20000, progressPpm: 500000, combat: null,
  }
  const active = { ...s, activity }
  const next = { ...plan, costCenti: 500, periodMs: 10000 }
  expect(forecast(active, next, 2000)).toMatchObject({ rounds: '19', time: '00:03:08' })
  expect(elapsed(active, 30000)).toBe(20000)
})
it('compares additional hides and actual core probabilities without editing the snapshot', () => {
  const next = { ...plan, drops: { ...plan.drops, 一阶魔核: 200000 }, extraHidePpm: 500000 }
  const rows = huntComparison(s, plan, next)
  expect(rows).toContainEqual({ key: '魔兽皮 / 时', before: '180', after: '270' })
  expect(rows).toContainEqual({ key: '一阶魔核 / 时', before: '18', after: '36' })
  expect(s.inventory[0].quantity).toBe('1')
})

it('excludes a different target’s locked round and counts independent hides on ore hunts', () => {
  const activity: Activity = {
    type: 'HUNTING', targetCode: '灰狼', activityId: 'a', startedAtMs: 0, gains: {},
    roundNo: '0', huntRound: plan, periodMs: 20000, progressPpm: 500000, combat: null,
  }
  const iron = { ...plan, costCenti: 1000, periodMs: 45000, drops: { 铁矿石: 420000 } }
  const wind = { ...iron, extraHidePpm: 500000 }
  const active = { ...s, activity }
  expect(forecast(active, wind, 0, '噬铁兽')).toMatchObject({ rounds: '10', time: '00:07:30' })
  expect(huntComparison(active, iron, wind, '噬铁兽')).toContainEqual({
    key: '魔兽皮 / 时', before: '0', after: '40',
  })
})
