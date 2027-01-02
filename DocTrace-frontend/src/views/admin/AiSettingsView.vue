<script setup lang="ts">
import AdminHeader from './AdminHeader.vue'
import { computed, onMounted, ref } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import http, { extractApiError, type ApiResponse } from '@/api/http'

const icons = {
  CHAT: 'M4 4h16a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1H9l-6 4V5a1 1 0 0 1 1-1ZM8 9h8m-8 4h5',
  CONTEXT: 'M3 7l9-5 9 5-9 5zM3 12l9 5 9-5M3 17l9 5 9-5',
  WEB: 'M2 12h20M12 2a10 10 0 1 0 0 20 10 10 0 1 0 0-20M12 2q-8 10 0 20 8-10 0-20',
  VISION: 'M3 4h18v16H3zM3 17l6-6 5 5 3-3 4 4M16 8a1 1 0 1 0 0 2 1 1 0 1 0 0-2',
  PRICING: 'M3 4h18v16H3zM3 9h18M8 15h3',
}

const tabs = {
  CHAT: ['对话模型', '用于知识库问答、AI 助手和摘要。已开始的请求会继续使用原模型。'],
  CONTEXT: ['上下文管理', '适用于 AI 助手的新一轮提问。已有会话沿用原检查点，正在生成的回答继续使用原配置。'],
  WEB: ['联网搜索', '启用后，AI 助手会在普通对话中按需联网，搜索词和网址将发送给第三方服务。知识库模式不联网。'],
  VISION: ['视觉模型', '用于新入库文档的图片识别。启用后，文档图片可能发给模型服务。'],
  PRICING: ['模型费率', '按每百万 Token 的人民币单价估算费用。缓存单价留空或供应商未返回命中量时，按普通输入计费。历史费用保持不变。'],
} as const
type Section = keyof typeof tabs
type Action = 'load' | 'test' | 'save' | 'reset'
interface Spec {
  provider: string
  url: string
  model: string
  temperature: number | '' | null
  enabled: boolean
  fetchUrl: string
  key: string
  rates: { model: string, input: number | '', cachedInput?: number | '' | null, output: number | '' }[]
}
interface Budget {
  window: number
  maxTokens: number
  retainTokens: number
  summaryTokens: number
  outputReserve: number
  headroom: number
  thresholdRatio: number
}
interface Saved<T> { revision: number, overridden: boolean, hasKey: boolean, config: T }
interface Settings {
  writable: boolean
  sections: Record<Exclude<Section, 'CONTEXT'>, Saved<Spec>> & { CONTEXT: Saved<Budget> }
}

