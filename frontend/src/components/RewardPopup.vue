<script setup lang="ts">
import { useGame } from '../store'
import { time } from '../format'
import GainList from './GainList.vue'
import Modal from './Modal.vue'
const game = useGame()
</script>
<template>
  <Modal v-if="game.offline" title="本次离线收获" @close="game.offline = undefined">
    <p>{{ time(game.offline.fromMs) }} 至 {{ time(game.offline.toMs) }} · 已入账</p>
    <GainList :gains="game.offline.totals" />
    <RouterLink class="button wide" to="/reports?scope=offline" @click="game.offline = undefined"
      >查看记录</RouterLink
    >
  </Modal>
</template>
