<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { fetchCalls, fetchCallModels, type CallLog, type CallPage, type CallQuery, type Period, type UsageRankItem } from '@/api/metrics'
import { extractApiError } from '@/api/http'
import CallDetailDrawer from './CallDetailDrawer.vue'

const props = defineProps<{ period: Period; user?: UsageRankItem }>()
const kinds = { CHAT: '对话', TOOL: '工具调用', SUMMARY: '历史摘要' }
const statuses = { OK: '成功', ERROR: '失败', CANCELLED: '已取消' }
const defaults = () => ({
  keyword: '', model: '', module: '', kind: '', status: '', requestId: '',
  period: 'LAST_7_DAYS' as Period | 'CUSTOM', from: '', to: '',
})
const form = ref<ReturnType<typeof defaults>>({ ...defaults(), period: props.period })
const user = ref(props.user && { id: props.user.id, name: props.user.name })
const models = ref<string[]>([])
const modelError = ref('')
const result = ref<CallPage>()
const selected = ref<CallLog>()
const error = ref('')
const busy = ref(false)
const size = ref(20)
const applied = ref<CallQuery>({ page: 1, size: size.value })
const pages = computed(() => Math.max(1, Math.ceil((result.value?.summary.rows ?? 0) / size.value)))
const number = (n?: number) => n == null ? '—' : n.toLocaleString('zh-CN')
const money = (n?: number) => n == null ? '—' : '¥' + n.toFixed(6)
const status = (c: CallLog) => c.status || (c.requestSuccess ? 'OK' : 'ERROR')
let generation = 0
async function load(query: CallQuery) {
  const current = ++generation
  applied.value = query
  busy.value = true
  error.value = ''
  try {
    const data = await fetchCalls(query)
    if (current === generation) result.value = data
  } catch (err) {
    if (current === generation) {
      result.value = undefined
      error.value = extractApiError(err, '调用日志加载失败')
    }
  } finally {
    if (current === generation) busy.value = false
  }
}
function search() {
  const { keyword, model, module, kind, status, requestId, period, from, to } = form.value
  if (period === 'CUSTOM' && (!from || !to || from > to)) {
    error.value = '请选择有效的起止日期'
    return
  }
  load({
    keyword: keyword.trim() || undefined, userId: user.value?.id, model: model || undefined,
    module: module || undefined, kind: kind || undefined, status: status || undefined,
    requestId: requestId.trim() || undefined, page: 1, size: size.value,
    ...(period === 'CUSTOM' ? { from, to } : { period }),
  })
}
function byUser(call?: CallLog) {
  user.value = call ? { id: call.userId, name: call.displayName || '#' + call.userId } : undefined
  form.value.keyword = ''
  search()
}
function reset() {
  form.value = defaults()
  byUser()
}
function go(page: number) {
  load({ ...applied.value, page, size: size.value })
}
async function loadModels() {
  modelError.value = ''
  try { models.value = await fetchCallModels() }
  catch (err) { modelError.value = extractApiError(err, '模型列表加载失败') }
}
onMounted(() => { search(); loadModels() })
</script>

