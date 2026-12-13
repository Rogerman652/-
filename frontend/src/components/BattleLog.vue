<script setup lang="ts">
import { ref, watch, nextTick } from 'vue'
import { useGame } from '../store'
import { time } from '../format'
const box = ref<HTMLElement>()
const game = useGame()
let follow = true
function scroll() {
  const el = box.value
  if (el) follow = el.scrollTop + el.clientHeight >= el.scrollHeight - 12
}
watch(
  () => game.events.at(-1),
  async () => {
    await nextTick()
    if (follow && box.value) box.value.scrollTop = box.value.scrollHeight
  },
)
</script>
<template>
  <details open>
    <summary>战斗日志</summary>
    <div class="log" ref="box" tabindex="0" @scroll="scroll">
      <p v-for="e in game.events" :key="e.seq">{{ time(e.atMs) }} · {{ e.text }}</p>
      <p v-if="!game.events.length">暂无近期事件</p>
    </div>
  </details>
</template>
