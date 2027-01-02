<script setup lang="ts">
import AdminHeader from './AdminHeader.vue'
import { computed, defineAsyncComponent, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { homepage, type Editor, type Version } from '@/api/homepage'
import { extractApiError } from '@/api/http'
import { defaults, modes, webUrl, type Homepage } from '@/types/homepage'
import PagePreview from '@/components/homepage/PagePreview.vue'
import SectionEditor from '@/components/homepage/SectionEditor.vue'
import SiteFields from '@/components/homepage/SiteFields.vue'

const HtmlEditor = defineAsyncComponent(() => import('@/components/homepage/HtmlEditor.vue'))
const state = shallowRef<Editor>()
const page = ref(defaults())
const preview = ref<InstanceType<typeof PagePreview>>()
const busy = ref(false)
const dirty = ref(false)
const error = ref('')
const historyOpen = ref(false)
const versions = ref<Version[]>([])
const more = ref(false)
const snapshot = shallowRef<{ page: Homepage; version: number }>()
const label = computed(() => dirty.value ? '未保存' : state.value?.draft ? '已存草稿' : state.value?.version ? '已发布' : '内置首页')
watch(page, () => { dirty.value = true }, { deep: true, flush: 'sync' })

function accept(result: Editor) {
  state.value = result
  page.value = result.config ? structuredClone(result.config) : defaults()
  dirty.value = false
  snapshot.value = undefined
}
async function run(action: () => Promise<void>) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await action() }
  catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      error.value = extractApiError(e)
      ElMessage.error(error.value)
    }
  } finally { busy.value = false }
}
function load() {
  if (!dirty.value || confirm('重新加载会放弃未保存的修改，是否继续？'))
    void run(async () => accept(await homepage.editor()))
}
function save(publish: boolean, reset = false) {
  void run(async () => {
    let note = ''
    const config = reset ? { ...(state.value?.config ?? defaults()), mode: 'DEFAULT' as const } : page.value
    if (publish && config.mode === 'EXTERNAL' && (!webUrl(config.url) || new URL(config.url).origin === location.origin))
      throw new Error('请填写与本站不同源的完整外部网址')
    if (reset) {
      await ElMessageBox.confirm('将立即发布内置首页，保留其他模式已保存的配置，放弃未保存的修改。', '恢复默认首页', { confirmButtonText: '恢复并发布', cancelButtonText: '取消' })
      note = '恢复默认首页'
    } else if (publish) {
      const result = await ElMessageBox.prompt('发布后访客即可看到更新。', '发布' + modes[config.mode], {
        inputPlaceholder: '本次修改说明（选填）', inputPattern: /^.{0,200}$/, inputErrorMessage: '说明最多 200 字',
        confirmButtonText: '确认发布', cancelButtonText: '取消',
      })
      note = result.value || ''
    }
    accept(await homepage.save(state.value!.revision, config, publish, note))
    ElMessage.success(publish ? '已发布 V' + state.value!.version : '草稿已保存，线上首页未改变')
  })
}
function history(append = false) {
  void run(async () => {
    const rows = await homepage.history(append ? versions.value.at(-1)?.version : undefined)
    versions.value = append ? versions.value.concat(rows) : rows
    more.value = rows.length === 20
    historyOpen.value = true
  })
}
function inspect(version: number) {
  void run(async () => {
    snapshot.value = { version, page: await homepage.snapshot(version) }
    historyOpen.value = false
  })
}
function rollback(version: number) {
  void run(async () => {
    await ElMessageBox.confirm('将以 V' + version + ' 的完整配置重新发布，替换当前草稿和未保存的编辑。', '回滚首页', {
      confirmButtonText: '确认回滚', cancelButtonText: '取消', type: 'warning',
    })
    accept(await homepage.rollback(state.value!.revision, version))
    historyOpen.value = false
    ElMessage.success('回滚成功，已发布 V' + state.value!.version)
  })
}
function unload(e: BeforeUnloadEvent) {
  if (dirty.value) { e.preventDefault(); e.returnValue = true }
}
onBeforeRouteLeave(() => !dirty.value || confirm('尚有未保存的修改，确定离开？'))
onMounted(() => { load(); window.addEventListener('beforeunload', unload) })
onUnmounted(() => window.removeEventListener('beforeunload', unload))
</script>

