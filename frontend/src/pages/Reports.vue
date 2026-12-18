<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import { label, time } from '../format'
import { useGame } from '../store'
import type { Report, Scope } from '../types'
import GamePanel from '../components/GamePanel.vue'
import GainList from '../components/GainList.vue'
defineProps<{ now: number }>()
const scopes: Record<Scope, string> = { offline: '本次离线', current: '当前活动', today: '今日汇总' }
const game = useGame(),
  route = useRoute()
const scope = computed<Scope>(() =>
  route.query.scope === 'current' || route.query.scope === 'today' ? route.query.scope : 'offline',
)
const report = ref<Report>()
let latest = 0
async function refresh() {
  const token = ++latest
  const data = await game.query<Report>('/reports', { scope: scope.value })
  if (latest === token) report.value = data
}
watch(
  scope,
  () => {
    report.value = undefined
    void refresh()
  },
  { immediate: true },
)
watch(() => game.saved?.stateVersion, refresh)
</script>
<template>
  <GamePanel title="挂机记录">
    <div class="chips">
      <RouterLink
        v-for="(name, k) in scopes"
        :key="k"
        :class="{ chosen: k === scope }"
        :to="{ query: { scope: k } }"
        >{{ name }}</RouterLink
      >
    </div>
    <p>仅显示已入账数据，时间按上海时区。各视图可能重叠，请勿相加。</p>
    <template v-if="report">
      <p>{{ time(report.fromMs) }} 至 {{ time(report.toMs) }}</p>
      <p v-if="Object.keys(report.totals).some(key => key.startsWith('实战经验-'))">
        实战经验按完成轮次统计，仅计入开轮功法和斗技实际获得的经验。
      </p>
      <GainList :gains="report.totals" />
      <details v-for="(segment, index) in report.segments" :key="index">
        <summary>{{ label(segment) }} · {{ segment.stopReason || '进行中' }}</summary>
        <p>{{ time(segment.fromMs) }} 至 {{ time(segment.toMs) }}</p>
        <GainList :gains="segment.gains" />
      </details>
    </template>
    <button v-else @click="refresh">重新读取记录</button>
  </GamePanel>
</template>
