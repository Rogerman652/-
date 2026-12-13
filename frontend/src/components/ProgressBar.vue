<script setup lang="ts">
import { computed } from 'vue'
const p = defineProps<{
  title: string
  value: string | number
  max: string | number
  caption?: string
  tone?: string
}>()
const pct = computed(() =>
  Number(p.max) > 0 ? Math.min(100, Math.max(0, (100 * Number(p.value)) / Number(p.max))) : 0,
)
</script>
<template>
  <div class="meter" :class="tone">
    <div class="split">
      <span>{{ title }}</span
      ><b>{{ caption ?? value + ' / ' + max }}</b>
    </div>
    <div role="progressbar" :aria-label="title" :aria-valuenow="Math.round(pct)" class="track">
      <i :style="{ width: pct + '%' }"></i>
    </div>
  </div>
</template>
