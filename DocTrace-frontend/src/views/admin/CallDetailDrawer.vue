<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { fetchCallChain, type CallLog } from '@/api/metrics'
import { extractApiError } from '@/api/http'

const props = defineProps<{ call: CallLog }>()
defineEmits<{ close: [] }>()
const dialog = ref<HTMLDialogElement>()
const chain = ref<CallLog[]>([])
const current = ref(props.call)
const error = ref('')
const loading = ref(false)
const kinds = { CHAT: '对话', TOOL: '工具调用', SUMMARY: '历史摘要' }
const statuses = { OK: '成功', ERROR: '失败', CANCELLED: '已取消' }
const fmt = (n?: number, suffix = '') => n == null ? '—' : n.toLocaleString('zh-CN') + suffix
const money = (n?: number) => n == null ? '—' : '¥' + n.toFixed(6)
const usage = computed(() => {
  const c = current.value
  const hits = c.cachedTokens
  const input = c.inputTokens
  return [
    ['输入 Token', fmt(input)], ['输出 Token', fmt(c.outputTokens)],
    ['缓存命中', fmt(hits)], ['缓存未命中', hits == null || input == null ? '—' : fmt(input - hits)],
    ['命中率', hits == null || !input ? '—' : (100 * hits / input).toFixed(2) + '%'],
    ['其中推理 Token', fmt(c.reasoningTokens)], ['总 Token', fmt(c.totalTokens)], ['预估费用', money(c.cost)],
    ['首 Token 延迟', fmt(c.firstTokenMs, ' ms')], ['首正文延迟', fmt(c.firstTextMs, ' ms')],
    ['总耗时', fmt(c.durationMs, ' ms')], ['生成速度', fmt(c.tokensPerSecond, ' Token/s')],
  ]
})
async function load() {
  loading.value = true
  error.value = ''
  try {
    chain.value = await fetchCallChain(props.call.requestId)
    if (!chain.value.length) error.value = '该请求记录已不存在'
  } catch (err) {
    error.value = extractApiError(err, '调用链加载失败')
  } finally { loading.value = false }
}
onMounted(() => {
  dialog.value?.showModal()
  if (props.call.sequence) load()
})
</script>

<template>
  <dialog ref="dialog" aria-labelledby="detail-title" @close="$emit('close')" @click.self="dialog?.close()">
    <article>
      <header>
        <h2 id="detail-title">{{ current.sequence ? '模型调用详情' : '请求详情' }}</h2>
        <button aria-label="关闭详情" @click="dialog?.close()">×</button>
      </header>
      <p class="meta">请求 #{{ current.requestId }} · {{ current.createdAt }} · {{ current.module === 'QA' ? '知识库问答' : 'AI 助手' }}</p>
      <dl>
        <div><dt>用户</dt><dd>{{ current.displayName || '已删除用户' }}<template v-if="current.username && current.username !== current.displayName"> · @{{ current.username }}</template></dd></div>
        <div><dt>用户编号</dt><dd>{{ current.userCode || '#' + current.userId }}</dd></div>
        <div><dt>知识库群组</dt><dd>{{ current.groupName || '—' }}</dd></div>
        <div><dt>会话编号</dt><dd>{{ current.sessionId || '—' }}</dd></div>
      </dl>
      <template v-if="current.sequence">
        <h3>本次请求的完整调用链</h3>
        <p v-if="loading">正在加载…</p>
        <p v-else-if="error" role="alert">{{ error }} <button @click="load">重试</button></p>
        <template v-else>
          <button v-for="item in chain" :key="item.sequence" class="step"
            :aria-pressed="item.sequence === current.sequence" @click="current = item">
            <b>{{ item.sequence }}</b><span>{{ item.kind && kinds[item.kind] }}</span>
            <span>{{ item.status && statuses[item.status] }}</span>
            <strong>{{ fmt(item.totalTokens, ' Token') }}</strong>
          </button>
          <p class="sum">整次请求{{ current.requestSuccess ? '成功' : '未完成' }} · {{ chain.length }} 次调用 · {{ fmt(current.requestTokens) }} Token · {{ money(current.requestCost) }}</p>
          <p v-if="chain.some(c => c.totalTokens == null)">存在缺失用量，合计仅包含已上报的数据。</p>
        </template>
      </template>
      <p v-else>{{ current.estimated ? '历史估算' : '仅请求记录' }}，没有单次模型调用明细。</p>
      <h3>{{ current.kind ? '第 ' + current.sequence + ' 步 · ' + kinds[current.kind] : '请求用量' }}</h3>
      <p>{{ current.model || '—' }} · {{ current.status ? statuses[current.status] : current.requestSuccess ? '成功' : '失败' }}
        <template v-if="current.finishReason"> · {{ current.finishReason }}</template>
      </p>
      <dl class="usage">
        <div v-for="[label, value] in usage" :key="label"><dt>{{ label }}</dt><dd>{{ value }}</dd></div>
      </dl>
    </article>
  </dialog>
</template>

<style scoped>
dialog { position: fixed; inset: 0 0 0 auto; border: 0; padding: 0; margin: 0; width: min(490px, 100vw); max-width: 100%; height: 100dvh; max-height: 100%; color: var(--text-primary); background: white; overflow: auto; overscroll-behavior: contain; }
dialog::backdrop { backdrop-filter: blur(3px); background: rgb(15 23 42 / 30%); }
article { min-height: 100%; padding: 0 24px 24px; overflow-wrap: anywhere; }
header, .step { display: flex; align-items: center; justify-content: space-between; }
header { position: sticky; z-index: 1; top: 0; padding: 18px 0; background: white; border-bottom: 1px solid var(--border-default); }
h2 { margin: 0; font-size: 19px; }
h3 { margin: 24px 0 12px; font-size: 15px; }
button { border: none; background: var(--surface-muted); color: inherit; border-radius: 8px; cursor: pointer; font: inherit; }
header button { width: 32px; height: 32px; font-size: 22px; }
p, dt { color: var(--text-secondary); font-size: 13px; }
.meta { margin: 14px 0; }
dl { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 16px; }
dd { margin: 4px 0 0; font-size: 14px; font-weight: 600; }
.step { width: 100%; gap: 10px; margin: 6px 0; padding: 10px; background: var(--surface-subtle); border: 1px solid transparent; }
.step:hover, .step[aria-pressed=true] { background: var(--surface-accent); border-color: var(--brand-primary); color: var(--brand-primary-dark); }
.step strong { margin-left: auto; }
.step b { background: white; padding: 3px 7px; border-radius: 5px; }
.sum { text-align: right; }
.usage { margin-top: 12px; padding: 16px; border-radius: 12px; background: var(--surface-subtle); }
@media (max-width: 540px) {
  article { padding: 0 16px 16px; }
  .step { font-size: 13px; gap: 6px; }
}
</style>