<template>
  <section class="log-panel">
    <form @submit.prevent="search">
      <label>用户
        <button type="button" v-if="user" class="selected-user" title="清除用户筛选" @click="byUser()">
          {{ user.name }} · #{{ user.id }} ×
        </button>
        <input v-else v-model="form.keyword" type="search" maxlength="128" placeholder="用户名、昵称、邮箱或编号" />
      </label>
      <label>模型<select v-model="form.model"><option value="">全部模型</option>
        <option v-for="model in models" :key="model">{{ model }}</option></select>
      </label>
      <label>来源<select v-model="form.module"><option value="">全部来源</option>
        <option value="ASSISTANT">AI 助手</option><option value="QA">知识库问答</option></select>
      </label>
      <label>请求编号<input v-model.trim="form.requestId" inputmode="numeric" pattern="[1-9][0-9]*" maxlength="19" placeholder="输入数字" /></label>
      <label>调用类型<select v-model="form.kind"><option value="">全部类型</option>
        <option v-for="(label, key) in kinds" :key="key" :value="key">{{ label }}</option></select>
      </label>
      <label>状态<select v-model="form.status"><option value="">全部状态</option>
        <option v-for="(label, key) in statuses" :key="key" :value="key">{{ label }}</option></select>
      </label>
      <label>时间范围<select v-model="form.period"><option value="TODAY">今天</option>
        <option value="LAST_7_DAYS">近 7 天</option><option value="LAST_14_DAYS">近 14 天</option>
        <option value="LAST_30_DAYS">近 30 天</option><option value="CUSTOM">自定义</option></select>
      </label>
      <div class="actions"><button class="primary" :disabled="busy">查询</button><button type="button" @click="reset">重置</button></div>
      <template v-if="form.period === 'CUSTOM'">
        <label>开始日期<input required v-model="form.from" type="date" :max="form.to" /></label>
        <label>结束日期<input required v-model="form.to" type="date" :min="form.from" /></label>
      </template>
    </form>
    <p v-if="modelError" role="alert">{{ modelError }} <button class="link" @click="loadModels">重试</button></p>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="busy" class="empty" role="status">正在查询调用日志…</p>
    <template v-else-if="result">
      <div class="summary">
        <div>用户请求<strong>{{ number(result.summary.requests) }}</strong></div>
        <div>模型调用<strong>{{ number(result.summary.calls) }}</strong></div>
        <div>Token 消耗<strong>{{ number(result.summary.tokens) }}</strong></div>
        <div>预估费用<strong>{{ money(result.summary.cost) }}</strong></div>
      </div>
      <p class="hint">请求按编号去重，Token 和费用仅汇总匹配记录。时间为请求记录时间。
        <template v-if="result.summary.rows > result.summary.calls">含 {{ result.summary.rows - result.summary.calls }} 条无调用明细的请求，未计入模型调用次数。</template>
        <template v-if="result.summary.missingUsage">{{ result.summary.missingUsage }} 次调用缺少用量。</template>
      </p>
      <div v-if="result.items.length" class="scroll">
        <table>
          <thead><tr><th>时间 / 请求</th><th>用户</th><th>模型 / 类型</th><th>输入</th><th>命中</th><th>输出</th>
            <th>首 Token</th><th>Token/s</th><th>预估费用</th><th>状态</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="c in result.items" :key="c.requestId + '-' + c.sequence">
              <td :title="c.createdAt">{{ c.createdAt.slice(5) }}<small>#{{ c.requestId }} · {{ c.module === 'QA' ? '问答' : '助手' }}</small></td>
              <td><button class="link person" :title="c.displayName" @click="byUser(c)">{{ c.displayName || '已删除用户' }}</button>
                <small v-if="!c.username || c.username !== c.displayName">{{ c.username || '#' + c.userId }}</small></td>
              <td>{{ c.model || '—' }}<small>{{ c.kind ? kinds[c.kind] : c.estimated ? '历史估算' : '仅请求' }}
                <template v-if="c.sequence"> · 第 {{ c.sequence }} 步</template></small></td>
              <td data-label="输入">{{ number(c.inputTokens) }}</td><td data-label="命中">{{ number(c.cachedTokens) }}</td><td data-label="输出">{{ number(c.outputTokens) }}</td>
              <td data-label="首 Token">{{ c.firstTokenMs == null ? '—' : number(c.firstTokenMs) + ' ms' }}</td>
              <td data-label="Token/s">{{ number(c.tokensPerSecond) }}</td><td data-label="预估费用">{{ money(c.cost) }}</td>
              <td><span :class="status(c)">{{ statuses[status(c)] }}</span><small v-if="!c.sequence">请求状态</small></td>
              <td><button class="link" @click="selected = c">详情</button></td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">没有符合条件的记录 <button class="link" @click="reset">重置筛选</button></p>
      <footer>
        <span>共 {{ number(result.summary.rows) }} 条</span>
        <select aria-label="每页条数" v-model.number="size" @change="go(1)">
          <option v-for="n in [10, 20, 50, 100]" :key="n" :value="n">{{ n }} 条 / 页</option>
        </select>
        <button :disabled="applied.page <= 1" @click="go(applied.page - 1)">上一页</button>
        <span>{{ applied.page }} / {{ pages }}</span>
        <button :disabled="applied.page >= pages" @click="go(applied.page + 1)">下一页</button>
      </footer>
    </template>
    <CallDetailDrawer v-if="selected" :call="selected" @close="selected = undefined" />
  </section>
</template>

