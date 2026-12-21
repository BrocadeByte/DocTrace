import { onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { stopGeneration, streamAssistantMessage } from '@/api/assistant'
import type { AssistantChatStreamEvent } from '@/types/assistant'

// 页面离开只解除订阅。只有主动停止按钮才发送取消命令。
export function useAssistantStream(reload: () => void) {
  const streaming = ref(false)
  const stopping = ref(false)
  let connection: AbortController | undefined
  let session: number
  let runId: string | undefined
  let timer: number | undefined

  function detach() {
    window.clearTimeout(timer)
    connection?.abort()
    connection = undefined
    streaming.value = stopping.value = false
    runId = undefined
  }
  onBeforeUnmount(detach)

  async function stop() {
    const current = connection
    if (!current) return
    stopping.value = true
    if (!runId) return // 首个事件到达时补发停止命令
    try {
      await stopGeneration(session, runId)
      if (current === connection) {
        detach()
        reload()
      }
    } catch {
      if (current === connection) {
        stopping.value = false
        ElMessage.warning('未能确认停止结果，正在同步会话')
        detach()
        reload()
      }
    }
  }

  async function connect(id: number, payload: Parameters<typeof streamAssistantMessage>[0], token: string,
                         apply: (e: AssistantChatStreamEvent) => void) {
    detach()
    session = id
    runId = 'subscribe' in payload ? payload.subscribe : undefined
    const controller = new AbortController()
    connection = controller
    streaming.value = true
    let ended = false
    let sequence = 0
    try {
      await streamAssistantMessage(payload, token, {
        signal: controller.signal,
        onEvent(e) {
          if (connection !== controller) return
          if (e.event === 'start' || e.event === 'snapshot') {
            runId = e.runId
            sequence = e.sequence ?? 0
            if (stopping.value) void stop()
          } else if (e.event === 'delta') {
            if (stopping.value) return
            if (e.sequence != null && e.sequence <= sequence) return
            sequence = e.sequence ?? sequence
          } else if (e.event !== 'tool') ended = true
          apply(e)
        },
      })
    } catch (err) {
      if (!controller.signal.aborted && !runId) ElMessage.warning(err instanceof Error ? err.message : '连接中断')
    } finally {
      if (connection === controller) {
        detach()
        // 请求中途断开时只回查状态，不自动重发原问题，避免重复调用模型。
        if (!ended) timer = window.setTimeout(reload, 1200)
      }
    }
  }
  return { streaming, stopping, connect, stop, detach }
}
