import { ref } from 'vue'
import type { DocumentItem } from '@/api/document'
import type { AssistantCitationItem, AssistantMessageItem } from '@/types/assistant'
import type { UiAssistantMessage } from './components/AssistantMessage.vue'

function readMessageExtras(m: AssistantMessageItem): Pick<UiAssistantMessage,
  'clarification' | 'citations' | 'webCitations' | 'webSearchEnabled'> {
  if (m.role !== 'ASSISTANT' || !m.structuredPayload) return {}
  try {
    const payload = JSON.parse(m.structuredPayload)
    if (payload?.runId && payload.prompt?.question && Array.isArray(payload.prompt.options)) {
      return { clarification: payload }
    }
    if (m.toolMode === 'KB_SEARCH' && Array.isArray(payload?.citations)) {
      return { citations: payload.citations.filter((c: AssistantCitationItem) =>
        typeof c?.fileName === 'string' && (c.documentId === null || Number.isSafeInteger(c.documentId))
          && (c.snippet == null || typeof c.snippet === 'string')) }
    }
    if (m.toolMode === 'CHAT') {
      return { webSearchEnabled: payload?.webSearchEnabled === true,
        webCitations: Array.isArray(payload?.webCitations) ? payload.webCitations : [] }
    }
  } catch (err) {
    console.warn('无法读取历史消息附加信息', err)
  }
  return {}
}

export function toUi(m: AssistantMessageItem): UiAssistantMessage {
  return {
    localId: `srv-${m.messageId}`,
    messageId: m.messageId,
    status: m.status,
    runId: m.runId,
    parentMessageId: m.parentMessageId,
    streaming: m.status === 'GENERATING',
    failed: ['FAILED','INTERRUPTED','STOPPED'].includes(m.status ?? ''),
    failureMessage: m.errorMessage,
    ...readMessageExtras(m),
    role: m.role,
    content: m.content ?? '',
    toolMode: m.toolMode,
    groupId: m.groupId,
    createdAt: m.createdAt,
  }
}

export function useCitationPreview() {
  const previewVisible = ref(false)
  const previewDocument = ref<DocumentItem | null>(null)

  function openCitation(c: AssistantCitationItem, groupId: number | null) {
    if (c.documentId == null || groupId == null) return
    const idx = c.fileName.lastIndexOf('.')
    const ext = idx >= 0 ? c.fileName.slice(idx + 1).toLowerCase() : null
    previewDocument.value = {
      documentId: c.documentId,
      groupId,
      fileName: c.fileName,
      fileExt: ext,
      contentType: null,
      fileSize: 0,
      status: 'READY',
      failureReason: null,
      uploadedAt: '',
      uploaderUserId: null,
      uploaderDisplayName: null,
      uploaderUserCode: null,
      previewText: c.snippet,
    }
    previewVisible.value = true
  }

  return { previewVisible, previewDocument, openCitation }
}
