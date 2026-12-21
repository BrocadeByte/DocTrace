<script setup lang="ts">
import { ref, watch, nextTick } from 'vue'
import type { ConfirmationChoice, AssistantCitationItem, AssistantToolMode } from '@/types/assistant'
import AssistantMessage, { type UiAssistantMessage } from './AssistantMessage.vue'

const props = defineProps<{
  messages: UiAssistantMessage[]
  sessionId: number | null
  sessionTitle: string
  mode: AssistantToolMode
  groupName: string
  loadingHistory: boolean
  waiting: boolean
}>()

const emit = defineEmits<{
  'update:mode': [mode: AssistantToolMode]
  'inspect-citation': [citation: AssistantCitationItem, groupId: number | null]
  retry: []
  resolve: [message: UiAssistantMessage, choice: ConfirmationChoice]
}>()

const scrollRef = ref<HTMLElement | null>(null)
const isAtBottom = ref(true)

function scrollToBottom(smooth = true) {
  const el = scrollRef.value
  if (!el) return
  el.scrollTo({ top: el.scrollHeight, behavior: smooth ? 'smooth' : 'auto' })
}

function onScroll() {
  const el = scrollRef.value
  if (!el) return
  const threshold = 80
  isAtBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < threshold
}

watch(
  () => props.messages.length,
  async () => {
    await nextTick()
    if (isAtBottom.value) scrollToBottom(true)
  },
)

watch(
  () => props.sessionId,
  async () => {
    await nextTick()
    scrollToBottom(false)
    isAtBottom.value = true
  },
)

// Stream deltas: when last assistant message content length changes
watch(
  () => props.messages[props.messages.length - 1]?.content.length ?? 0,
  async () => {
    await nextTick()
    if (isAtBottom.value) scrollToBottom(false)
  },
)
</script>

<template>
  <div class="atx">
    <!-- Sticky header -->
    <header class="atx__head">
      <div class="atx__head-left">
        <h2 class="atx__title" :title="sessionTitle">
          <span class="atx__title-pulse" />
          <span>{{ sessionTitle || '未命名会话' }}</span>
        </h2>
      </div>

      <div class="atx__head-right">
        <span class="session-kind">{{ waiting && !messages.at(-1)?.streaming ? '待确认' : mode === 'KB_SEARCH' ? '知识库检索' : '对话' }}</span>
      </div>
    </header>

    <!-- Scroll area -->
    <div ref="scrollRef" class="atx__scroll" @scroll="onScroll">
      <!-- Loading history skeleton -->
      <div v-if="loadingHistory" class="atx__loading">
        <div class="atx__loading-ring" />
        <span>加载历史消息…</span>
      </div>

      <div v-else class="atx__thread">
        <AssistantMessage
          v-for="(m, index) in messages"
          :can-retry="index === messages.length - 1 && !waiting"
          :key="m.localId"
          :message="m"
          @inspect-citation="(c) => emit('inspect-citation', c, m.groupId)"
          @retry="emit('retry')"
          @resolve="choice => emit('resolve', m, choice)"
        />
      </div>
    </div>

    <!-- Scroll-to-bottom fab -->
    <button
      v-show="!isAtBottom"
      class="atx__scroll-btn"
      type="button"
      @click="scrollToBottom(true)"
    >
      <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round">
        <line x1="12" y1="5" x2="12" y2="19" />
        <polyline points="19 12 12 19 5 12" />
      </svg>
      <span>最新</span>
    </button>
  </div>
</template>

<style scoped>
.atx {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: #fff;
  position: relative;
}

.atx > * {
  position: relative;
  z-index: 1;
}

.atx__loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 80px 20px;
  color: var(--text-muted);
  font-size: 0.85rem;
}

.atx__loading-ring {
  width: 18px;
  height: 18px;
  border: 2px solid var(--surface-muted);
  border-top-color: var(--brand-primary);
  border-radius: 50%;
  animation: atx-spin 0.7s linear infinite;
}

@keyframes atx-spin {
  to { transform: rotate(360deg); }
}

/* Scroll-to-bottom */
.atx__scroll-btn {
  position: absolute;
  right: 24px;
  bottom: 16px;
  z-index: 10;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 6px 14px;
  font-family: inherit;
  font-size: 0.76rem;
  font-weight: 600;
  color: #fff;
  background: linear-gradient(135deg, var(--brand-primary), var(--brand-primary-dark));
  border: none;
  border-radius: 100px;
  cursor: pointer;
  box-shadow: 0 6px 20px rgba(74, 144, 217, 0.3);
  animation: fade-in 0.2s ease-out;
}

@keyframes fade-in {
  from { opacity: 0; transform: translateY(6px); }
  to   { opacity: 1; transform: translateY(0); }
}

.atx__scroll-btn:hover {
  transform: translateY(-1px);
  box-shadow: 0 10px 24px rgba(74, 144, 217, 0.4);
}
</style>
