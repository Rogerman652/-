<script setup lang="ts">
import type { Item } from '../types'
import InkIcon from './InkIcon.vue'
defineProps<{ item: Item }>()
</script>
<template>
  <button class="slot" :data-quality="item.quality">
    <InkIcon :code="item.itemCode" />
    <span
      >{{ item.name }} × {{ item.quantity
      }}<small>{{ item.quality }} {{ item.slot ? '已装备 · ' + item.slot : item.category }}</small></span
    >
  </button>
</template>
