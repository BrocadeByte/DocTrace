<script setup lang="ts">
import ChatMessageFrame from '@/components/ChatMessageFrame.vue'
import ChatSources from '@/components/ChatSources.vue'
import ClarificationCard from './ClarificationCard.vue'
import type { AssistantClarification, ConfirmationChoice } from '@/types/assistant'
import { computed } from 'vue'
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import type { WebCitation } from '@/types/assistant'
import type { AssistantCitationItem, AssistantMessageRole, AssistantToolMode } from '@/types/assistant'
import AssistantCitationBar from './AssistantCitationBar.vue'

export interface UiAssistantMessage {
  localId: string
  messageId: number | null
  role: AssistantMessageRole
  content: string
  toolMode: AssistantToolMode | null
  groupId: number | null
  createdAt: string
  clarification?: AssistantClarification | null
  streaming?: boolean
  runId?: string
  parentMessageId?: number
  status?: string
  failed?: boolean
  failureMessage?: string | null
  citations?: AssistantCitationItem[]
  webCitations?: WebCitation[]
  webSearchEnabled?: boolean
  steps?: string[]
}

const props = defineProps<{
  message: UiAssistantMessage
  canRetry: boolean
}>()

const emit = defineEmits<{
  'inspect-citation': [citation: AssistantCitationItem]
  retry: []
  resolve: [choice: ConfirmationChoice]
}>()

marked.setOptions({ gfm: true, breaks: true })

const sources = computed(() => (props.message.webCitations ?? []).filter(source => {
  try {
    const url = new URL(source.url)
    return ['https:', 'http:'].includes(url.protocol) && url.hostname === source.domain && !url.username && !url.password
  } catch { return false }
}))

const rendered = computed(() => {
  if (props.message.role === 'USER' || props.message.role === 'TOOL') return ''
  const raw = props.message.content || ''
  if (!raw.trim()) return ''
  try {
    // 不加载外站图片。联网回答的可点击链接只绑定后端确认的来源。
    const html = DOMPurify.sanitize(marked.parse(raw) as string, {
      USE_PROFILES: { html: true }, FORBID_TAGS: ['img','video','audio','source','style','form','input','button'],
      FORBID_ATTR: ['style','srcset','src','poster'],
    })
    const template = document.createElement('template')
    template.innerHTML = html
    template.content.querySelectorAll('a').forEach(a => {
      if (props.message.webSearchEnabled || !/^https?:$/.test(a.protocol)) a.replaceWith(a.textContent ?? '')
      else { a.target = '_blank'; a.rel = 'noopener noreferrer' }
    })
    // 只转换正文文本里的来源标记，不解析代码块、标签属性或模型提供的任意 URL。
    if (sources.value.length) {
      const byId = new Map(sources.value.map(s => [s.sourceId, s]))
      const walker = document.createTreeWalker(template.content, NodeFilter.SHOW_TEXT)
      const nodes: Text[] = []
      while (walker.nextNode()) {
        const node = walker.currentNode as Text
        if (!node.parentElement?.closest('code, pre, a') && node.data.includes('[W')) nodes.push(node)
      }
      for (const node of nodes) {
        const parts = document.createDocumentFragment()
        let offset = 0
        for (const match of node.data.matchAll(/\[(W\d+)\]/g)) {
          const source = byId.get(match[1]!)
          if (!source) continue
          const link = document.createElement('a')
          link.href = source.url
          link.title = source.title
          link.target = '_blank'
          link.rel = 'noopener noreferrer'
          link.className = 'web-ref'
          link.textContent = match[0]
          parts.append(node.data.slice(offset, match.index), link)
          offset = match.index + match[0].length
        }
        parts.append(node.data.slice(offset))
        node.replaceWith(parts)
      }
    }
    return template.innerHTML
  } catch {
    return escapeHtml(raw)
  }
})

const toolPayload = computed(() => {
  if (props.message.role !== 'TOOL') return ''
  return props.message.content.trim()
})

