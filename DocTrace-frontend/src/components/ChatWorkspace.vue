<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'

defineProps<{ label: string }>()
const mobile = window.matchMedia('(max-width: 900px)')
const narrow = ref(mobile.matches)
const open = ref(false)
function resize() {
  narrow.value = mobile.matches
  open.value = false
}
onMounted(() => mobile.addEventListener('change', resize))
onUnmounted(() => mobile.removeEventListener('change', resize))
function close() { open.value = false }
</script>

<template>
  <div class="chat-workspace">
    <template v-if="narrow">
      <button type="button" class="history-trigger" @click="open = true">
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round">
          <path d="M3 5v5h5M3 10a9 9 0 1 1 1 7m8-10v5l3 2"/>
        </svg>
        {{ label }}
        <span aria-hidden="true">›</span>
      </button>
      <el-drawer v-model="open" direction="ltr" size="min(88vw, 330px)" :title="label"
        class="chat-history-drawer" append-to-body>
        <slot name="history" :close="close" />
      </el-drawer>
    </template>
    <slot v-else name="history" :close="close" />
    <section class="chat-main"><slot /></section>
  </div>
</template>

<style scoped>
.chat-workspace { display:flex; height:100%; border-radius:16px; border:1px solid var(--border-default); overflow:hidden; background:white; box-shadow:0 2px 8px #15285204; }
.chat-main { display:flex; flex:1; flex-direction:column; min-width:0; min-height:0; position:relative; background:#fafbfe; }
.history-trigger { display:flex; align-items:center; gap:8px; padding:9px 15px; color:var(--brand-primary-dark); background:white; border-bottom:1px solid var(--border-default); font-size:13px; font-weight:600; }
.history-trigger span { margin-left:auto; font-size:18px; }
@media(max-width:900px) { .chat-workspace { flex-direction:column; } }
@media(max-width:768px) { .chat-workspace { border:0; border-radius:0; } }
</style>
