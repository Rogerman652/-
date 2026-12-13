<script setup lang="ts">
import { ref, computed, nextTick } from 'vue'
import { useGame } from '../store'
import { validate } from '../format'
import type { Recovery } from '../types'
import GameButton from '../components/GameButton.vue'
import RecoveryCode from '../components/RecoveryCode.vue'

type Mode = 'login' | 'register' | 'recover' | 'create' | 'reissue'
const game = useGame()
const mode = ref<Mode>(game.phase === 'create' ? 'create' : 'login')
const recovery = ref<Recovery>()
const titles = {
  login: '登录',
  register: '注册',
  recover: '找回账号',
  create: '创建角色',
  reissue: '重签恢复码',
}
const inputs = {
  login: ['account', 'password'],
  register: ['account', 'password'],
  recover: ['account', 'recoveryCode', 'newPassword'],
  create: ['name'],
  reissue: ['password'],
} as const
const controls = {
  account: ['账号', 'text', 'username', '4～24 位英文字母、数字或下划线'],
  password: ['密码', 'password', 'current-password', '12～64 个字符'],
  newPassword: ['新密码', 'password', 'new-password', '12～64 个字符'],
  recoveryCode: ['恢复码', 'password', 'off', '区分大小写'],
  name: ['角色名', 'text', 'off', '2～12 个汉字、英文字母或数字'],
}
const visible = computed(() => inputs[mode.value])
const values = ref<Record<string, string>>({})
function change(to: Mode) {
  mode.value = to
  game.error = ''
  game.notice = ''
  game.fields = {}
  recovery.value = undefined
  values.value = { account: values.value.account ?? '' }
}
async function submit() {
  if (game.busy) return
  game.error = ''
  game.fields = {}
  const body: Record<string, string> = {}
  for (const key of visible.value) {
    const val = values.value[key] ?? ''
    body[key] = key === 'name' || key === 'account' ? val.trim() : val
    const issue = validate(key, body[key])
    if (issue) game.fields[key] = issue
  }
  if (!Object.keys(game.fields).length) {
    if (mode.value === 'create') await game.create(body.name)
    else {
      recovery.value = await game.auth(mode.value === 'reissue' ? 'recovery-code' : mode.value, body)
      if (recovery.value) values.value = { account: recovery.value.account ?? values.value.account }
    }
  }
  await nextTick()
  document.querySelector<HTMLInputElement>('input[aria-invalid=true]')?.focus()
}
async function finish() {
  const reset = mode.value === 'recover'
  change(game.session?.authenticated ? 'create' : 'login')
  if (reset) await game.init()
}
</script>
<template>
  <main class="gateway">
    <div class="moon-view" aria-hidden="true"></div>
    <div class="brand">
      <span class="seal">斗</span>
      <h1>斗破放置</h1>
      <span class="rule"></span>
    </div>
    <section class="auth panel">
      <template v-if="recovery">
        <p v-if="mode === 'recover'">旧恢复码和全部旧会话已失效，请保存新码后重新登录。</p>
        <p v-if="mode === 'reissue'">旧恢复码已失效。</p>
        <RecoveryCode
          :account="recovery.account ?? game.session?.account ?? ''"
          :code="recovery.recoveryCode"
          :logged-in="!!game.session?.authenticated"
          @done="finish"
        />
      </template>
      <template v-else-if="game.phase === 'loading' || game.phase === 'failed'">
        <h2>{{ game.phase === 'loading' ? '正在读取存档…' : '无法读取存档' }}</h2>
        <p v-if="game.progress">正在结算 {{ game.progress.settledAtMs }} / {{ game.progress.targetAtMs }}</p>
        <p role="alert">{{ game.error }}</p>
        <button v-if="game.phase === 'failed'" @click="game.init">重新读取</button>
      </template>
      <template v-else>
        <div v-if="mode === 'login' || mode === 'register'" class="tabs">
          <button
            v-for="m in ['login', 'register'] as const"
            :key="m"
            :aria-pressed="mode === m"
            :disabled="game.busy"
            @click="change(m)"
          >
            {{ titles[m] }}
          </button>
        </div>
        <h2 v-else>{{ titles[mode] }}</h2>
        <p v-if="mode === 'create'">
          默认世界 · 斗之气前期<br />同一账号在本世界只能创建一个角色，允许重名。创建后暂不能改名或删除。
        </p>
        <p v-if="mode === 'register'">请牢记账号。忘记账号或同时遗失密码和恢复码，将无法自助找回存档。</p>
        <form @submit.prevent="submit">
          <label v-for="key in visible" :key="key">
            {{ controls[key][0] }}
            <input
              v-model="values[key]"
              :name="key"
              :type="controls[key][1]"
              :placeholder="controls[key][3]"
              :autocomplete="mode === 'register' && key === 'password' ? 'new-password' : controls[key][2]"
              :aria-invalid="!!game.fields[key]"
              :aria-describedby="game.fields[key] ? 'error-' + key : undefined"
              :disabled="game.busy"
            />
            <span v-if="game.fields[key]" :id="'error-' + key" class="danger">{{ game.fields[key] }}</span>
          </label>
          <p v-if="game.error" role="alert">{{ game.error }}</p>
          <p v-if="game.notice" role="status">{{ game.notice }}</p>
          <GameButton v-if="game.pending" @click="game.retry">先核对存档，再重试建角</GameButton>
          <GameButton
            v-else
            class="wide"
            primary
            type="submit"
            :busy="game.busy"
            :disabled="mode === 'create' && game.locked"
            >{{ titles[mode] }}</GameButton
          >
        </form>
        <div v-if="game.session?.authenticated" class="split">
          <button
            class="text"
            :disabled="game.busy"
            @click="change(mode === 'create' ? 'reissue' : 'create')"
          >
            {{ mode === 'create' ? '重签恢复码' : '返回建角' }}
          </button>
          <button class="text" :disabled="game.busy" @click="game.auth('logout', {})">退出登录</button>
        </div>
        <button
          v-else
          class="text wide"
          :disabled="game.busy"
          @click="change(mode === 'recover' ? 'login' : 'recover')"
        >
          {{ mode === 'recover' ? '返回登录' : '忘记密码？使用恢复码找回' }}
        </button>
      </template>
    </section>
  </main>
</template>
