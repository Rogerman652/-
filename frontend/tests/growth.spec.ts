import { mount, RouterLinkStub } from '@vue/test-utils'
import { expect, it } from 'vitest'
import CultivationGrowth from '../src/components/CultivationGrowth.vue'
import type { Growth } from '../src/types'

it('shows the projected platform bonuses, pauses and toxicity limit from the snapshot', async () => {
  const growth: Growth = {
    power: '250', toxicity: '80', powerCap: 2000, powerPerPill: 250,
    toxicityPerPill: 15, toxicityLimit: 80, meridianPpm: 400000,
    methodBonusPpm: 100000, powerBonusPpm: 100000, factorPpm: 500000,
    refinePerMinute: '12.5', plateau: true, storing: false,
  }
  const view = mount(CultivationGrowth, {
    props: { growth, active: true }, global: { stubs: { RouterLink: RouterLinkStub } },
  })
  expect(view.text()).toContain('经脉平台期')
  expect(view.text()).toContain('主修 +10%')
  expect(view.text()).toContain('每分钟炼化 12.5')
  expect(view.text()).not.toContain('暂停服丹')
  await view.setProps({ active: false, growth: { ...growth, toxicity: '80.1' } })
  expect(view.text()).toContain('暂停服丹')
  expect(view.text()).toContain('药力与丹毒保留')
  await view.setProps({ active: true, growth: { ...growth, plateau: false, storing: true } })
  expect(view.text()).toContain('只排毒')
  expect(view.text()).not.toContain('每分钟炼化')
})
