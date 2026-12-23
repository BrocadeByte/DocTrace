<script setup lang="ts">
import ChatWorkspace from '@/components/ChatWorkspace.vue'
import { ref, computed, onMounted, watch, onBeforeUnmount } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useAssistantStream } from './useAssistantStream'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'
import { fetchGroups } from '@/api/group'
import { extractApiError } from '@/api/http'
import {
  createAssistantSession,
  fetchWebCapability,
  deleteAssistantSession,
  fetchAssistantSessions,
  fetchAssistantConversationContext,
  renameAssistantSession,
} from '@/api/assistant'
import type {
  AssistantChatStreamEvent,
  ConfirmationChoice,
  AssistantCitationItem,
  AssistantMessageItem,
  AssistantSessionListItem,
  AssistantToolMode,
} from '@/types/assistant'
import type { DocumentItem } from '@/api/document'
import DocumentPreviewModal from '@/components/DocumentPreviewModal.vue'
import AssistantSidebar from './components/AssistantSidebar.vue'
import AssistantTranscript from './components/AssistantTranscript.vue'
import AssistantComposer from './components/AssistantComposer.vue'
import AssistantEmpty from './components/AssistantEmpty.vue'
import type { UiAssistantMessage } from './components/AssistantMessage.vue'

const appStore = useAppStore()
const authStore = useAuthStore()

// ── Sessions ──
const sessions = ref<AssistantSessionListItem[]>([])
const activeSessionId = ref<number | null>(null)
const sessionsLoading = ref(false)
const messages = ref<UiAssistantMessage[]>([])
const loadingHistory = ref(false)
const waiting = computed(() =>
  messages.value.some(m => m.clarification?.status === 'WAITING_CONFIRMATION'),
)

const activeSession = computed(() =>
  sessions.value.find((s) => s.sessionId === activeSessionId.value) ?? null,
)

// ── Mode + KB ──
const mode = ref<AssistantToolMode>('CHAT')
const webAvailable = ref(false)
const webEnabled = ref(false)
// 切换模式时不把原会话的联网授权带入知识库。
watch(mode, value => { if (value !== 'CHAT') webEnabled.value = false }, { flush: 'sync' })
const selectedGroupId = ref<number | null>(appStore.currentGroupId)

const selectedGroupName = computed(() => {
  const g = appStore.visibleGroups.find((x) => x.groupId === selectedGroupId.value)
  return g?.groupName ?? ''
})

// ── Streaming state ──
const router = useRouter()
const route = useRoute()
const { streaming, stopping, connect, stop, detach } = useAssistantStream(refreshCurrent)
let historyVersion = 0
let poll: number | undefined
let disposed = false

function refreshCurrent() {
  if (activeSessionId.value && !disposed) void loadSessionHistory(activeSessionId.value)
}
watch(activeSessionId, id => {
  detach()
  historyVersion++
  void router.replace({query: {...route.query, sessionId: id ?? undefined}})
}, {flush:'sync'})
onBeforeUnmount(() => {
  window.removeEventListener('focus', refreshWebCapability)
  disposed = true
  historyVersion++
  window.clearInterval(poll)
})

