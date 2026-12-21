<script setup lang="ts">
import { ref, onUnmounted } from 'vue'
import { ElMessage } from 'element-plus'

const props = defineProps<{
  role: 'user' | 'assistant' | 'tool'
  time: string
  copyText?: string
}>()

const copied = ref(false)
let timer: number | undefined
onUnmounted(() => window.clearTimeout(timer))

async function copy() {
  if (!props.copyText) return
  try {
    await navigator.clipboard.writeText(props.copyText)
    copied.value = true
    window.clearTimeout(timer)
    timer = window.setTimeout(() => { copied.value = false }, 1800)
  } catch {
    ElMessage.warning('无法访问剪贴板，请选中文字后复制')
  }
}
</script>

<template>
  <article class="chat-message" :class="'chat-message--' + role">
    <div class="avatar" aria-hidden="true">
      <svg v-if="role === 'user'" viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round">
        <circle cx="12" cy="8" r="3.7"/><path d="M5 20c0-7 14-7 14 0"/>
      </svg>
      <svg v-else viewBox="0 0 24 24" width="20" height="20" fill="currentColor">
        <path d="M10 3Q11.4 11 19 12.5Q11.4 14 10 22Q8.6 14 1 12.5Q8.6 11 10 3ZM19 1Q19.6 4.5 23 5.2Q19.6 6 19 9.5Q18.3 6 15 5.2Q18.3 4.5 19 1Z"/>
      </svg>
    </div>
    <div class="message-content">
      <header>
        <strong>{{ role === 'user' ? '我' : role === 'tool' ? '工具' : 'DocTrace' }}</strong>
        <slot name="mode" />
        <time>{{ time }}</time>
        <button v-if="copyText" type="button" :title="copied ? '已复制' : '复制回答'" :aria-label="copied ? '已复制' : '复制回答'" @click="copy">
          <svg width="14" height="14" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8" fill="none" stroke-linecap="round" stroke-linejoin="round">
            <path v-if="copied" d="m4 12 5 5L20 6"/>
            <g v-else><rect x="8" y="8" width="13" height="13" rx="3"/><path d="M4 16q-1 0-1-2V6q0-3 3-3h8q2 0 2 2"/></g>
          </svg>
        </button>
      </header>
      <div class="bubble"><slot /></div>
      <slot name="sources" />
    </div>
  </article>
</template>

<style scoped>
.chat-message { display:flex; gap:11px; align-items:flex-start; color:var(--text-primary); }
.chat-message + .chat-message { margin-top:26px; }
.avatar { flex:none; width:32px; height:32px; border-radius:11px; display:grid; place-items:center; background:linear-gradient(145deg,#7786ff,#5146d7); color:white; box-shadow:0 2px 5px #4635c326; }
.message-content { min-width:0; max-width:calc(100% - 65px); }
header { display:flex; gap:9px; min-height:24px; align-items:center; margin-bottom:6px; font-size:13px; }
time { font-size:12px; color:var(--text-muted); font-variant-numeric:tabular-nums; }
button { display:grid; place-items:center; width:25px; height:24px; color:var(--text-muted); border-radius:6px; background:transparent; }
button:hover { background:var(--surface-accent); color:var(--brand-primary); }
.bubble { padding:14px 18px; background:white; border:1px solid var(--border-default); border-radius:4px 16px 16px; font-size:15px; line-height:1.75; overflow-wrap:anywhere; box-shadow:0 2px 4px #1b295205; }
.bubble :deep(.chat-markdown) { overflow-x:auto; }
.bubble :deep(.chat-markdown > :first-child) { margin-top:0; }
.bubble :deep(.chat-markdown > :last-child) { margin-bottom:0; }
.bubble :deep(table) { min-width:100%; }
.bubble :deep(th), .bubble :deep(td) { min-width:6em; }
.chat-message--user { flex-direction:row-reverse; }
.chat-message--user .avatar { border-radius:50%; color:#485678; background:#e4e9f3; box-shadow:none; }
.chat-message--user header { flex-direction:row-reverse; }
.chat-message--user .message-content { max-width:75%; }
.chat-message--user .bubble { width:fit-content; margin-left:auto; background:#e9edff; border-color:#dfe5ff; color:#232e59; padding:11px 16px; border-radius:16px 4px 16px 16px; box-shadow:none; white-space:pre-wrap; }
@media(max-width:600px){
  .chat-message { gap:7px; }
  .avatar { width:26px; height:26px; border-radius:9px; }
  .message-content { max-width:calc(100% - 33px); }
  .chat-message--user .message-content { max-width:82%; }
  .bubble, .chat-message--user .bubble { padding:10px 12px; font-size:14px; }
}
</style>