const section = ref<Section>('CHAT')
const settings = ref<Settings>()
const saved = computed(() => settings.value?.sections[section.value])
const form = ref<Spec>()
const budget = ref<Budget>()
const modelWindow = ref<number>()
const switching = computed(() => {
  if (section.value !== 'CHAT' || !form.value || !settings.value) return false
  const current = settings.value.sections.CHAT.config
  return form.value.model !== current.model || form.value.provider !== current.provider || form.value.url !== current.url
})
const percentage = computed({
  get: () => budget.value?.thresholdRatio ? Number((100 * budget.value.thresholdRatio).toFixed(10)) : '',
  set: (value: number | '') => {
    if (budget.value) budget.value.thresholdRatio = Number(value) / 100
  },
})
const preview = computed(() => {
  const b = budget.value
  if (!b) return
  const whole = [b.window, b.outputReserve, b.maxTokens, b.summaryTokens, b.headroom, b.retainTokens]
  if (whole.some((v, i) => !Number.isInteger(v) || v > 2147483647 || v < (i < 4 ? 1 : 0))
    || !(b.thresholdRatio > 0 && b.thresholdRatio <= 1)) return { error: '请检查各项整数和窗口使用比例。' }
  const byRatio = Math.floor(b.window * b.thresholdRatio)
  const byRoom = b.window - b.outputReserve - b.headroom
  const limit = Math.min(b.maxTokens, byRatio, byRoom)
  const history = b.retainTokens + b.summaryTokens
  if (limit <= history) return { error: '实际压缩阈值须大于近期保留量和摘要上限之和。请检查窗口、预留量与压缩上限。' }
  return {
    limit, history, share: (100 * limit / b.window).toFixed(2),
    reason: limit === b.maxTokens ? '' : limit === byRatio ? '窗口使用比例' : '输出预留和安全余量',
  }
})
function preset(maxTokens: number, retainTokens: number, summaryTokens: number) {
  if (budget.value) Object.assign(budget.value, { maxTokens, retainTokens, summaryTokens })
  message.value = ''
}
const busy = ref<Action>()
const message = ref('')
const failed = ref(false)
const probe = computed(() => section.value !== 'PRICING' && form.value?.enabled)
const retainKey = computed(() => {
  const old = section.value === 'CONTEXT' ? undefined : settings.value?.sections[section.value].config
  const draft = form.value
  return saved.value?.hasKey && old && draft && draft.provider === old.provider &&
    draft.url === old.url && draft.fetchUrl === old.fetchUrl
})
let initial = ''
function canDiscard() {
  return (!form.value && !budget.value) || initial === JSON.stringify(budget.value ?? form.value) || window.confirm('放弃尚未保存的修改？')
}
onBeforeRouteLeave(to => to.path === '/login' || (!busy.value && canDiscard()))

// 后端既有配置按千 Token 存储，页面统一按百万展示，避免已有费率被放大。
function rateUnit(value: number | null | '' | undefined, toMillion: boolean) {
  if (value == null || value === '') return null
  return Number((toMillion ? value * 1000 : value / 1000).toFixed(toMillion ? 5 : 8))
}
function open(tab: Section) {
  section.value = tab
  message.value = ''
  if (!settings.value) return
  modelWindow.value = undefined
  budget.value = undefined
  form.value = undefined
  if (tab === 'CONTEXT') {
    budget.value = { ...settings.value.sections.CONTEXT.config }
  } else {
    const config = settings.value.sections[tab].config
    form.value = { ...config, key: '', rates: config.rates.map(row => ({
      model: row.model, input: rateUnit(row.input, true) ?? '', output: rateUnit(row.output, true) ?? '',
      cachedInput: rateUnit(row.cachedInput, true),
    } as Spec['rates'][number])).sort((a, b) => Number(b.model === '*') - Number(a.model === '*')) }
  }
  initial = JSON.stringify(budget.value ?? form.value)
}
async function run(action: Action) {
  if (busy.value || (action !== 'load' && !settings.value?.writable)) return
  if (action === 'load' && !canDiscard()) return
  if (action === 'save' && preview.value?.error) return
  if (action === 'reset' && !window.confirm('清除本项覆盖配置，恢复部署时的默认值？')) return
  let capacity = switching.value ? modelWindow.value : undefined
  if (action === 'reset' && section.value === 'CHAT') {
    const input = window.prompt('请填写部署默认模型支持的上下文窗口（Token），当前配置为 ' + settings.value?.sections.CONTEXT.config.window)
    if (input === null) return
    capacity = Number(input)
    if (!Number.isInteger(capacity) || capacity <= 0) {
      failed.value = true
      message.value = '请输入有效的模型上下文窗口。'
      return
    }
  }
  busy.value = action
  message.value = ''
  failed.value = false
  try {
    const base = '/admin/ai-settings'
    const path = action === 'load' ? '' : '/' + section.value + (action === 'save' ? '' : '/' + action)
    const config = action === 'reset' ? undefined : budget.value ?? (form.value
      ? { ...form.value, temperature: form.value.temperature === '' ? null : form.value.temperature }
      : undefined)
    if (config && 'rates' in config && section.value === 'PRICING') {
      config.rates = config.rates.map(row => ({
        model: row.model, input: rateUnit(row.input, false) ?? '', output: rateUnit(row.output, false) ?? '',
        cachedInput: rateUnit(row.cachedInput, false),
      }))
    }
    const { data } = await http.request<ApiResponse<Settings>>({
      method: action === 'load' ? 'GET' : action === 'save' ? 'PUT' : 'POST',
      url: base + path,
      data: action === 'load' ? undefined : {
        revision: saved.value?.revision, config, modelWindow: capacity,
        chatRevision: budget.value && action === 'save' ? settings.value?.sections.CHAT.revision : undefined,
      },
      timeout: 150000,
    })
    if (!data.success) throw new Error(data.message || '操作失败')
    if (action !== 'test') {
      settings.value = data.data
      open(section.value)
    }
    message.value = { load: '', test: '连接成功，配置尚未保存。', save: '配置已生效。', reset: '已恢复默认配置。' }[action]
  } catch (error) {
    failed.value = true
    message.value = extractApiError(error)
  } finally {
    busy.value = undefined
  }
}
onMounted(() => run('load'))
</script>

