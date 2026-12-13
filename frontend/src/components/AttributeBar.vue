<script setup lang="ts">
import ProgressBar from './ProgressBar.vue'
defineProps<{ hp: number; maxHp: number; qi: number; maxQi: number }>()
</script>
<template>
  <ProgressBar title="生命" :value="hp" :max="maxHp" tone="life" />
  <ProgressBar title="斗气" :value="qi" :max="maxQi" tone="qi" />
</template>
