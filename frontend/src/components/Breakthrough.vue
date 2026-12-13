<script setup lang="ts">
import { computed, ref } from 'vue'
import { useGame } from '../store'
import { percent, owned } from '../format'
import type { Breakthrough, Result } from '../types'
import GamePanel from './GamePanel.vue'
import GameButton from './GameButton.vue'
import InkIcon from './InkIcon.vue'
const game = useGame()
const s = computed(() => game.saved!)
const pill = ref(false)
const plan = ref<Breakthrough>()
const result = ref<Result>()
async function preview() {
  plan.value = undefined
  result.value = undefined
  plan.value = await game.act<Breakthrough>('/breakthrough/preview', {
    pillCode: pill.value ? '聚气散' : null,
  })
}
async function submit(confirm: boolean) {
  const attemptId = plan.value?.attemptId
  if (!attemptId) return
  if (confirm) result.value = await game.act<Result>('/breakthrough/confirm', { attemptId })
  else if (await game.act('/breakthrough/cancel', { attemptId })) game.notice = '已取消，不扣除材料。'
  plan.value = undefined
}
</script>
<template>
  <GamePanel title="大境界突破">
    <div v-if="result" role="status">
      <h3>{{ result.success ? '突破成功' : '突破失败' }}</h3>
      <p v-if="!result.success">
        损失修为 {{ result.loss }}，储备补入 {{ result.restored }}，下次成功率
        {{ percent(result.nextSuccessPpm) }}。
      </p>
    </div>
    <p v-if="s.realm === '斗者'">已突破至斗者。当前版本开放至斗者后期。</p>
    <template v-else>
      <p>小境界自动晋升。突破斗者需手动确认。已连续失败 {{ s.failures }} 次。</p>
      <label class="check"
        ><input type="checkbox" v-model="pill" :disabled="game.locked" @change="preview" />使用聚气散（持有
        {{ owned(s.inventory, '聚气散') }}）</label
      >
      <GameButton :busy="game.busy" :disabled="game.locked" @click="preview">{{
        plan ? '重新预览' : '预览突破'
      }}</GameButton>
      <div v-if="plan">
        <h3>{{ plan.targetRealm }} · 成功率 {{ percent(plan.successPpm) }}</h3>
        <p>
          基础 {{ percent(plan.basePpm) }} ＋ 丹药 {{ percent(plan.pillPpm) }} ＋ 保底
          {{ percent(plan.pityPpm) }}
        </p>
        <p>所需修为 {{ plan.requiredCultivation }} · 失败损失 {{ plan.loss }}</p>
        <p v-for="m in plan.materials" :key="m.itemCode">
          <InkIcon :code="m.itemCode" />{{ m.itemCode }} {{ m.owned }} / {{ m.required }}
          <span class="danger" v-if="Number(m.shortage)">缺少 {{ m.shortage }}</span>
        </p>
        <p v-if="plan.reason">{{ plan.reason }}</p>
        <div class="chips" v-if="plan.attemptId">
          <GameButton :disabled="game.locked" @click="submit(false)">取消突破</GameButton>
          <GameButton primary :disabled="game.locked || !plan.available" @click="submit(true)"
            >确认突破</GameButton
          >
        </div>
      </div>
    </template>
  </GamePanel>
</template>