<template>
  <section class="ai-page">
    <AdminHeader title="AI 服务" description="配置全站模型与联网搜索。向量模型及其密钥由部署环境管理。"
      :busy="!!busy" @refresh="run('load')" />
    <p v-if="settings && !settings.writable" class="warning">当前为只读模式，请在部署环境中设置 DOCTRACE_CONFIG_KEY 后重启后端。</p>
    <div class="service-layout">
      <nav class="admin-tabs" aria-label="服务类别">
        <button v-for="(tab, id) in tabs" :key="id" :aria-pressed="section === id" :disabled="!!busy"
          @click="section !== id && canDiscard() && open(id)">
          <svg width="18" height="18" viewBox="0 0 24 24" stroke="currentColor" fill="none" stroke-width="1.7" stroke-linejoin="round" stroke-linecap="round" aria-hidden="true">
            <path :d="icons[id]" />
          </svg>
          {{ tab[0] }}
        </button>
      </nav>
      <form v-if="settings && saved && (form || budget)" :key="section" @submit.prevent="run('save')" @input="message = ''">
        <fieldset :disabled="!!busy || !settings.writable">
          <div class="row">
            <h2>{{ tabs[section][0] }}</h2>
            <span class="tag" :class="{ custom: saved.overridden }">{{ saved.overridden ? '后台配置' : '默认配置' }}</span>
          </div>
          <p>{{ tabs[section][1] }}</p>
          <template v-if="budget && preview">
            <div class="row wrap presets">
              <span>快速设置</span>
              <button type="button" @click="preset(24000, 6000, 2000)">节省成本</button>
              <button type="button" @click="preset(48000, 12000, 3000)">均衡</button>
              <button type="button" @click="preset(96000, 24000, 5000)">长对话</button>
              <small>仅调整压缩上限、保留量和摘要长度</small>
            </div>
            <div class="fields">
              <label>模型上下文窗口
                <input v-model.number="budget.window" type="number" min="1" required />
                <small>请按 {{ settings.sections.CHAT.config.model }} 的实际容量填写。</small>
              </label>
              <label>自动压缩触发上限
                <input v-model.number="budget.maxTokens" type="number" min="1" required />
                <small>达到阈值先清理已读的工具结果，仍超限再压缩历史。</small>
              </label>
              <label>近期历史保留量
                <input v-model.number="budget.retainTokens" type="number" min="0" required />
                <small>优先保留最近完整轮次，空间不足时可能继续压缩。</small>
              </label>
              <label>摘要最大长度
                <input v-model.number="budget.summaryTokens" type="number" min="1" required />
                <small>每次合并旧摘要和新增历史时的输出上限。</small>
              </label>
            </div>
            <details>
              <summary>高级设置</summary>
              <div class="fields metrics">
                <label>窗口使用比例（%）<input v-model.number="percentage" type="number" min="0.000001" max="100" step="any" required /></label>
                <label>模型输出预留<input v-model.number="budget.outputReserve" type="number" min="1" required /></label>
                <label>安全余量<input v-model.number="budget.headroom" type="number" min="0" required /></label>
              </div>
            </details>
            <div aria-live="polite">
              <p v-if="preview.error" class="warning">{{ preview.error }}</p>
              <div v-else class="preview">
                <div class="fields metrics">
                  <div>实际压缩阈值<strong>{{ preview.limit?.toLocaleString() }}</strong></div>
                  <div>历史目标预算<strong>{{ preview.history?.toLocaleString() }}</strong></div>
                  <div>阈值占窗口比例<strong>{{ preview.share }}%</strong></div>
                </div>
                <p v-if="preview.reason">受{{ preview.reason }}限制，实际阈值低于填写的上限。</p>
                <small>长度单位为 Token。预览按默认输出预留计算，单次请求预留更多输出时阈值会降低。</small>
              </div>
            </div>
          </template>
          <template v-else-if="form">
          <label v-if="section === 'WEB' || section === 'VISION'" class="toggle">
            <input v-model="form.enabled" type="checkbox" />
            启用{{ section === 'WEB' ? ' You.com 搜索与网页阅读' : '图片识别' }}
          </label>
          <template v-if="section === 'PRICING'">
            <div class="rates">
              <div class="rate"><b>模型名称</b><b>普通输入</b><b>缓存命中</b><b>输出单价</b><span /></div>
              <div v-for="(row, i) in form.rates" :key="i" class="rate">
                <label><span>模型名称</span><input v-model.trim="row.model" aria-label="模型名称" :readonly="i === 0" required maxlength="64" /></label>
                <label><span>普通输入</span><input v-model.number="row.input" aria-label="输入单价" type="number" min="0" max="10000000" step="0.00001" required /></label>
                <label><span>缓存命中</span><input v-model.number="row.cachedInput" aria-label="缓存命中单价" type="number" min="0" max="10000000" step="0.00001" placeholder="同输入" /></label>
                <label><span>输出单价</span><input v-model.number="row.output" aria-label="输出单价" type="number" min="0" max="10000000" step="0.00001" required /></label>
                <button type="button" class="plain" :disabled="i === 0" @click="form.rates.splice(i, 1); message = ''">移除</button>
              </div>
            </div>
            <div class="row wrap">
              <button type="button" :disabled="form.rates.length >= 100" @click="form.rates.push({ model: '', input: '', output: '' }); message = ''">＋ 添加模型</button>
              <p>未匹配到模型名时使用 * 的费率。</p>
            </div>
          </template>
          <div v-else-if="form.enabled" class="fields">
            <label v-if="section === 'CHAT'">接口类型
              <select v-model="form.provider" @change="form.url = form.provider === 'openai' ? 'https://api.openai.com' : 'https://dashscope.aliyuncs.com'; form.key = ''">
                <option value="openai">OpenAI 兼容接口</option>
                <option value="dashscope">DashScope 原生接口</option>
              </select>
            </label>
            <label v-if="section === 'VISION'">接口类型
              <select v-model="form.provider" @change="form.key = ''">
                <option value="reuse">复用对话服务的地址和密钥</option>
                <option value="openai">独立 OpenAI 兼容接口</option>
              </select>
            </label>
            <label v-if="section !== 'WEB'">模型名称
              <input v-model.trim="form.model" maxlength="64" :required="form.provider !== 'reuse'" :placeholder="form.provider === 'reuse' ? '留空使用对话模型' : '填写供应商提供的模型名'" />
            </label>
            <template v-if="form.provider !== 'reuse'">
              <label class="wide">{{ section === 'WEB' ? '搜索接口 URL' : '基础 URL' }}
                <input v-model.trim="form.url" type="url" required placeholder="https://" maxlength="512" />
                <small v-if="form.provider === 'openai'">系统自动追加 /v1/chat/completions。</small>
              </label>
              <label v-if="section === 'WEB'" class="wide">网页阅读接口 URL
                <input v-model.trim="form.fetchUrl" type="url" required maxlength="512" />
              </label>
              <label :class="{ wide: section !== 'CHAT' }">API Key
                <input v-model="form.key" type="password" autocomplete="new-password" :required="!retainKey"
                  :placeholder="retainKey ? '已配置，留空保留原密钥' : '请输入 API Key'" />
                <small>更换服务地址或供应商后需重新输入。</small>
              </label>
            </template>
            <label v-if="section === 'CHAT'">Temperature
              <input v-model.number="form.temperature" type="number" min="0" max="2" step="any" placeholder="使用模型默认值" />
              <small>范围 0–2，具体取值以模型支持为准。</small>
            </label>
          </div>
          <p v-if="section === 'CHAT' && settings.sections.VISION.config.enabled && settings.sections.VISION.config.provider === 'reuse'" class="hint">
            视觉服务正在复用对话接口。请确认新服务支持图片识别，保存后可前往视觉模型页测试。
          </p>
          <p v-if="probe" class="hint">测试和保存都会发起真实请求，可能产生费用。{{ section === 'WEB' ? '将搜索并读取 example.com。' : '请确认服务地址可信。' }}</p>
          <label v-if="switching" class="capacity">目标模型支持的上下文窗口（Token）
            <input v-model.number="modelWindow" type="number" min="1" max="2147483647" required />
            <small>按供应商说明填写。若小于当前配置的 {{ settings.sections.CONTEXT.config.window }}，请先在上下文管理中调小窗口。</small>
          </label>
          </template>
          <footer>
            <button v-if="saved.overridden" type="button" class="plain" @click="run('reset')">恢复默认</button>
            <button v-if="probe" type="button" @click="run('test')">{{ busy === 'test' ? '测试中…' : '测试连接' }}</button>
            <button type="submit" class="primary" :disabled="!!preview?.error">{{ busy === 'save' ? '保存中…' : probe ? '验证并保存' : budget ? '保存并生效' : '保存配置' }}</button>
          </footer>
        </fieldset>
      </form>
      <p v-if="message" role="status" :class="failed ? 'warning' : 'success'">{{ message }}</p>
    </div>
  </section>
