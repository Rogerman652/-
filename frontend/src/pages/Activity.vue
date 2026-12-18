<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useGame } from '../store'
import { link } from '../navigation'
import type { ActivityType, Preview } from '../types'
import { names, target, label, percent, owned, same } from '../format'
import GamePanel from '../components/GamePanel.vue'
import ProgressBar from '../components/ProgressBar.vue'
import CultivationGrowth from '../components/CultivationGrowth.vue'
import GameButton from '../components/GameButton.vue'
import MethodLibrary from '../components/MethodLibrary.vue'
import Hunting from '../components/Hunting.vue'
import Battle from '../components/Battle.vue'
import Breakthrough from '../components/Breakthrough.vue'
import InkIcon from '../components/InkIcon.vue'
const props = defineProps<{ type: ActivityType; now: number }>()
const route = useRoute(),
  game = useGame()
const s = computed(() => game.saved!)
const a = computed(() => s.value.attributes)
const library = computed(() => props.type === 'STUDY' && !!s.value.methodCatalog?.[s.value.equippedMethod])
const items = computed(() => s.value.availableActivities.filter((t) => t.type === props.type))
const selected = computed(
  () => items.value.find((t) => t.targetCode === route.query.target) ?? items.value[0],
)
const skill = computed(() => s.value.skills[selected.value?.skill])
const mastery = computed(() => s.value.masteries[selected.value?.targetCode ?? ''])
const art = computed(() => s.value.arts[selected.value?.targetCode ?? ''])
const active = computed(() => !!selected.value && same(selected.value, s.value.activity))
const groups = computed(() => [...new Set(items.value.map((t) => t.skill))])
const tool = computed(() =>
  s.value.inventory.find((i) => i.category === '工具' && i.slot === selected.value?.skill),
)
const source = (code: string) =>
  s.value.availableActivities.find(
    (t) => t.targetCode === code || (code === '魔兽皮' && t.type === 'HUNTING'),
  )
