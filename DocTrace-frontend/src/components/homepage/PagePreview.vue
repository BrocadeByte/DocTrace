<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, shallowRef } from 'vue'
import { ElMessage } from 'element-plus'
import HomepageRenderer from './HomepageRenderer.vue'
import type { Homepage } from '@/types/homepage'

defineProps<{ page: Homepage; version: number }>()
const sizes = { 电脑: 1366, 平板: 768, 手机: 390 }
const width = ref(1366)
const full = ref(false)
const canvas = ref<HTMLDivElement>()
const frame = ref<HTMLIFrameElement>()
const body = shallowRef<HTMLElement>()
const available = ref(0)
const height = ref(0)
const scale = computed(() => Math.min(1, available.value / width.value))
let observer: ResizeObserver

function focusSection(id: string) {
  nextTick(() => body.value?.ownerDocument.getElementById(id)?.scrollIntoView({ block: 'start' }))
}
defineExpose({ focusSection })
function escape(event: KeyboardEvent) {
  if (event.key === 'Escape') full.value = false
}
function attach() {
  const doc = frame.value?.contentDocument
  if (!doc || doc.body === body.value) return
  doc.documentElement.lang = 'zh-CN'
  document.head.querySelectorAll('style,link[rel="stylesheet"]').forEach(el => doc.head.append(el.cloneNode(true)))
  doc.addEventListener('click', e => {
    const link = (e.target as Element)?.closest('a')
    if (!link) return
    e.preventDefault()
    const href = link.getAttribute('href')
    if (href?.startsWith('#')) focusSection(href.slice(1))
  })
  doc.addEventListener('keydown', escape)
  body.value = doc.body
}
onMounted(() => {
  observer = new ResizeObserver(([entry]) => {
    if (!entry) return
    available.value = entry.contentRect.width
    height.value = entry.contentRect.height
  })
  observer.observe(canvas.value!)
  window.addEventListener('keydown', escape)
  attach()
})
onUnmounted(() => { observer.disconnect(); window.removeEventListener('keydown', escape) })
</script>

<template>
  <div class="monitor" :class="{ full }">
    <div class="toolbar">
      <strong>实时预览</strong>
      <div class="devices">
        <button v-for="(px, name) in sizes" :key="name" :class="{ active: width === px }" @click="width = px">{{ name }}</button>
      </div>
      <el-button link type="primary" @click="full = !full">{{ full ? '退出全屏' : '全屏预览' }}</el-button>
    </div>
    <div ref="canvas" class="canvas">
      <iframe ref="frame" title="首页预览" @load="attach"
        :style="{ width: width + 'px', height: Math.round(height / (scale || 1)) + 'px', transform: 'translateX(-50%) scale(' + scale + ')' }" />
      <Teleport v-if="body" :to="body">
        <HomepageRenderer :config="page" :version="version" preview @login="ElMessage.info('访客点击后将打开登录窗口')" />
      </Teleport>
    </div>
    <div class="scale">{{ width }} px · {{ Math.round(scale * 100) }}% </div>
  </div>
</template>

<style scoped>
.monitor { display: flex; flex-direction: column; height: 100%; min-width: 0; padding: 0 16px; background: #f1f4fa; border: 1px solid var(--border-default); border-radius: 14px; }
.full { position: fixed; inset: 0; z-index: 1600; border: 0; border-radius: 0; }
.toolbar { display: flex; gap: 8px; align-items: center; justify-content: space-between; flex-wrap: wrap; padding: 13px 0; font-size: 14px; }
.devices { display: flex; padding: 3px; background: #e3e8f2; border-radius: 9px; }
.devices button { padding: 5px 12px; border-radius: 7px; background: transparent; color: var(--text-muted); }
.devices .active { color: var(--brand-primary); background: white; box-shadow: var(--shadow-xs); }
.canvas { flex: 1; position: relative; overflow: hidden; border-radius: 9px; }
iframe { position: absolute; left: 50%; top: 0; transform-origin: center top; border: 0; background: white; border-radius: 9px; }
.scale { text-align: center; font-size: 12px; color: var(--text-muted); padding: 7px 0; }
</style>
