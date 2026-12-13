<script setup lang="ts">
defineProps<{ title?: string }>()
</script>
<template>
  <section class="panel">
    <h2 v-if="title"><span class="diamond"></span>{{ title }}</h2>
    <slot />
  </section>
</template>