const preview = ref<Preview>()
const hunt = computed(() => selected.value?.minStageIndex == null ? s.value.hunt : preview.value?.hunt)
let attempt = 0
watch(
  () => [selected.value?.targetCode, s.value.stateVersion],
  async ([code], previous) => {
    const old = previous?.[0]
    const token = ++attempt
    if (code !== old) preview.value = undefined
    if (library.value || !selected.value) return
    const data = await game.query<Preview>('/activities/preview', target(selected.value))
    if (token === attempt) preview.value = data
  },
  { immediate: true },
)
const action = computed(() => {
  if (active.value) return '进行中'
  if (s.value.activity) return props.type === 'CRAFTING' ? '切换到此配方' : '切换到' + label(selected.value)
  return '开始' + (props.type === 'CRAFTING' ? '制作' : names[props.type])
})
async function start() {
  const choice = target(selected.value)
  if (await game.act('/activities/start', choice)) game.notice = '已开始' + label(choice)
}
</script>
<template>
  <MethodLibrary v-if="library" />
  <GamePanel v-else :title="type === 'STUDY' ? '功法与斗技' : names[type]">
    <template v-if="items.length > 1">
      <div v-for="group in groups" :key="group" class="options">
        <h3 v-if="group">{{ group }}</h3>
        <div class="chips">
          <RouterLink
            v-for="item in items.filter((t) => t.skill === group)"
            :key="label(item)"
            :to="link(item)"
            :class="{ chosen: same(item, selected) }"
          >
            <span>
              <InkIcon
                v-if="item.targetCode && ['GATHERING', 'CRAFTING', 'HUNTING'].includes(type)"
                :code="item.targetCode"
              />{{ item.targetCode }}
            </span>
            <small v-if="same(item, s.activity)" class="accent">进行中</small>
            <small v-if="item.minStageIndex != null">
              {{ item.minStageIndex === 0 ? '建角开放' : '斗师前期' }} · {{ item.unlocked ? '已解锁' : '未解锁' }}
            </small>
            <small v-if="item.level && group"
              >Lv.{{ item.level }} · {{ item.unlocked ? '已解锁' : '未解锁' }}</small
            >
            <small v-if="item.periodMs && type !== 'HUNTING'"
              >基础 {{ item.periodMs / 1000 }} 秒 · 持有 {{ owned(s.inventory, item.targetCode!) }}</small
            >
            <small v-if="s.masteries[item.targetCode!]"
              >熟练度 Lv.{{ s.masteries[item.targetCode!].level }}</small
            >
          </RouterLink>
        </div>
      </div>
    </template>
    <template v-if="selected">
      <div v-if="type === 'CULTIVATION'">
        <ProgressBar title="修为" :value="a.cultivation" :max="a.requiredCultivation" />
        <ProgressBar title="储备" :value="a.reserve" :max="s.reserveCap" tone="qi" />
        <p v-if="a.growth?.storing">
          储备增长 {{ Number(a.cultivationPerMinute) / 2 }} / 分钟，储备满后自然结束。
        </p>
        <p v-else>修炼效率 {{ a.cultivationPerMinute }} / 分钟。后期修为达标后转存储备，储备满后自然结束。
          <template v-if="!a.growth">预计储备增长 {{ Number(a.cultivationPerMinute) / 2 }} / 分钟。</template>
        </p>
        <CultivationGrowth v-if="a.growth" :growth="a.growth" :active="active" />
      </div>
      <h3 v-else>{{ selected.targetCode }}</h3>
      <template v-if="skill">
        <ProgressBar
          :title="selected.skill + ' Lv.' + skill.level"
          :value="skill.xp"
          :max="skill.requiredXp"
        />
        <p v-if="tool">
          <InkIcon :code="tool.itemCode" />{{ tool.name }} · 速度加成 {{ percent(tool.speedPpm) }} ·
          成功率加成 {{ percent(tool.successPpm) }}
        </p>
      </template>
      <ProgressBar
        v-if="mastery"
        :title="'熟练度 Lv.' + mastery.level"
        :value="mastery.xp"
        :max="mastery.requiredXp"
      />
      <template v-if="art">
        <ProgressBar :title="'已装备 · 熟练度 Lv.' + art.level" :value="art.xp" :max="art.requiredXp" />
        <p>
          {{ art.cost ? '攻击倍率' : '修炼加成' }} {{ percent(art.effectPpm) }} · 下级
          {{ percent(art.nextEffectPpm) }}
        </p>
        <p v-if="art.cost">斗气消耗 {{ art.cost }} · 冷却 {{ art.cooldownMs / 1000 }} 秒</p>
        <p>参悟占用挂机位置。</p>
      </template>
      <div v-for="(n, code) in selected.inputs" :key="code" class="split">
        <RouterLink v-if="source(code)" :to="link(source(code)!)">
          <InkIcon :code="code" />{{ code }} · 来源 ↗
        </RouterLink>
        <span v-else><InkIcon :code="code" />{{ code }}</span>
        <span>每轮 {{ n }} · 持有 {{ owned(s.inventory, code) }}</span>
      </div>
      <template v-if="type === 'HUNTING'">
        <Hunting v-if="hunt" :snapshot="s" :hunt="hunt" :monster="preview?.monster ?? s.monster" :now="now" />
        <Battle v-else-if="!s.hunt" :now="now" />
      </template>
      <template v-if="preview">
        <p v-if="preview.nextReward">下一奖励 · {{ preview.nextReward }}</p>
        <p v-if="preview.effect">{{ preview.effect }}</p>
        <template v-if="preview.periodMs > 0 && type !== 'HUNTING'">
          <div class="chips">
            <span>{{ Number((preview.periodMs / 1000).toFixed(3)) }} 秒 / 轮</span>
            <span>基础产出 × {{ selected.quantity }}</span>
            <span>额外产出 {{ percent(preview.extraPpm) }}</span>
            <span v-if="selected.rareItem">
              <InkIcon :code="selected.rareItem" />{{ selected.rareItem }} {{ percent(preview.rarePpm) }}
            </span>
          </div>
          <p v-if="type === 'GATHERING'">
            预计每小时
            {{
              ((3600000 / preview.periodMs) * (selected.quantity + preview.extraPpm / 1e6)).toFixed(1)
            }}
            件{{ selected.targetCode }}
          </p>
          <p v-if="type === 'CRAFTING'">
            成功率 {{ percent(preview.successPpm) }} · 节省率 {{ percent(preview.savingPpm) }} ·
            不计节省可尝试 {{ preview.maxRounds }} 轮
          </p>
          <div v-if="preview.qualityPpm" class="chips">
            <span v-for="(v, k) in preview.qualityPpm" :key="k">{{ k }} {{ percent(v) }}</span>
          </div>
        </template>
        <p v-if="!preview.available" class="danger">{{ preview.reason }}</p>
        <p v-for="m in preview.missing" :key="m.itemCode" class="danger">
          {{ m.itemCode }} 还缺 {{ m.shortage }}
        </p>
        <p v-if="!active && s.activity">切换后会放弃当前未完成轮次，已入账收益保留。</p>
        <p>
          自然结束后 · {{ s.defaultActivity ? label(s.defaultActivity) : '空闲' }}。同目标或条件不足时空闲。
        </p>
        <GameButton
          class="wide"
          primary
          :busy="game.busy"
          :disabled="game.locked || active || !preview.available"
          @click="start"
          >{{ action }}</GameButton
        >
      </template>
      <p v-else>等待读取目标详情…</p>
    </template>
  </GamePanel>
  <Breakthrough v-if="type === 'CULTIVATION'" />
</template>