// ── Helpers ──
function localId(): string {
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`
}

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

function toUi(m: AssistantMessageItem): UiAssistantMessage {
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

// ── Data loaders ──
async function loadSessions(silent = false) {
  if (!silent) sessionsLoading.value = true
  try {
    sessions.value = await fetchAssistantSessions()
  } catch (err) {
    console.error('Load sessions failed:', extractApiError(err, ''))
  } finally {
    sessionsLoading.value = false
  }
}

async function loadGroupsIfNeeded() {
  if (appStore.visibleGroups.length > 0) return
  try {
    const result = await fetchGroups()
    appStore.applyGroupQueryResult(result)
  } catch (err) {
    console.error('Load groups failed:', extractApiError(err, ''))
  }
}

async function loadSessionHistory(sessionId: number) {
  const version = ++historyVersion
  loadingHistory.value = true
  try {
    // Prefer context endpoint — returns recent messages (asc by time), plenty for UI.
    const ctx = await fetchAssistantConversationContext(sessionId, 50)
    if (version !== historyVersion) return
    // 恢复确认后会同步服务器状态。保留本页刚收到的过程，切换会话和刷新页面后不再重放。
    const steps = new Map(messages.value.filter(m => m.messageId && m.steps?.length)
      .map(m => [m.messageId, m.steps]))
    messages.value = (ctx.recentMessages ?? []).map(m => ({ ...toUi(m), steps: steps.get(m.messageId) }))
    const tail = messages.value.at(-1)
    if (tail?.toolMode) mode.value = tail.toolMode
    if (tail?.groupId) selectedGroupId.value = tail.groupId
    if (tail?.streaming && tail.runId && authStore.accessToken) {
      void follow(sessionId, {subscribe:tail.runId}, tail)
    }
    const pending = messages.value.find(m => m.clarification?.status === 'WAITING_CONFIRMATION')
    if (pending) {
      pending.streaming = !!tail?.streaming
      mode.value = pending.toolMode ?? 'CHAT'
      webEnabled.value = !!pending.clarification?.webSearchEnabled && webAvailable.value
      if (pending.groupId) selectedGroupId.value = pending.groupId
    }
  } catch (err) {
    if (version !== historyVersion) return
    console.error('Load session history failed:', extractApiError(err, ''))
    if (!navigator.onLine || messages.value.at(-1)?.streaming) {
      window.setTimeout(() => { if (version === historyVersion) refreshCurrent() }, 2500)
    } else ElMessage.error('加载会话失败')
  } finally {
    if (version === historyVersion) loadingHistory.value = false
  }
}

// ── Session actions ──
async function handleNewSession() {
  webEnabled.value = false
  try {
    const detail = await createAssistantSession()
    const item: AssistantSessionListItem = {
      sessionId: detail.sessionId,
      title: detail.title,
      lastMessageAt: detail.lastMessageAt,
    }
    sessions.value.unshift(item)
    activeSessionId.value = detail.sessionId
    loadingHistory.value = false
    messages.value = []
  } catch (err) {
    console.error('Create session failed:', extractApiError(err, '创建会话失败'))
  }
}

async function handleSelectSession(id: number) {
  if (activeSessionId.value === id) return
  messages.value = []
  webEnabled.value = false
  activeSessionId.value = id
  await loadSessionHistory(id)
}

async function handleRenameSession(id: number, title: string) {
  try {
    const detail = await renameAssistantSession(id, title)
    const target = sessions.value.find((s) => s.sessionId === id)
    if (target) target.title = detail.title
  } catch (err) {
    console.error('Rename session failed:', extractApiError(err, '重命名失败'))
  }
}

async function handleDeleteSession(id: number) {
  const target = sessions.value.find((s) => s.sessionId === id)
  if (!target) return
  try {
    await ElMessageBox.confirm(
      `确定删除会话「${target.title}」吗？会话下的所有消息都会被清除。`,
      '删除会话',
      { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await deleteAssistantSession(id)
    sessions.value = sessions.value.filter((s) => s.sessionId !== id)
    if (activeSessionId.value === id) {
      activeSessionId.value = null
      messages.value = []
    }
  } catch (err) {
    ElMessage.warning(extractApiError(err, '删除失败'))
  }
}

// ── Ensure a session exists before asking ──
async function ensureSession(): Promise<number | null> {
  if (activeSessionId.value !== null) return activeSessionId.value
  try {
    const detail = await createAssistantSession()
    const item: AssistantSessionListItem = {
      sessionId: detail.sessionId,
      title: detail.title,
      lastMessageAt: detail.lastMessageAt,
    }
    sessions.value.unshift(item)
    activeSessionId.value = detail.sessionId
    loadingHistory.value = false
    messages.value = []
    return detail.sessionId
  } catch (err) {
    console.error('Create session failed:', extractApiError(err, '创建会话失败'))
    return null
  }
}

// ── Streaming ask ──
async function handleAsk(text: string, failed?: UiAssistantMessage) {
  if (!text.trim() || streaming.value || waiting.value || loadingHistory.value) return

  // KB mode requires a group
  if (mode.value === 'KB_SEARCH' && selectedGroupId.value === null) {
    return
  }
  if (!authStore.accessToken) {
    console.warn('No access token; cannot stream.')
    return
  }

  const sessionId = failed ? activeSessionId.value : await ensureSession()
  if (sessionId === null || streaming.value || sessionId !== activeSessionId.value) return

  const groupIdForPayload = mode.value === 'KB_SEARCH' ? selectedGroupId.value : null

  // Push user bubble (optimistic)
  const nowIso = new Date().toISOString()
  const userMsg: UiAssistantMessage = {
    localId: localId(),
    messageId: null,
    role: 'USER',
    content: text,
    toolMode: mode.value,
    groupId: groupIdForPayload,
    createdAt: nowIso,
  }
  // 重新生成保留旧回答，复用同一条用户问题。
  if (!failed) messages.value.push(userMsg)

  // Push assistant placeholder
  const assistantMsg: UiAssistantMessage = {
    localId: localId(),
    messageId: null,
    role: 'ASSISTANT',
    content: '',
    toolMode: mode.value,
    groupId: groupIdForPayload,
    createdAt: new Date().toISOString(),
    streaming: true,
    citations: [],
  }
  messages.value.push(assistantMsg)
  await follow(sessionId, {sessionId, message:text, toolMode:mode.value, groupId:groupIdForPayload,
    webSearchEnabled: mode.value === 'CHAT' && webAvailable.value && webEnabled.value,
    retryMessageId:failed?.messageId ?? undefined}, messages.value.at(-1)!)
}

async function follow(id: number, payload: Parameters<typeof connect>[1], target: UiAssistantMessage) {
  if (!authStore.accessToken) return
  await connect(id, payload, authStore.accessToken, ev => {
    onStreamEvent(ev, target)
    if (ev.event === 'start') {
      const question = messages.value.at(-2)
      if (question?.role === 'USER') question.messageId = ev.userMessageId ?? null
      void loadSessions(true)
    }
  })
  if (!disposed) void loadSessions(true)
  // 重连到确认后的生成任务时，终态提交后重新读取确认卡的处理状态。
  if ('subscribe' in payload && !disposed && id === activeSessionId.value &&
      !streaming.value && !target.streaming && waiting.value) refreshCurrent()
}

function onStreamEvent(ev: AssistantChatStreamEvent, target: UiAssistantMessage) {
  switch (ev.event) {
    case 'tool':
      target.steps = ev.steps ?? []
      break
    case 'start':
    case 'snapshot':
      target.webSearchEnabled = ev.webSearchEnabled
      target.runId = ev.runId
      target.messageId = ev.messageId
      target.parentMessageId = ev.userMessageId
      target.content = ev.reply ?? ''
      target.status = 'GENERATING'
      target.streaming = true
      break
    case 'delta':
      if (ev.delta) target.content += ev.delta
      break
    case 'interrupt':
      if (!ev.clarification) throw new Error('未收到确认选项，请刷新会话')
      target.status = 'COMPLETED'
      target.clarification = ev.clarification
      mode.value = ev.toolMode
      if (ev.groupId) selectedGroupId.value = ev.groupId
      target.content = ev.reply ?? ''
      target.messageId = ev.messageId ?? null
      target.streaming = false
      break
    case 'done':
      target.status = 'COMPLETED'
      if (ev.reply != null && ev.reply.length > 0) {
        // Prefer authoritative final reply
        target.content = ev.reply
      }
      if (ev.messageId != null) {
        target.messageId = ev.messageId
        target.localId = `srv-${ev.messageId}`
      }
      target.webCitations = ev.webCitations ?? []
      target.citations = ev.citations ?? []
      target.streaming = false
      break
    case 'stopped':
    case 'failed':
    case 'interrupted':
    case 'error':
      target.content = ev.reply ?? target.content
      target.status = ev.event.toUpperCase()
      target.streaming = false
      target.failed = true
      target.failureMessage = ev.error ?? '已保留最近的回答内容'
      break
  }
}

async function handleResolve(message: UiAssistantMessage, choice: ConfirmationChoice) {
  const card = message.clarification
  const sessionId = activeSessionId.value
  if (!card || card.status !== 'WAITING_CONFIRMATION' || streaming.value || !sessionId || !authStore.accessToken) return
  const answer = choice.action === 'ORIGINAL' ? card.originalQuestion :
    choice.action === 'EDIT' ? choice.customAnswer :
    choice.optionIndexes?.map(index => card.prompt.options[index]).join('、')
  message.streaming = true
  let target: UiAssistantMessage | undefined
  await connect(sessionId, {sessionId, runId:card.runId, ...choice}, authStore.accessToken, ev => {
    if (ev.event === 'start') {
      const meta = {toolMode:ev.toolMode, groupId:ev.groupId, createdAt:new Date().toISOString()}
      messages.value.push({...meta, localId:localId(), messageId:ev.userMessageId ?? null, role:'USER', content:answer ?? ''},
        {...meta, localId:localId(), messageId:ev.messageId, role:'ASSISTANT', content:'', streaming:true})
      target = messages.value.at(-1)
      void loadSessions(true)
    }
    if (target) onStreamEvent(ev,target)
  })
  if (!disposed && sessionId === activeSessionId.value && !streaming.value) {
    message.streaming = false
    refreshCurrent()
    void loadSessions(true)
  }
}

async function handleRetry() {
  const failed = messages.value.at(-1)
  const previous = messages.value.find(m => m.messageId === failed?.parentMessageId)
  if (streaming.value || waiting.value || loadingHistory.value || !failed?.failed ||
      failed.role !== 'ASSISTANT' || previous?.role !== 'USER' || !previous.toolMode) return
  mode.value = previous.toolMode
  webEnabled.value = !!failed.webSearchEnabled && webAvailable.value
  if (previous.toolMode === 'KB_SEARCH') selectedGroupId.value = previous.groupId
  await handleAsk(previous.content, failed)
}

const composerRef = ref<InstanceType<typeof AssistantComposer> | null>(null)

function handleStarterPick(prompt: string, starterMode: AssistantToolMode) {
  mode.value = starterMode
  composerRef.value?.setText(prompt)
}

// ── Citation preview bridge ──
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

// ── Init ──
async function refreshWebCapability() {
  const available = await fetchWebCapability().catch(() => false)
  if (disposed) return
  webAvailable.value = available
  if (!available) webEnabled.value = false
}

onMounted(async () => {
  window.addEventListener('focus', refreshWebCapability)
  await Promise.all([loadSessions(), loadGroupsIfNeeded(), refreshWebCapability()])
  if (disposed) return
  // 其他窗口启动任务时，当前窗口也能发现并订阅。
  let ticks = 0
  poll = window.setInterval(async () => {
    if (document.hidden || disposed) return
    if (++ticks % 3 === 0) void refreshWebCapability()
    await loadSessions(true)
    if (!disposed && !loadingHistory.value && !streaming.value && activeSession.value?.generating) refreshCurrent()
  }, 5000)
  if (sessions.value.length > 0 && activeSessionId.value === null) {
    const firstSession = sessions.value.find(s => s.sessionId === Number(route.query.sessionId)) ?? sessions.value[0]
    if (firstSession) {
      activeSessionId.value = firstSession.sessionId
      await loadSessionHistory(firstSession.sessionId)
    }
  }
  if (selectedGroupId.value === null && appStore.visibleGroups.length > 0) {
    const firstGroup = appStore.visibleGroups[0]
    if (firstGroup) selectedGroupId.value = firstGroup.groupId
  }
})
</script>

<template>
  <ChatWorkspace class="asst-page" label="历史会话">
    <template #history="{ close }">
      <AssistantSidebar
        :sessions="sessions"
        :active-session-id="activeSessionId"
        :loading="sessionsLoading"
        @new-session="close(); handleNewSession()"
        @select-session="id => { close(); handleSelectSession(id) }"
        @rename-session="handleRenameSession"
        @delete-session="handleDeleteSession"
        @refresh="() => loadSessions()"
      />
    </template>
    <template v-if="activeSessionId !== null && (messages.length > 0 || loadingHistory)">
      <AssistantTranscript
        :messages="messages"
        :session-id="activeSessionId"
        :session-title="activeSession?.title ?? ''"
        :mode="mode"
        :group-name="selectedGroupName"
        :loading-history="loadingHistory"
        :waiting="waiting"
        @update:mode="(m) => (mode = m)"
        @inspect-citation="openCitation"
        @retry="handleRetry"
        @resolve="handleResolve"
      />
    </template>
    <template v-else>
      <AssistantEmpty
        :mode="mode"
        :has-kb="selectedGroupId !== null"
        @pick="(prompt, starterMode) => handleStarterPick(prompt, starterMode)"
      />
    </template>

    <!-- 等待确认时直接在消息中作答，保留草稿，恢复执行后重新显示输入框。 -->
    <AssistantComposer
      v-show="!waiting || streaming"
      ref="composerRef"
      v-model:mode="mode"
      v-model:web-enabled="webEnabled"
      :web-available="webAvailable"
      v-model:selected-group-id="selectedGroupId"
      :disabled="waiting || loadingHistory"
      :loading-history="loadingHistory"
      :streaming="streaming"
      :groups="appStore.visibleGroups"
      @submit="handleAsk"
      :stopping="stopping"
      @abort="stop"
    />
  </ChatWorkspace>

  <DocumentPreviewModal
    :visible="previewVisible"
    :document="previewDocument"
    @update:visible="(v: boolean) => (previewVisible = v)"
  />
</template>
