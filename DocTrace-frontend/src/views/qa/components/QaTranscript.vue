<script setup lang="ts">
import { ref, watch, nextTick } from 'vue'
import type { QaMessage as QaMessageType } from '../composables/useQaSessions'
import type { CitationItem } from '@/api/qa'
import QaMessage from './QaMessage.vue'

const props = defineProps<{
  messages: QaMessageType[]
  sessionId: string
  groupName: string
}>()

const emit = defineEmits<{
  'inspect-citation': [citation: CitationItem]
}>()

const scrollRef = ref<HTMLElement | null>(null)
const follow = ref(true)
function onScroll() {
  const el = scrollRef.value
  if (el) follow.value = el.scrollHeight - el.scrollTop - el.clientHeight < 80
}

function scrollToBottom(smooth = true) {
  const el = scrollRef.value
  if (!el) return
  el.scrollTo({ top: el.scrollHeight, behavior: smooth ? 'smooth' : 'auto' })
}

watch(
  () => props.messages.length,
  async () => {
    await nextTick()
    scrollToBottom(true)
  },
)

watch(
  () => props.sessionId,
  async () => {
    await nextTick()
    scrollToBottom(false)
  },
)

// Also react to pending → answered content mutations
watch(
  () => props.messages.at(-1)?.content,
  async () => {
    await nextTick()
    if (follow.value) scrollToBottom(false)
  },
)
</script>

<template>
  <div class="qa-transcript">
    <header class="qa-transcript__head">
      <div class="qa-transcript__head-left">
        <h2 class="qa-transcript__title">
          <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
            <ellipse cx="12" cy="5" rx="9" ry="3" />
            <path d="M3 5v7c0 1.7 4 3 9 3s9-1.3 9-3V5" />
            <path d="M3 12v7c0 1.7 4 3 9 3s9-1.3 9-3v-7" />
          </svg>
          <span>{{ groupName || '未指定知识库' }}</span>
        </h2>
      </div>
      <div class="qa-transcript__head-right">
        <span class="qa-transcript__counter">
          <span class="qa-transcript__counter-num">{{ messages.length }}</span>
          <span class="qa-transcript__counter-label">条消息</span>
        </span>
      </div>
    </header>

    <div ref="scrollRef" class="qa-transcript__scroll" @scroll="onScroll">
      <div class="qa-transcript__paper">
        <QaMessage
          v-for="msg in messages"
          :key="msg.id"
          :message="msg"
          @inspect-citation="(c) => emit('inspect-citation', c)"
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.qa-transcript {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: #fff;
  position: relative;
}

</style>