<template>
  <section class="studio" v-loading="busy">
    <AdminHeader title="首页管理"
      :description="state ? `线上版本 ${state.version ? 'V' + state.version : '默认'} · ${label}` : '正在读取首页配置…'">
      <template #actions>
        <div v-if="snapshot" class="actions">
          <b>正在预览 V{{ snapshot.version }}</b>
          <el-button @click="snapshot = undefined">返回编辑</el-button>
          <el-button type="primary" @click="rollback(snapshot.version)">回滚此版本</el-button>
        </div>
        <div v-else-if="state" class="actions">
          <el-button text @click="save(true, true)">恢复默认首页</el-button>
          <el-button @click="history()">历史版本</el-button>
          <el-button @click="save(false)">保存草稿</el-button>
          <el-button type="primary" @click="save(true)">发布更新</el-button>
        </div>
      </template>
    </AdminHeader>
    <div v-if="error" class="error">{{ error }} <el-button link type="primary" @click="load">重新加载</el-button></div>
    <div v-if="state" class="workspace" :class="{ inspecting: snapshot, coding: !snapshot && page.mode === 'HTML' }">
      <aside v-if="!snapshot" class="controls" :inert="busy">
        <div class="modes">
          <button v-for="(name, key) in modes" :key="key" :aria-pressed="page.mode === key" @click="page.mode = key">{{ name }}</button>
        </div>
        <template v-if="page.mode === 'DEFAULT'">
          <h2>使用内置首页</h2>
          <p>沿用 DocTrace 的原始设计。切换至可视化编辑，可以直接修改当前布局、文案和配色。</p>
          <el-button type="primary" plain @click="page.mode = 'VISUAL'">编辑首页布局</el-button>
          <p>切换模式会保留其他模式的内容。保存草稿仅供管理员查看，发布后才对访客生效。</p>
        </template>
        <template v-else>
          <SiteFields v-model="page.site" :mode="page.mode" />
          <template v-if="page.mode === 'VISUAL'">
            <h2>页面模块</h2>
            <SectionEditor v-model="page.sections" v-model:site="page.site" @focus-section="preview?.focusSection($event)" />
          </template>
          <template v-else>
            <label class="line">显示系统登录入口<el-switch v-model="page.showLogin" /></label>
            <HtmlEditor v-if="page.mode === 'HTML'" v-model="page" />
            <template v-else>
              <label>外部网页地址<input v-model.trim="page.url" type="url" placeholder="https://example.com" maxlength="2048"></label>
              <p>请使用允许嵌入的外部网站。沙箱会限制表单、登录和部分脚本功能。若站点拒绝显示，访客可点击「查看默认首页」。</p>
            </template>
          </template>
        </template>
      </aside>
      <PagePreview ref="preview" :key="snapshot?.version ?? page.mode" :page="snapshot?.page ?? page" :version="snapshot?.version ?? state.version + 1" />
    </div>
    <el-drawer v-model="historyOpen" title="历史版本" size="min(460px, 100vw)" append-to-body>
      <el-empty v-if="!versions.length" description="发布首页后，版本将显示在这里" />
      <div v-for="row in versions" :key="row.version" class="record">
        <strong>V{{ row.version }} · {{ modes[row.mode] }}</strong>
        <el-tag v-if="row.version === state?.version" size="small">线上</el-tag>
        <p>{{ row.note || '未填写说明' }}</p>
        <small>{{ new Date(row.createdAt).toLocaleString() }} · 管理员 ID {{ row.actor }}</small>
        <div>
          <el-button link type="primary" @click="inspect(row.version)">预览</el-button>
          <el-button link @click="rollback(row.version)">回滚</el-button>
        </div>
      </div>
      <el-button v-if="more" @click="history(true)">加载更早版本</el-button>
    </el-drawer>
  </section>
</template>

<style scoped>
.studio { display: flex; flex-direction: column; height: calc(100dvh - 120px); min-height: 540px; gap: 20px; }
.studio .admin-header { margin: 0; }
.actions, .controls :deep(.line), .controls :deep(.pair) { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.actions { flex-wrap: wrap; }
.actions .el-button { margin: 0; height: 38px; border-radius: 10px; font-weight: 550; }
.actions .el-button--primary { background: var(--brand-gradient); border: none; box-shadow: 0 4px 10px #3558e72b; }
h2 { font-size: 16px; }
p, .controls :deep(.help), small, .controls :deep(small) { font-size: 13px; color: var(--text-muted); line-height: 1.7; }
.error { color: #b42318; font-size: 14px; }
.workspace { display: grid; grid-template-columns: clamp(330px, 32%, 420px) minmax(0, 1fr); grid-template-rows: minmax(0, 1fr); flex: 1; min-height: 0; gap: 20px; }
.workspace.coding { grid-template-columns: minmax(350px, 43%) minmax(0, 1fr); }
.workspace.inspecting { grid-template-columns: minmax(0, 1fr); }
.controls { display: flex; flex-direction: column; gap: 18px; overflow: auto; padding: 18px; background: white; border: 1px solid var(--border-default); border-radius: 16px; box-shadow: var(--shadow-xs); font-size: 13px; }
.controls > * { flex-shrink: 0; }
.modes { display: grid; grid-template-columns: 1fr 1fr; gap: 6px; }
.modes button { padding: 10px 4px; border-radius: 8px; font-size: 13px; color: var(--text-secondary); background: var(--surface-subtle); border: 1px solid transparent; }
.modes button:hover { border-color: #c7cafa; }
.modes button[aria-pressed=true] { color: var(--brand-primary-dark); background: var(--surface-accent); border-color: #c7cafa; font-weight: 600; }
.controls :deep(.fields) { display: flex; flex-direction: column; gap: 12px; }
.controls :deep(label:not(.line, .upload)) { display: grid; gap: 5px; min-width: 0; }
.controls :deep(input:not([hidden],[type=color],[type=checkbox])), .controls :deep(textarea), .controls :deep(select) {
  font: inherit; width: 100%; min-width: 0; padding: 8px 10px; border-radius: 7px; border: 1px solid var(--border-default);
  color: var(--text-primary); background: white; resize: vertical;
}
.controls :deep(input:focus), .controls :deep(textarea:focus) { outline: 2px solid #bfc3ff; }
.record { padding: 14px 0; border-bottom: 1px solid var(--border-default); font-size: 14px; overflow-wrap: anywhere; }
.record p, .record div { margin-top: 6px; }
.record strong { margin-right: 10px; }
@media (max-width: 960px) {
  .studio { height: auto; min-height: 0; }
  .workspace, .workspace.coding { grid-template-columns: minmax(0, 1fr); grid-template-rows: auto 65vh; }
  .workspace.inspecting { grid-template-rows: 70vh; }
  .controls { max-height: 64vh; }
  .actions { gap: 6px; }
  .actions .el-button { padding: 8px; }
}
@media (max-width: 540px) {
  .actions { display: grid; grid-template-columns: 1fr 1fr; width: 100%; }
  .actions b { grid-column: 1 / -1; }
  .controls { padding: 12px; }
}
</style>
