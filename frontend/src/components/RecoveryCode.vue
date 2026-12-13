<script setup lang="ts">
import { ref } from 'vue'
defineProps<{ code: string; account: string; loggedIn: boolean }>()
defineEmits<{ done: [] }>()
const field = ref<HTMLTextAreaElement>()
const copyHint = ref('')
async function copy() {
  if (!field.value) return
  try {
    await navigator.clipboard.writeText(field.value.value)
    copyHint.value = '已复制，请妥善离线保存。'
  } catch {
    field.value.select()
    copyHint.value = '未能自动复制，请手动复制选中内容。'
  }
}
</script>
<template>
  <h2>请保存恢复码</h2>
  <p>账号 {{ account }} · 恢复码只显示一次，离开后无法再查看。请将账号与恢复码一同离线保存。</p>
  <textarea ref="field" aria-label="恢复码" readonly :value="code" rows="3"></textarea>
  <button class="wide" @click="copy">复制</button>
  <p aria-live="polite">{{ copyHint }}</p>
  <button class="primary wide" @click="$emit('done')">
    {{ loggedIn ? '我已保存' : '我已保存，去登录' }}
  </button>
</template>
