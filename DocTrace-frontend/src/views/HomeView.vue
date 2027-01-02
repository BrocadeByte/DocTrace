<script setup lang="ts">
import { onMounted, onUnmounted, ref, shallowRef } from 'vue'
import LoginModal from '@/components/LoginModal.vue'
import HomepageRenderer from '@/components/homepage/HomepageRenderer.vue'
import { homepage, type Published } from '@/api/homepage'
import { imageUrl } from '@/types/homepage'

const current = shallowRef<Published>()
const login = ref(false)
const initialMode = ref<'login' | 'register'>('login')

function openLogin(mode: 'login' | 'register' = 'login') {
  initialMode.value = mode
  login.value = true
}

const icon = document.querySelector<HTMLLinkElement>('link[rel="icon"]')
const defaultIcon = icon?.href ?? ''
const description = document.createElement('meta')
description.name = 'description'
let timer: number
let disposed = false
let pending = false

async function refresh() {
  if (pending || login.value) return
  pending = true
  try {
    const result = await homepage.published(current.value?.version ?? -1)
    if (disposed || login.value || result.version === current.value?.version) return
    const site = result.config?.site
    document.title = site?.title || (site?.name || 'DocTrace') + ' · 知识工作台'
    description.content = site?.description ?? ''
    if (icon) icon.href = imageUrl(site?.favicon ?? '') || defaultIcon
    current.value = result
  } catch {
    // 首次加载失败使用内置页面，之后网络中断时保留最后一个可用版本。
    current.value ??= { version: -1, config: null }
  } finally {
    pending = false
  }
}

onMounted(() => {
  document.head.append(description)
  void refresh()
  timer = window.setInterval(refresh, 30000)
  window.addEventListener('focus', refresh)
})
onUnmounted(() => {
  disposed = true
  description.remove()
  if (icon) icon.href = defaultIcon
  window.clearInterval(timer)
  window.removeEventListener('focus', refresh)
})
</script>

<template>
  <LoginModal v-model:visible="login" :initial-mode="initialMode" />
  <HomepageRenderer v-if="current" :key="current.version" :config="current.config" :version="current.version" @login="openLogin" />
  <div v-else class="loading" role="status">正在加载首页…</div>
</template>

<style scoped>
.loading { display: grid; place-items: center; height: 100vh; color: var(--text-muted); }
</style>
