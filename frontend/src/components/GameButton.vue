<script setup lang="ts">
defineProps<{ primary?: boolean; danger?: boolean; busy?: boolean; disabled?: boolean }>()
</script>
<template>
  <button type="button" :class="{ primary, danger }" :disabled="disabled || busy" :aria-busy="busy">
    <template v-if="busy">提交中…</template><slot v-else />
  </button>
</template>
