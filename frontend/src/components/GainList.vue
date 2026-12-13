<script setup lang="ts">
import type { Gains } from '../types'
defineProps<{ gains: Gains }>()
</script>
<template>
  <dl v-if="Object.keys(gains).length">
    <div v-for="(n, key) in gains" :key="key" class="split">
      <dt>{{ key }}</dt>
      <dd>{{ n }}</dd>
    </div>
  </dl>
  <p v-else class="muted">暂无记录</p>
</template>
