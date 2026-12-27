<script setup lang="ts">
import type { AssistantCitationItem } from '@/types/assistant'

defineProps<{
  citations: AssistantCitationItem[]
}>()

const emit = defineEmits<{
  inspect: [citation: AssistantCitationItem]
}>()

function formatScore(score: number): string {
  if (!Number.isFinite(score)) return '--'
  return (score * 100).toFixed(1) + '%'
}

function fileTag(fileName: string): string {
  const ext = fileName.toLowerCase().split('.').pop() ?? ''
  if (ext === 'pdf') return 'PDF'
  if (ext === 'md') return 'MD'
  if (ext === 'docx' || ext === 'doc') return 'DOC'
  if (ext === 'txt') return 'TXT'
  return ext.toUpperCase() || 'DOC'
}

function tagClass(fileName: string): string {
  const ext = fileName.toLowerCase().split('.').pop() ?? ''
  if (ext === 'pdf') return 'citebar__chip-tag--pdf'
  if (ext === 'md') return 'citebar__chip-tag--md'
  if (ext === 'docx' || ext === 'doc') return 'citebar__chip-tag--doc'
  return 'citebar__chip-tag--txt'
}
</script>

<template>
  <ol class="citebar">
    <li v-for="(c, idx) in citations" :key="`${c.documentId ?? 'x'}-${c.chunkId ?? 'x'}-${idx}`">
      <button
        class="citebar__chip"
        type="button"
        :disabled="c.documentId == null"
        :title="c.documentId == null ? '文档不可用' : '预览文档 ' + c.fileName"
        @click="emit('inspect', c)"
      >
        <span class="citebar__chip-no">{{ String(idx + 1).padStart(2, '0') }}</span>
        <span class="citebar__chip-tag" :class="tagClass(c.fileName)">{{ fileTag(c.fileName) }}</span>
        <span class="citebar__chip-name" :title="c.fileName">{{ c.fileName }}</span>
        <span class="citebar__chip-score" title="检索相关度">{{ formatScore(c.score) }}</span>
        <svg class="citebar__chip-arrow" width="10" height="10" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round">
          <line x1="7" y1="17" x2="17" y2="7" />
          <polyline points="7 7 17 7 17 17" />
        </svg>
      </button>
      <p v-if="c.snippet" class="citebar__snippet">{{ c.snippet }}</p>
    </li>
  </ol>
</template>

<style scoped>
.citebar {
  list-style: none;
  margin: 8px 0 0;
  padding: 0;
}

.citebar li + li {
  margin-top: 12px;
}

.citebar__snippet {
  margin: 6px 0 0 6px;
  padding-left: 10px;
  border-left: 2px solid var(--border-default);
  font-size: 0.82rem;
  line-height: 1.65;
  color: var(--text-secondary);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.citebar__chip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-width: 100%;
  padding: 5px 10px 5px 8px;
  background: #fff;
  border: 1px solid var(--border-default);
  border-radius: 100px;
  font-family: inherit;
  color: var(--text-primary);
  cursor: pointer;
  transition: all 0.2s ease;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.02);
}

.citebar__chip:hover:not(:disabled) {
  transform: translateY(-1px);
  border-color: var(--brand-primary);
  background: var(--surface-accent);
  box-shadow: 0 4px 14px rgba(74, 144, 217, 0.12);
}

.citebar__chip:hover:not(:disabled) .citebar__chip-arrow {
  transform: translate(1px, -1px);
  color: var(--brand-primary);
}

.citebar__chip:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.citebar__chip-no {
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.66rem;
  font-weight: 700;
  color: var(--text-muted);
  letter-spacing: 0.04em;
}

.citebar__chip-tag {
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.58rem;
  font-weight: 700;
  letter-spacing: 0.08em;
  padding: 1px 5px;
  border-radius: 3px;
}

.citebar__chip-tag--pdf {
  color: #dc2626;
  background: rgba(239, 68, 68, 0.1);
}

.citebar__chip-tag--md {
  color: var(--brand-primary);
  background: rgba(74, 144, 217, 0.1);
}

.citebar__chip-tag--doc {
  color: #2563eb;
  background: rgba(59, 130, 246, 0.1);
}

.citebar__chip-tag--txt {
  color: #64748b;
  background: rgba(148, 163, 184, 0.15);
}

.citebar__chip-name {
  font-size: 0.78rem;
  font-weight: 500;
  color: var(--text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 260px;
}

.citebar__chip-score {
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.7rem;
  font-weight: 600;
  color: var(--brand-accent-dark);
  letter-spacing: 0.02em;
}

.citebar__chip-arrow {
  color: var(--text-muted);
  transition: all 0.2s ease;
  flex-shrink: 0;
}
</style>
