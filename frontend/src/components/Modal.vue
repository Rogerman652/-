<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount } from 'vue'
defineProps<{ title: string }>()
defineEmits<{ close: [] }>()
const box = ref<HTMLDialogElement>()
let previous: HTMLElement | null
onMounted(() => {
  previous = document.activeElement as HTMLElement
  box.value?.showModal()
  box.value?.querySelector('h2')?.focus()
})
onBeforeUnmount(() => {
  box.value?.close()
  previous?.focus()
})
</script>
<template>
  <dialog ref="box" class="panel" :aria-label="title" @cancel.prevent="$emit('close')">
    <h2 tabindex="-1">{{ title }}</h2>
    <slot />
    <button class="wide" @click="$emit('close')">关闭</button>
  </dialog>
</template>
