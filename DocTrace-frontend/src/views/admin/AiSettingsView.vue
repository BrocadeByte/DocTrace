<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import http, { extractApiError, type ApiResponse } from '@/api/http'

const tabs = {
  CHAT: ['对话模型', '用于知识库问答、AI 助手和摘要。已开始的请求会继续使用原模型。'],
  WEB: ['联网搜索', '启用后，AI 助手会在普通对话中按需联网，搜索词和网址将发送给第三方服务。知识库模式不联网。'],
  VISION: ['视觉模型', '用于新入库文档的图片识别。启用后，文档图片可能发给模型服务。'],
  PRICING: ['模型费率', '按每千 Token 的人民币单价估算新请求费用。已记录的费用保持不变。'],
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
  rates: { model: string, input: number | '', output: number | '' }[]
}
interface Settings {
  writable: boolean
  sections: Record<Section, { revision: number, overridden: boolean, hasKey: boolean, config: Spec }>
}

const section = ref<Section>('CHAT')
const settings = ref<Settings>()
const saved = computed(() => settings.value?.sections[section.value])
const form = ref<Spec>()
const busy = ref<Action>()
const message = ref('')
const failed = ref(false)
const probe = computed(() => section.value !== 'PRICING' && form.value?.enabled)
const retainKey = computed(() => {
  const old = saved.value?.config
  const draft = form.value
  return saved.value?.hasKey && old && draft && draft.provider === old.provider &&
    draft.url === old.url && draft.fetchUrl === old.fetchUrl
})
let initial = ''
function canDiscard() {
  return !form.value || initial === JSON.stringify(form.value) || window.confirm('放弃尚未保存的修改？')
}
onBeforeRouteLeave(to => to.path === '/login' || (!busy.value && canDiscard()))