function escapeHtml(s: string): string {
  return s.replace(/[&<>"']/g, (c) => {
    const map: Record<string, string> = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }
    return map[c] ?? c
  })
}

function formatTime(iso: string): string {
  if (!iso) {
    const d = new Date()
    return `${pad(d.getHours())}:${pad(d.getMinutes())}`
  }
  const d = new Date(iso)
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`
}

function pad(n: number): string {
  return String(n).padStart(2, '0')
}
</script>

<template>
  <ChatMessageFrame
    :role="message.role === 'USER' ? 'user' : message.role === 'ASSISTANT' ? 'assistant' : 'tool'"
    :time="formatTime(message.createdAt)"
    :copy-text="message.role === 'ASSISTANT' && !message.streaming && !message.clarification ? message.content : undefined"
  >
    <template v-if="message.toolMode && message.role === 'ASSISTANT'" #mode>
      <span class="amsg__mode-tag">{{ message.toolMode === 'CHAT' ? '对话' : '知识库检索' }}</span>
    </template>
    <template v-if="message.role === 'USER'">{{ message.content }}</template>
    <!-- TOOL (collapsed code-style) -->
    <details v-else-if="message.role === 'TOOL'" class="amsg__tool">
      <summary>
        <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
          <polyline points="16 18 22 12 16 6" />
          <polyline points="8 6 2 12 8 18" />
        </svg>
        <span>工具输出</span>
      </summary>
      <pre class="amsg__tool-body"><code>{{ toolPayload || '(empty)' }}</code></pre>
    </details>

    <template v-else-if="message.clarification">
      <ClarificationCard :card="message.clarification" :busy="!!message.streaming"
        @resolve="choice => emit('resolve', choice)" />
      <p v-if="message.failureMessage" role="alert" class="amsg__fail-text">{{ message.failureMessage }}</p>
    </template>

    <!-- ASSISTANT failed -->
    <template v-else-if="message.failed">
      <div v-if="message.content" class="amsg__md-content chat-markdown" v-html="rendered" />
      <div class="amsg__fail" :class="{ stopped: message.status === 'STOPPED' }">
      <div class="amsg__fail-head">
        <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
          <circle cx="12" cy="12" r="10" />
          <line x1="12" y1="8" x2="12" y2="12" />
          <line x1="12" y1="16" x2="12.01" y2="16" />
        </svg>
        <span>{{ message.status === 'STOPPED' ? '已停止生成' : message.status === 'INTERRUPTED' ? '生成已中断' : '生成失败' }}</span>
      </div>
      <p v-if="message.status !== 'STOPPED'" class="amsg__fail-text">
        {{ message.failureMessage || '请求过程中出现异常，请重试或换一种提问方式。' }}
      </p>
      <button v-if="canRetry" class="amsg__fail-retry" type="button" @click="emit('retry')">
        <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
          <polyline points="23 4 23 10 17 10" />
          <path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10" />
        </svg>
        <span>重新生成</span>
      </button>
    </div>
    </template>

    <!-- ASSISTANT streaming or done -->
    <template v-else>
      <details v-if="message.steps?.length" class="web-steps" :open="message.streaming">
        <summary>{{ message.streaming ? '正在查阅网页' : '联网过程' }} · {{ message.steps.length }} 条记录</summary>
        <div v-for="(step, i) in message.steps" :key="i">{{ step }}</div>
      </details>
      <div v-if="message.streaming && !message.content" class="amsg__thinking">
        <span class="amsg__thinking-dot" />
        <span class="amsg__thinking-dot" />
        <span class="amsg__thinking-dot" />
        <span class="amsg__thinking-label">正在思考…</span>
      </div>

      <div v-else class="amsg__md" :class="{ 'is-streaming': message.streaming }">
        <div class="amsg__md-content chat-markdown" v-html="rendered" />
        <span v-if="message.streaming" class="amsg__cursor" />
      </div>
    </template>
    <template v-if="!message.streaming && !message.failed && (message.citations?.length || sources.length)" #sources>
      <ChatSources v-if="sources.length" web :count="sources.length">
        <div class="web-refs">
          <a v-for="source in sources" :key="source.sourceId" :href="source.url" target="_blank"
            rel="noopener noreferrer" :title="source.url">
            <b>[{{ source.sourceId }}]</b> {{ source.title }} <small>{{ source.domain }} ↗</small>
          </a>
        </div>
      </ChatSources>
      <ChatSources v-if="message.citations?.length" :count="message.citations.length">
        <AssistantCitationBar :citations="message.citations" @inspect="c => emit('inspect-citation', c)" />
      </ChatSources>
    </template>
  </ChatMessageFrame>
</template>

<style scoped>
.amsg__md-content :deep(.web-ref) {
  font-size: .82em; color: #4454bf; background: #edf0ff; border-radius: 4px;
  padding: 1px 4px; text-decoration: none; white-space: nowrap;
}
.amsg__md-content :deep(.web-ref:hover) { text-decoration: underline; }
.web-steps, .web-refs {
  font-size: 13px; line-height: 1.75; color: #566782; overflow-wrap: anywhere;
}
.web-steps { margin-bottom: 10px; }
.web-steps summary { cursor: pointer; }
.web-steps div { margin-left: 6px; padding-left: 14px; border-left: 2px solid #dce1fa; }
.web-refs { display: grid; gap: 5px; padding-top: 10px; border-top: 1px solid #e3e8f3; }
.web-refs a { color: #4454bf; text-decoration: none; }
.web-refs a:hover { text-decoration: underline; }
.web-refs small { color: #687999; margin-left: 4px; }

.amsg__mode-tag {
  border-radius: 6px;
  color: var(--brand-primary-dark);
  font-size: 11px;
  background: var(--surface-accent);
  padding: 1px 6px;
}

.amsg__tool {
  margin: 2px 0;
  background: var(--surface-subtle);
  border: 1px solid var(--border-default);
  border-radius: 8px;
  overflow: hidden;
}

.amsg__tool summary {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 12px;
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.72rem;
  color: var(--text-secondary);
  cursor: pointer;
  user-select: none;
  list-style: none;
}

.amsg__tool summary::-webkit-details-marker {
  display: none;
}

.amsg__tool summary svg {
  color: var(--text-muted);
}

.amsg__tool-body {
  margin: 0;
  padding: 10px 14px;
  background: #0f172a;
  color: #cbd5e1;
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.74rem;
  line-height: 1.55;
  overflow-x: auto;
  max-height: 240px;
  white-space: pre-wrap;
  word-break: break-word;
}

/* Thinking */
.amsg__thinking {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 14px;
  background: #fff;
  border: 1px solid var(--border-default);
  border-radius: 100px;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.03);
}

.amsg__thinking-dot {
  display: inline-block;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--brand-primary);
  animation: amsg-think 1.3s ease-in-out infinite;
}

.amsg__thinking-dot:nth-child(2) { animation-delay: 0.15s; }
.amsg__thinking-dot:nth-child(3) { animation-delay: 0.3s; }

@keyframes amsg-think {
  0%, 80%, 100% { transform: scale(0.5); opacity: 0.4; }
  40% { transform: scale(1); opacity: 1; }
}

.amsg__thinking-label {
  margin-left: 6px;
  font-size: 0.8rem;
  color: var(--text-secondary);
  letter-spacing: 0.01em;
}

/* Fail */
.amsg__fail {
  padding: 14px 16px;
  background: rgba(239, 68, 68, 0.04);
  border: 1px solid rgba(239, 68, 68, 0.15);
  border-radius: 10px;
}

.amsg__fail-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
  font-family: 'Poppins', sans-serif;
  font-size: 0.85rem;
  font-weight: 700;
  color: #dc2626;
}

.amsg__fail-text {
  margin: 0 0 8px;
  font-size: 0.87rem;
  color: var(--text-secondary);
  line-height: 1.55;
}

.amsg__fail-retry {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 12px;
  font-family: inherit;
  font-size: 0.78rem;
  font-weight: 600;
  color: #dc2626;
  background: #fff;
  border: 1px solid rgba(239, 68, 68, 0.3);
  border-radius: 100px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.amsg__fail-retry:hover {
  background: rgba(239, 68, 68, 0.08);
  border-color: #dc2626;
}

/* Markdown */
.amsg__md {
  position: relative;
  font-size: 0.93rem;
  line-height: 1.7;
  color: var(--text-primary);
  word-break: break-word;
}

.amsg__md-content {
  display: inline;
}

/* Streaming cursor */
.amsg__cursor {
  display: inline-block;
  width: 2px;
  height: 1.05em;
  margin-left: 1px;
  background: var(--brand-primary);
  vertical-align: middle;
  animation: amsg-cursor 1.1s ease-in-out infinite;
  border-radius: 1px;
  box-shadow: 0 0 6px rgba(74, 144, 217, 0.5);
}

@keyframes amsg-cursor {
  0%, 45% { opacity: 1; }
  55%, 100% { opacity: 0; }
}

.amsg__md :deep(h1),
.amsg__md :deep(h2),
.amsg__md :deep(h3),
.amsg__md :deep(h4) {
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-weight: 700;
  color: var(--text-primary);
  line-height: 1.3;
  margin: 16px 0 8px;
}

.amsg__md :deep(h1) { font-size: 1.4rem; }
.amsg__md :deep(h2) { font-size: 1.2rem; }
.amsg__md :deep(h3) { font-size: 1.05rem; }
.amsg__md :deep(h4) { font-size: 0.95rem; }

.amsg__md :deep(p) { margin: 10px 0; }

.amsg__md :deep(ul),
.amsg__md :deep(ol) {
  margin: 10px 0;
  padding-left: 24px;
}

.amsg__md :deep(ul) { list-style: disc; }
.amsg__md :deep(ol) { list-style: decimal; }

.amsg__md :deep(li) { margin: 4px 0; padding-left: 3px; }

.amsg__md :deep(li::marker) {
  color: var(--brand-primary);
}

.amsg__md :deep(code) {
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.84em;
  padding: 1px 6px;
  background: rgba(15, 23, 42, 0.06);
  border-radius: 4px;
  color: var(--brand-primary-dark);
}

.amsg__md :deep(pre) {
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

.amsg__md :deep(pre code) {
  padding: 0;
  background: transparent;
  color: inherit;
  font-size: inherit;
}

.amsg__md :deep(blockquote) {
  margin: 12px 0;
  padding: 8px 16px;
  border-left: 3px solid var(--brand-primary);
  background: rgba(74, 144, 217, 0.06);
  border-radius: 0 6px 6px 0;
  color: var(--text-secondary);
  font-style: italic;
}

.amsg__md :deep(a) {
  color: var(--brand-primary);
  text-decoration: underline;
  text-underline-offset: 2px;
  text-decoration-thickness: 1px;
  transition: color 0.15s ease;
}

.amsg__md :deep(a:hover) {
  color: var(--brand-primary-dark);
}

.amsg__md :deep(strong) {
  font-weight: 700;
  color: var(--text-primary);
}

.amsg__md :deep(hr) {
  margin: 18px 0;
  border: none;
  border-top: 1px dashed var(--border-default);
}

.amsg__md :deep(table) {
  width: 100%;
  margin: 12px 0;
  border-collapse: collapse;
  font-size: 0.85rem;
}

.amsg__md :deep(th),
.amsg__md :deep(td) {
  padding: 8px 12px;
  border: 1px solid var(--border-default);
  text-align: left;
}

.amsg__md :deep(th) {
  background: var(--surface-subtle);
  font-weight: 700;
  color: var(--text-primary);
}

.amsg__md :deep(img) {
  max-width: 100%;
  border-radius: 8px;
  margin: 12px 0;
}

.amsg__fail.stopped { background:transparent; border:0; padding:6px 0 0; }
.stopped .amsg__fail-head { color:var(--text-muted); }
.stopped .amsg__fail-retry { color:var(--brand-primary); border-color:var(--border-default); }
</style>
