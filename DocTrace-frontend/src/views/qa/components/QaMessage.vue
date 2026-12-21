<script setup lang="ts">
import ChatMessageFrame from '@/components/ChatMessageFrame.vue'
import ChatSources from '@/components/ChatSources.vue'
import { computed } from 'vue'
import { marked } from 'marked'
import type { QaMessage } from '../composables/useQaSessions'
import type { CitationItem } from '@/api/qa'
import CitationRail from './CitationRail.vue'
import EvidenceOverviewPanel from './EvidenceOverviewPanel.vue'

const props = defineProps<{
  message: QaMessage
}>()

const emit = defineEmits<{
  'inspect-citation': [citation: CitationItem]
}>()

marked.setOptions({
  gfm: true,
  breaks: true,
})

const rendered = computed(() => {
  if (props.message.role === 'user') {
    return ''
  }
  const raw = props.message.content || ''
  if (!raw.trim()) return ''
  try {
    return marked.parse(raw) as string
  } catch {
    return `<p>${escapeHtml(raw)}</p>`
  }
})

function escapeHtml(s: string): string {
  return s.replace(/[&<>"']/g, (c) => {
    const map: Record<string, string> = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }
    return map[c] ?? c
  })
}

function formatTime(ts: number): string {
  const d = new Date(ts)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`
}
</script>

<template>
  <ChatMessageFrame
    :role="message.role"
    :time="formatTime(message.createdAt)"
    :copy-text="message.role === 'assistant' && message.answered && !message.pending ? message.content : undefined"
  >
    <template v-if="message.role === 'user'">{{ message.content }}</template>
    <!-- Assistant pending / thinking (no content yet) -->
    <div v-else-if="message.pending && !message.content" class="qa-msg__thinking">
      <span class="qa-msg__thinking-dot" />
      <span class="qa-msg__thinking-dot" />
      <span class="qa-msg__thinking-dot" />
      <span class="qa-msg__thinking-label">正在检索知识库并生成回答…</span>
    </div>

    <!-- Assistant streaming content -->
    <div v-else-if="message.pending" class="qa-msg__streaming">
      <div class="qa-msg__markdown chat-markdown" v-html="rendered" />
      <span class="qa-msg__cursor" />
    </div>

    <!-- Assistant refused -->
    <div v-else-if="message.answered === false" class="qa-msg__refused">
      <div class="qa-msg__refused-head">
        <div class="qa-msg__refused-icon">
          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
            <circle cx="12" cy="12" r="10" />
            <line x1="12" y1="8" x2="12" y2="12" />
            <line x1="12" y1="16" x2="12.01" y2="16" />
          </svg>
        </div>
        <span class="qa-msg__refused-title">未能回答</span>
        <code v-if="message.reasonCode" class="qa-msg__refused-code">{{ message.reasonCode }}</code>
      </div>
      <p class="qa-msg__refused-text">
        {{ message.reasonMessage || '检索结果的置信度不足以给出可靠回答。请尝试补充更多上下文，或先在文档中心确认相关资料已上传并完成处理。' }}
      </p>
    </div>

    <!-- Assistant answer markdown -->
    <div v-else class="qa-msg__markdown chat-markdown" v-html="rendered" />

    <template v-if="message.role === 'assistant' && (message.evidenceOverview || message.citations?.length)" #sources>
      <ChatSources :count="message.citations?.length || message.evidenceOverview?.evidenceCount || 0"
        :expanded="!!message.evidenceOverview?.warnings.length">
        <EvidenceOverviewPanel v-if="message.evidenceOverview" :overview="message.evidenceOverview" />
        <CitationRail v-if="message.citations?.length" :citations="message.citations" @inspect="c => emit('inspect-citation', c)" />
      </ChatSources>
    </template>
  </ChatMessageFrame>
</template>

<style scoped>
.qa-msg__thinking {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 14px;
  background: #fff;
  border: 1px solid var(--border-default);
  border-radius: 100px;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.03);
}

.qa-msg__thinking-dot {
  display: inline-block;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--brand-primary);
  animation: thinking-bounce 1.3s ease-in-out infinite;
}

.qa-msg__thinking-dot:nth-child(2) { animation-delay: 0.15s; }
.qa-msg__thinking-dot:nth-child(3) { animation-delay: 0.3s; }

@keyframes thinking-bounce {
  0%, 80%, 100% { transform: scale(0.5); opacity: 0.4; }
  40% { transform: scale(1); opacity: 1; }
}

.qa-msg__thinking-label {
  margin-left: 6px;
  font-size: 0.8rem;
  color: var(--text-secondary);
  letter-spacing: 0.01em;
}

/* Streaming */
.qa-msg__streaming {
  display: inline;
}

.qa-msg__cursor {
  display: inline-block;
  width: 1px;
  height: 1.15em;
  margin-left: 1px;
  background: var(--brand-primary, #3b82f6);
  vertical-align: text-bottom;
  animation: cursor-blink 1s step-end infinite;
}

@keyframes cursor-blink {
  0%, 100% { opacity: 1; }
  50% { opacity: 0; }
}

/* Refused */
.qa-msg__refused {
  padding: 14px 16px;
  background: rgba(239, 68, 68, 0.04);
  border: 1px solid rgba(239, 68, 68, 0.15);
  border-radius: 10px;
}

.qa-msg__refused-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
}

.qa-msg__refused-icon {
  display: flex;
  color: #dc2626;
}

.qa-msg__refused-title {
  font-family: 'Poppins', sans-serif;
  font-size: 0.85rem;
  font-weight: 700;
  color: #dc2626;
}

.qa-msg__refused-code {
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.7rem;
  font-weight: 600;
  color: #b91c1c;
  background: rgba(239, 68, 68, 0.1);
  padding: 2px 8px;
  border-radius: 4px;
}

.qa-msg__refused-text {
  margin: 0;
  font-size: 0.87rem;
  color: var(--text-secondary);
  line-height: 1.6;
}

/* Markdown styles — scoped :deep for v-html */
.qa-msg__markdown {
  font-size: 0.93rem;
  line-height: 1.7;
  color: var(--text-primary);
  word-break: break-word;
}

.qa-msg__markdown :deep(h1),
.qa-msg__markdown :deep(h2),
.qa-msg__markdown :deep(h3),
.qa-msg__markdown :deep(h4) {
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-weight: 700;
  color: var(--text-primary);
  line-height: 1.3;
  margin: 16px 0 8px;
}

.qa-msg__markdown :deep(h1) { font-size: 1.4rem; }
.qa-msg__markdown :deep(h2) { font-size: 1.2rem; }
.qa-msg__markdown :deep(h3) { font-size: 1.05rem; }
.qa-msg__markdown :deep(h4) { font-size: 0.95rem; }

.qa-msg__markdown :deep(p) {
  margin: 10px 0;
}

.qa-msg__markdown :deep(ul),
.qa-msg__markdown :deep(ol) {
  margin: 10px 0;
  padding-left: 24px;
}

.qa-msg__markdown :deep(ul) { list-style: disc; }
.qa-msg__markdown :deep(ol) { list-style: decimal; }

.qa-msg__markdown :deep(li) {
  margin: 4px 0;
  padding-left: 3px;
}

.qa-msg__markdown :deep(li::marker) {
  color: var(--brand-primary);
}

.qa-msg__markdown :deep(code) {
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.84em;
  padding: 1px 6px;
  background: rgba(15, 23, 42, 0.06);
  border-radius: 4px;
  color: var(--brand-primary-dark);
}

.qa-msg__markdown :deep(pre) {
  margin: 12px 0;
  padding: 14px 16px;
  background: #0f172a;
  border-radius: 10px;
  overflow-x: auto;
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.82rem;
  line-height: 1.6;
  color: #e2e8f0;
  border: 1px solid #1e293b;
  box-shadow: 0 4px 14px rgba(15, 23, 42, 0.15);
}

.qa-msg__markdown :deep(pre code) {
  padding: 0;
  background: transparent;
  color: inherit;
  font-size: inherit;
}

.qa-msg__markdown :deep(blockquote) {
  margin: 12px 0;
  padding: 8px 16px;
  border-left: 3px solid var(--brand-primary);
  background: rgba(74, 144, 217, 0.06);
  border-radius: 0 6px 6px 0;
  color: var(--text-secondary);
  font-style: italic;
}

.qa-msg__markdown :deep(a) {
  color: var(--brand-primary);
  text-decoration: underline;
  text-underline-offset: 2px;
  text-decoration-thickness: 1px;
  transition: color 0.15s ease;
}

.qa-msg__markdown :deep(a:hover) {
  color: var(--brand-primary-dark);
}

.qa-msg__markdown :deep(strong) {
  font-weight: 700;
  color: var(--text-primary);
}

.qa-msg__markdown :deep(hr) {
  margin: 18px 0;
  border: none;
  border-top: 1px dashed var(--border-default);
}

.qa-msg__markdown :deep(table) {
  width: 100%;
  margin: 12px 0;
  border-collapse: collapse;
  font-size: 0.85rem;
}

.qa-msg__markdown :deep(th),
.qa-msg__markdown :deep(td) {
  padding: 8px 12px;
  border: 1px solid var(--border-default);
  text-align: left;
}

.qa-msg__markdown :deep(th) {
  background: var(--surface-subtle);
  font-weight: 700;
  color: var(--text-primary);
}

.qa-msg__markdown :deep(img) {
  max-width: 100%;
  border-radius: 8px;
  margin: 12px 0;
}

</style>
