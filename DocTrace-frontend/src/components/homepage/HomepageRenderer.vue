<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { defaults, webUrl, type Homepage } from '@/types/homepage'
import LandingPage from './LandingPage.vue'
import { htmlDocument } from './html'

const props = defineProps<{ config: Homepage | null; version: number; preview?: boolean }>()
const emit = defineEmits<{ login: [mode?: 'login' | 'register'] }>()
const original = defaults()
const page = computed(() => props.config?.mode && props.config.mode !== 'DEFAULT' ? props.config : original)
const source = computed(() => page.value.mode === 'HTML' ? htmlDocument(page.value, props.version, !!props.preview) : '')
const url = computed(() => {
  const link = page.value.url
  return page.value.mode === 'EXTERNAL' && webUrl(link) && new URL(link).origin !== location.origin ? link : ''
})
const failed = ref(false)
let timer: number | undefined
function loaded() { window.clearTimeout(timer) }
watch(url, value => {
  loaded()
  failed.value = false
  if (value) timer = window.setTimeout(() => { failed.value = true }, 15000)
}, { immediate: true })
onUnmounted(loaded)
</script>

<template>
  <div v-if="page.mode === 'HTML' || (url && !failed)" class="embedded">
    <iframe v-if="page.mode === 'HTML'" title="自定义首页" :srcdoc="source"
      :sandbox="preview ? '' : 'allow-top-navigation-by-user-activation allow-popups allow-popups-to-escape-sandbox'" referrerpolicy="no-referrer" />
    <iframe v-else :key="url" title="外部首页" :src="url" sandbox="allow-scripts" referrerpolicy="no-referrer"
      @load="loaded" @error="failed = true" />
    <div class="shortcuts">
      <button v-if="url" @click="failed = true">查看默认首页</button>
      <button v-if="page.showLogin" @click="emit('login')">登录</button>
    </div>
  </div>
  <p v-else-if="preview && page.mode === 'EXTERNAL' && !url" class="hint">请输入与本站不同源的完整外部网址</p>
  <LandingPage v-else :page="page.mode === 'EXTERNAL' ? original : page" :preview="!!preview" @login="emit('login', $event)" />
</template>

<style scoped>
.embedded, iframe { width: 100%; height: 100dvh; border: 0; display: block; }
.shortcuts { position: fixed; top: 16px; right: 20px; display: flex; gap: 8px; }
.shortcuts button { color: white; background: #243154; border-radius: 9px; padding: 9px 18px; box-shadow: var(--shadow-md); }
.hint { text-align: center; padding: 24vh 20px; color: var(--text-muted); }
</style>