function open(tab: Section) {
  section.value = tab
  message.value = ''
  if (!saved.value) return
  form.value = { ...saved.value.config, key: '', rates: saved.value.config.rates.map(row => ({ ...row })).sort((a, b) => Number(b.model === '*') - Number(a.model === '*')) }
  initial = JSON.stringify(form.value)
}
async function run(action: Action) {
  if (busy.value || (action !== 'load' && !settings.value?.writable)) return
  if (action === 'load' && !canDiscard()) return
  if (action === 'reset' && !window.confirm('清除本项覆盖配置，恢复部署时的默认值？原有服务可能会停用。')) return
  busy.value = action
  message.value = ''
  failed.value = false
  try {
    const base = '/admin/ai-settings'
    const path = action === 'load' ? '' : '/' + section.value + (action === 'save' ? '' : '/' + action)
    const config = form.value && action !== 'reset'
      ? { ...form.value, temperature: form.value.temperature === '' ? null : form.value.temperature }
      : undefined
    const { data } = await http.request<ApiResponse<Settings>>({
      method: action === 'load' ? 'GET' : action === 'save' ? 'PUT' : 'POST',
      url: base + path,
      data: action === 'load' ? undefined : { revision: saved.value?.revision, config },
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
    <header>
      <div>
        <h1>AI 服务</h1>
        <p>管理全站模型和联网服务。向量模型及其密钥由部署环境管理。</p>
      </div>
      <button :disabled="!!busy" @click="run('load')">{{ busy === 'load' ? '读取中…' : '刷新' }}</button>
    </header>
    <p v-if="settings && !settings.writable" class="warning">当前为只读模式，请在部署环境中设置 DOCTRACE_CONFIG_KEY 后重启后端。</p>
    <nav aria-label="服务类别">
      <button v-for="(tab, id) in tabs" :key="id" :aria-pressed="section === id" :disabled="!!busy"
        @click="section !== id && canDiscard() && open(id)">{{ tab[0] }}</button>
    </nav>
    <form v-if="settings && saved && form" :key="section" @submit.prevent="run('save')" @input="message = ''">
      <fieldset :disabled="!!busy || !settings.writable">
        <div class="row">
          <h2>{{ tabs[section][0] }}</h2>
          <span class="tag" :class="{ custom: saved.overridden }">{{ saved.overridden ? '后台配置' : '默认配置' }}</span>
        </div>
        <p>{{ tabs[section][1] }}</p>
        <label v-if="section === 'WEB' || section === 'VISION'" class="toggle">
          <input v-model="form.enabled" type="checkbox" />
          启用{{ section === 'WEB' ? ' You.com 搜索与网页阅读' : '图片识别' }}
        </label>
        <template v-if="section === 'PRICING'">
          <div class="rates">
            <div class="rate"><b>模型名称</b><b>输入单价</b><b>输出单价</b><span /></div>
            <div v-for="(row, i) in form.rates" :key="i" class="rate">
              <input v-model.trim="row.model" aria-label="模型名称" :readonly="i === 0" required maxlength="64" />
              <input v-model.number="row.input" aria-label="输入单价" type="number" min="0" max="10000" step="0.00000001" required />
              <input v-model.number="row.output" aria-label="输出单价" type="number" min="0" max="10000" step="0.00000001" required />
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
        <footer>
          <button v-if="saved.overridden" type="button" class="plain" @click="run('reset')">恢复默认</button>
          <button v-if="probe" type="button" @click="run('test')">{{ busy === 'test' ? '测试中…' : '测试连接' }}</button>
          <button type="submit" class="primary">{{ busy === 'save' ? '保存中…' : probe ? '验证并保存' : '保存配置' }}</button>
        </footer>
      </fieldset>
    </form>
    <p v-if="message" role="status" :class="failed ? 'warning' : 'success'">{{ message }}</p>
  </section>
</template>

<style scoped>
.ai-page { max-width: 900px; margin: 0 auto; color: var(--text-primary); font-size: 14px; }
header, .row, footer, nav { display: flex; align-items: center; gap: 12px; }
header { justify-content: space-between; margin-bottom: 24px; }
h1 { font-size: 24px; font-weight: 700; }
h2 { font-size: 18px; font-weight: 650; }
p, small { color: var(--text-secondary); line-height: 1.7; font-weight: 400; }
p { margin: 6px 0 0; font-size: 13px; }
small { font-size: 12px; }
nav { gap: 4px; margin-bottom: 18px; flex-wrap: wrap; }
button, select, input { font: inherit; border: 1px solid var(--border-default); border-radius: 9px; background: var(--surface-white); color: inherit; padding: 9px 13px; min-width: 0; }
button { cursor: pointer; font-weight: 500; white-space: nowrap; }
button:hover:enabled, input:focus, select:focus { border-color: var(--brand-primary); outline: none; box-shadow: 0 0 0 3px var(--surface-accent); }
button:disabled { opacity: .55; cursor: default; }
button.primary { background: var(--brand-primary); border-color: var(--brand-primary); color: white; }
button.plain, nav button { background: none; color: var(--text-secondary); border-color: transparent; }
nav button[aria-pressed=true] { background: var(--surface-accent); color: var(--brand-primary-dark); font-weight: 600; }
form { padding: 28px; border-radius: 16px; background: var(--surface-white); border: 1px solid var(--border-default); }
fieldset { border: 0; min-width: 0; margin: 0; padding: 0; }
.tag { padding: 3px 9px; border-radius: 8px; background: var(--surface-muted); color: var(--text-secondary); font-size: 12px; }
.tag.custom, .success { color: #087567; background: #e9f8f4; }
.fields, .rates { display: grid; gap: 20px; margin: 24px 0; grid-template-columns: repeat(2, minmax(0, 1fr)); }
.wide { grid-column: 1 / -1; }
label { display: grid; gap: 7px; font-weight: 550; }
input, select { width: 100%; font-weight: 400; height: 42px; }
.toggle { display: flex; align-items: center; cursor: pointer; margin: 24px 0; }
.toggle input { width: 18px; height: 18px; accent-color: var(--brand-primary); }
.hint { font-size: 12px; }
.warning, .success { padding: 12px 16px; border-radius: 10px; margin: 12px 0; overflow-wrap: anywhere; }
.warning { color: #a13a22; background: #fff2ea; }
footer { justify-content: flex-end; padding-top: 20px; margin-top: 20px; border-top: 1px solid var(--border-default); flex-wrap: wrap; }
footer .plain { margin-right: auto; }
.rates { grid-template-columns: 1fr; gap: 10px; }
.rate { display: grid; grid-template-columns: minmax(0, 1.4fr) repeat(2, minmax(0, 1fr)) auto; gap: 10px; align-items: center; }
.rate > :last-child { width: 60px; }
.rate b { font-weight: 550; }
.wrap { flex-wrap: wrap; }
@media (min-width: 769px) and (max-height: 820px) {
  header { margin-bottom: 12px; }
  nav { margin-bottom: 12px; }
  form { padding: 18px 24px; }
  .fields { margin: 14px 0; gap: 12px 20px; }
  label { gap: 4px; }
  input, select { height: 38px; }
  footer { padding-top: 12px; margin-top: 12px; }
}
@media (max-width: 640px) {
  form { padding: 17px; }
  .fields { grid-template-columns: 1fr; gap: 16px; }
  nav { justify-content: space-between; }
  nav button, .rate input, footer button, .rate button { padding: 8px 4px; font-size: 13px; }
  .rate { gap: 5px; font-size: 12px; }
  .rate > :last-child { width: 38px; }
}
</style>
