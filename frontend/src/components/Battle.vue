<script setup lang="ts">
import { computed, reactive, watch } from 'vue'
import { useGame } from '../store'
import { duration, owned, percent } from '../format'
import AttributeBar from './AttributeBar.vue'
import ProgressBar from './ProgressBar.vue'
import BattleLog from './BattleLog.vue'
import GameButton from './GameButton.vue'
import InkIcon from './InkIcon.vue'
const game = useGame()
defineProps<{ now: number }>()
const s = computed(() => game.saved!)
const combat = computed(() => s.value.activity?.combat)
const a = computed(() => s.value.attributes)
const m = computed(() => s.value.monster)
const settings = reactive({ hpThresholdPct: 0, qiThresholdPct: 0, stopOnMissing: false })
watch(
  () =>
    [
      s.value.combatSettings.hpThresholdPct,
      s.value.combatSettings.qiThresholdPct,
      s.value.combatSettings.stopOnMissing,
    ].join(':'),
  () => {
    const { hpThresholdPct, qiThresholdPct, stopOnMissing } = s.value.combatSettings
    Object.assign(settings, { hpThresholdPct, qiThresholdPct, stopOnMissing })
  },
  { immediate: true },
)
async function save() {
  if (await game.act('/combat/settings', { ...settings })) game.notice = '用药设置已生效。'
}
</script>
<template>
  <p>{{ m.map }} · 击败 {{ combat?.kills ?? 0 }} 次</p>
  <div class="pair battle">
    <div>
      <h3>{{ s.name }}</h3>
      <AttributeBar :hp="a.hp" :max-hp="a.maxHp" :qi="a.qi" :max-qi="a.maxQi" />
      <p>攻击 {{ a.attack }} · 防御 {{ a.defense }}</p>
      <ProgressBar
        v-if="combat"
        title="出手"
        :value="a.attackIntervalMs - (combat.playerNextAtMs - now)"
        :max="a.attackIntervalMs"
        :caption="duration(combat.playerNextAtMs - now)"
      />
    </div>
    <div>
      <h3>{{ m.name }}</h3>
      <AttributeBar
        :hp="combat?.enemyHp ?? m.hp"
        :max-hp="m.hp"
        :qi="combat?.enemyQi ?? m.qi"
        :max-qi="m.qi"
      />
      <p>攻击 {{ m.attack }} · 防御 {{ m.defense }}</p>
      <ProgressBar
        v-if="combat"
        title="出手"
        :value="m.attackIntervalMs - (combat.enemyNextAtMs - now)"
        :max="m.attackIntervalMs"
        :caption="duration(combat.enemyNextAtMs - now)"
      />
    </div>
    <div class="float-event" v-if="combat && game.events.length" :key="game.events.at(-1)?.seq">
      {{ game.events.at(-1)?.text }}
    </div>
  </div>
  <template v-if="combat">
    <p v-if="combat.respawnAtMs && combat.respawnAtMs > now">
      魔兽刷新倒计时 {{ duration(combat.respawnAtMs - now) }}
    </p>
    <p>
      斗技冷却 {{ duration((s.combatSettings.skillReadyAtMs ?? 0) - now) }} · 用药冷却
      {{ duration((s.combatSettings.medicineReadyAtMs ?? 0) - now) }}
    </p>
  </template>
  <div class="chips">
    额外掉落
    <span v-for="(chance, key) in m.drops" :key="key">
      <InkIcon :code="key" />{{ key }} {{ percent(chance) }}
    </span>
  </div>
  <p>
    战斗装备 ·
    {{
      s.inventory
        .filter((i) => i.category === '装备' && i.slot)
        .map((i) => i.name)
        .join('、') || '未穿戴'
    }}
  </p>
  <p>
    <InkIcon code="回血丹" />回血丹 × {{ owned(s.inventory, '回血丹') }} ·
    <InkIcon code="回气丹" />回气丹 × {{ owned(s.inventory, '回气丹') }}
  </p>
  <form @submit.prevent="save">
    <div class="pair">
      <label
        >自动回血阈值 %<input
          type="number"
          min="0"
          max="99"
          required
          v-model.number="settings.hpThresholdPct"
      /></label>
      <label
        >自动回气阈值 %<input
          type="number"
          min="0"
          max="99"
          required
          v-model.number="settings.qiThresholdPct"
      /></label>
    </div>
    <label class="check"
      ><input type="checkbox" v-model="settings.stopOnMissing" />缺药停战 · 阈值填 0 关闭自动用药</label
    >
    <GameButton type="submit" :disabled="game.locked">保存用药设置</GameButton>
  </form>
  <BattleLog />
</template>