<style scoped>
.log-panel { border: 1px solid var(--border-default); box-shadow: var(--shadow-xs); min-width: 0; background: var(--surface-white); padding: clamp(14px, 2vw, 28px); border-radius: 16px; color: var(--text-primary); font-size: 13px; font-variant-numeric: tabular-nums; }
form, .summary { display: grid; grid-template-columns: 1.4fr 1fr 1fr 1fr; gap: 16px; }
label { display: grid; gap: 7px; min-width: 0; font-weight: 500; }
button, input, select { border: 1px solid var(--border-default); background: white; font: inherit; color: inherit; border-radius: 8px; padding: 0 12px; min-width: 0; height: 38px; }
label > * { width: 100%; }
input, select { box-sizing: border-box; }
button, select { cursor: pointer; }
button:hover:not(:disabled), .selected-user { border-color: var(--brand-primary); color: var(--brand-primary); }
button:disabled { cursor: default; opacity: .45; }
.actions, footer { display: flex; align-items: end; gap: 10px; }
.actions button { flex: 1; }
.actions .primary { background: var(--brand-gradient); border-color: transparent; color: white !important; }
.actions .primary:hover { background: var(--brand-primary-dark); }
.summary { grid-template-columns: repeat(4, minmax(0,1fr)); margin-top: 24px; background: var(--surface-subtle); border-radius: 12px; padding: 16px 20px; color: var(--text-secondary); }
strong { display: block; color: var(--text-primary); font-size: clamp(17px, 1.4vw, 22px); margin-top: 4px; overflow-wrap: anywhere; }
.scroll { overflow-x: auto; container-type: inline-size; }
table { width: 100%; border-collapse: collapse; text-align: right; white-space: nowrap; }
td, th { padding: 13px 9px; border-bottom: 1px solid var(--border-default); }
th { color: var(--text-secondary); font-weight: 600; }
:is(td, th):nth-child(-n+3) { text-align: left; }
tbody tr:hover { background: var(--surface-subtle); }
small, .person, .selected-user { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
small, .person { max-width: 145px; }
small, .hint, footer, .empty { color: var(--text-secondary); }
small { margin-top: 4px; font-size: 12px; }
.hint { font-size: 12px; margin: 14px 0 6px; }
.link { height: auto; padding: 0; border: none; color: var(--brand-primary-dark); background: none; font-weight: 600; }
.link:hover { text-decoration: underline; }
.OK, .ERROR, .CANCELLED { padding: 4px 8px; border-radius: 6px; font-size: 12px; }
.OK { color: #057356; background: #e9f9f2; }
.ERROR, [role=alert] { color: #b42318; background: #fff0ee; }
[role=alert] { padding: 12px; }
.CANCELLED { color: #975a16; background: #fff6dc; }
.empty { padding: 40px 0; text-align: center; }
footer { align-items: center; flex-wrap: wrap; justify-content: flex-end; margin-top: 18px; }
footer span:first-child { margin-right: auto; }
footer button, footer select { height: 32px; }
@media(max-width: 1050px) { form, .summary { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 540px) {
  form { gap: 12px; }
  form label:first-child, .actions { grid-column: 1 / -1; }
  .summary { margin-top: 16px; padding: 14px; }
  footer { gap: 6px; }
  footer button, footer select { padding: 0 6px; }
}
@container (max-width: 910px) {
  table, tbody { display: block; }
  thead { display: none; }
  tr {
    display: grid;
    grid-template-columns: repeat(6, minmax(0, 1fr));
    align-items: center;
    gap: 14px 8px;
    padding: 16px 0;
    border-bottom: 1px solid var(--border-default);
  }
  tbody tr:hover { background: transparent; }
  td { grid-column: span 2; padding: 0; border: 0; text-align: left; white-space: normal; overflow-wrap: anywhere; }
  td:first-child, td:nth-child(2), td:nth-child(3) { grid-column: span 3; }
  td:nth-child(2) { text-align: right; }
  .person, small { max-width: 100%; }
  .person { margin-left: auto; }
  td:nth-last-child(2) { grid-area: 2 / 4 / 3 / 6; text-align: right; }
  td:last-child { grid-area: 2 / 6 / 3 / 7; text-align: right; }
  td[data-label]::before { display: block; content: attr(data-label); font-size: 12px; margin-bottom: 3px; color: var(--text-muted); }
}
</style>
