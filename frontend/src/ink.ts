const icons = import.meta.glob<string>('./assets/ink/{navigation,talents,items}/*.png', {
  eager: true,
  import: 'default',
})

const talents: Record<string, string> = {
  根骨: 'physique',
  悟性: 'insight',
  资质: 'aptitude',
  福缘: 'fortune',
  灵魂力: 'soul',
}

const items: Record<string, string> = {
  凝血草: 'blood-herb',
  聚灵草: 'spirit-herb',
  百年凝血草: 'century-blood-herb',
  铁矿石: 'iron-ore',
  铁锭: 'iron-ingot',
  魔兽皮: 'beast-hide',
  精制兽皮: 'refined-hide',
  一阶魔核: 'beast-core',
  回血丹: 'health-pill',
  回气丹: 'qi-pill',
  聚灵丹: 'spirit-pill',
  聚气散: 'qi-powder',
  凝神丹: 'focus-pill',
  铁剑: 'iron-sword',
  铁甲: 'iron-armor',
  狼牙坠: 'wolf-fang-pendant',
  药锄: 'herb-hoe',
  二阶药锄: 'herb-hoe-ii',
  矿镐: 'pickaxe',
  二阶矿镐: 'pickaxe-ii',
  丹炉: 'alchemy-furnace',
  二阶丹炉: 'alchemy-furnace-ii',
  加工台: 'workbench',
  二阶加工台: 'workbench-ii',
  炼器炉: 'forge',
  二阶炼器炉: 'forge-ii',
}

export type IconGroup = 'navigation' | 'talents' | 'items'

export function inkIcon(group: IconGroup, code: string): string | undefined {
  const file = group === 'navigation' ? code : (group === 'items' ? items : talents)[code]
  return icons[`./assets/ink/${group}/${file}.png`]
}