</template>

<style scoped src="./admin.css"></style>
<style scoped>
.ai-page { color: var(--text-primary); font-size: 14px; }
.service-layout {
  display: grid;
  grid-template-columns: clamp(174px, 18%, 220px) minmax(0, 1fr);
  gap: 16px 20px;
  align-items: start;
}
.service-layout > [role=status] { grid-column: -2 / -1; margin: 0; }
.service-layout nav { width: 100%; flex-direction: column; align-items: stretch; padding: 7px; }
.service-layout nav button { justify-content: flex-start; gap: 12px; padding: 13px 15px; }
.row, footer { display: flex; align-items: center; gap: 12px; }
h2 { font-size: 18px; font-weight: 650; }
p, small { color: var(--text-secondary); line-height: 1.7; font-weight: 400; }
p { margin: 6px 0 0; font-size: 13px; }
small { font-size: 12px; }
button, select, input { font: inherit; border: 1px solid var(--border-default); border-radius: 9px; background: var(--surface-white); color: inherit; padding: 9px 13px; min-width: 0; }
button { cursor: pointer; font-weight: 500; white-space: nowrap; }
form button:hover:enabled, input:focus, select:focus { border-color: var(--brand-primary); outline: none; box-shadow: 0 0 0 3px var(--surface-accent); }
button:disabled { opacity: .55; cursor: default; }
button.primary { background: var(--brand-gradient); box-shadow: 0 4px 10px #3558e72b; border-color: transparent; color: white; }
button.plain { background: none; color: var(--text-secondary); border-color: transparent; }
form { min-width: 0; padding: 24px 28px; box-shadow: var(--shadow-xs); border-radius: 16px; background: var(--surface-white); border: 1px solid var(--border-default); }
fieldset { border: 0; min-width: 0; margin: 0; padding: 0; }
.tag { padding: 3px 9px; border-radius: 8px; background: var(--surface-muted); color: var(--text-secondary); font-size: 12px; }
.tag.custom, .success { color: #087567; background: #e9f8f4; }
.fields, .rates { display: grid; gap: 20px; margin: 24px 0; grid-template-columns: repeat(2, minmax(0, 1fr)); }
.presets, .capacity { margin-top: 18px; }
.presets button { font-size: 13px; padding: 6px 10px; }
summary { cursor: pointer; color: var(--brand-primary-dark); font-weight: 600; }
.preview { background: var(--surface-muted); padding: 16px; margin-top: 18px; border-radius: 12px; }
.metrics { grid-template-columns: repeat(3, minmax(0, 1fr)); }
.preview .metrics { margin: 0 0 8px; font-size: 13px; color: var(--text-secondary); }
.preview strong { display: block; margin-top: 4px; color: var(--text-primary); font-size: 20px; font-variant-numeric: tabular-nums; }
.wide { grid-column: 1 / -1; }
label { display: grid; gap: 7px; font-weight: 550; }
input, select { width: 100%; font-weight: 400; height: 42px; }
.toggle { display: flex; align-items: center; cursor: pointer; margin: 24px 0; }
.toggle input { width: 18px; height: 18px; accent-color: var(--brand-primary); }
.hint { font-size: 12px; border-left: 3px solid #c3ceff; padding-left: 10px; }
.warning, .success { padding: 12px 16px; border-radius: 10px; margin: 12px 0; overflow-wrap: anywhere; }
.warning { color: #a13a22; background: #fff2ea; }
footer { justify-content: flex-end; padding-top: 20px; margin-top: 20px; border-top: 1px solid var(--border-default); flex-wrap: wrap; }
footer .plain { margin-right: auto; }
.rates { grid-template-columns: 1fr; gap: 10px; }
.rate { display: grid; grid-template-columns: minmax(0, 1.4fr) repeat(3, minmax(0, 1fr)) auto; gap: 10px; align-items: center; }
.rate > :last-child { width: 60px; }
.rate label { min-width: 0; }
@media (min-width: 641px) { .rate label span { display: none; } }
.rate b { font-weight: 550; }
.wrap { flex-wrap: wrap; }
@media (min-width: 769px) and (max-height: 820px) {
  form { padding: 18px 24px; }
  .fields { margin: 14px 0; gap: 12px 20px; }
  label { gap: 4px; }
  input, select { height: 38px; }
  footer { padding-top: 12px; margin-top: 12px; }
}
@media (max-width: 1120px) {
  .service-layout { grid-template-columns: minmax(0, 1fr); }
  .service-layout nav { flex-direction: row; padding: 4px; }
  .service-layout nav button { padding: 10px 8px; gap: 6px; justify-content: center; }
}
@media (max-width: 640px) {
  form { padding: 17px; }
  .fields { grid-template-columns: 1fr; gap: 16px; }
  footer button { padding: 8px 12px; font-size: 13px; }
  .service-layout nav { display: grid; grid-template-columns: repeat(5, minmax(0,1fr)); }
  .service-layout nav button { flex-direction: column; font-size: clamp(10px, 3vw, 12px); padding: 9px 0; }
  .rate:first-child { display: none; }
  .rate { grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; padding: 12px; background: var(--surface-subtle); border-radius: 12px; }
  .rate label:first-child { grid-column: span 2; }
  .rate button { grid-area: 1 / 3; align-self: end; justify-self: end; }
  .rate input { font-size: 13px; padding: 7px; }
  .rate label { font-size: 12px; }
  .metrics { gap: 10px; }
  .preview strong { font-size: 16px; overflow-wrap: anywhere; }
}
</style>
