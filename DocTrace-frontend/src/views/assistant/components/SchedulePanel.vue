<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAppStore } from '@/stores/app'
import { extractApiError } from '@/api/http'
import { days, describe, frequencies, schedules, type Change, type Definition, type Run, type Schedule } from '@/api/schedule'
import ModeSwitcher from './ModeSwitcher.vue'
import GroupSelect from './GroupSelect.vue'
import AssistantMessage, { type UiAssistantMessage } from './AssistantMessage.vue'
import DocumentPreviewModal from '@/components/DocumentPreviewModal.vue'
import { toUi, useCitationPreview } from '../assistantMessage'

const emit = defineEmits<{ close: []; unread: [count: number] }>()
const result = ref<UiAssistantMessage>()
const { previewVisible, previewDocument, openCitation } = useCitationPreview()

async function openResult(id: number) {
  try { result.value = toUi(await schedules.result(id)) }
  catch (err) { ElMessage.error(extractApiError(err, '无法打开执行结果')) }
}

const app = useAppStore()
const items = ref<Schedule[]>([])
const runs = ref<Run[]>([])
const selected = ref<Schedule>()
const draft = ref<Definition>()
const search = ref('')
const busy = ref(false)
const loading = ref(true)
const labels: Record<string, string> = {
  ACTIVE: '已启用', PAUSED: '已暂停', ENDED: '已结束', RUNNING: '执行中', PENDING: '排队中',
  COMPLETED: '成功', FAILED: '失败', STOPPED: '已停止', INTERRUPTED: '已中断', SKIPPED: '已跳过',
}
const visible = computed(() => items.value.filter(t => t.definition.name.includes(search.value.trim())))
const title = computed(() => draft.value ? selected.value ? '编辑任务' : '新建任务' : selected.value ? '执行历史' : '定时任务')
const format = (time: string) => new Date(time).toLocaleString('zh-CN', { hour12: false })
const groupName = (id: number | null) => app.visibleGroups.find(g => g.groupId === id)?.groupName ?? '小组 #' + id
const notify = (e: unknown) => ElMessage.error(extractApiError(e,'任务操作失败'))
let timer: number
let version = 0

async function refresh(silent = false) {
  const current = ++version
  try {
    const id = selected.value?.id
    if (id && !draft.value) {
      const history = await schedules.history(id)
      if (current !== version) return
      runs.value = history
      const unread = history.find(r => r.unread)
      if (unread) await schedules.read(id, unread.id)
    }
    const list = await schedules.list()
    if (current !== version) return
    items.value = list
    emit('unread', list.reduce((n,t) => n + t.unread, 0))
  } catch (e) {
    if (!silent) notify(e)
  } finally {
    if (current === version) loading.value = false
  }
}

onMounted(() => {
  void app.loadGroupsIfNeeded()
  void refresh()
  timer = window.setInterval(() => {
    if (!document.hidden && !busy.value && !draft.value) void refresh(true)
  }, 5000)
})
onUnmounted(() => { ++version; window.clearInterval(timer) })

function edit(task?: Schedule) {
  selected.value = task
  draft.value = task ? JSON.parse(JSON.stringify(task.definition)) : {
    name: '', prompt: '', toolMode: 'CHAT', groupId: null,
    rule: { type: 'DAILY', time: '08:00', timezone: 'Asia/Shanghai' },
  }
  defaults()
}
function defaults() {
  const r = draft.value!.rule
  r.time ||= '08:00'
  r.weekdays ||= [1]
  r.monthDay ||= 1
  r.minutes ||= 60
}
function back() {
  selected.value = undefined
  draft.value = undefined
  runs.value = []
  void refresh()
}
function history(t: Schedule) {
  selected.value = t
  loading.value = true
  void refresh()
}

async function change(action: Change['action'], task?: Schedule) {
  if (busy.value) return
  const definition = draft.value ?? task!.definition
  if (action === 'DELETE') {
    try {
      await ElMessageBox.confirm('删除「' + definition.name + '」？已生成的会话会保留。', '删除任务',
        { confirmButtonText:'删除', cancelButtonText:'取消', type:'warning' })
    } catch { return }
  }
  busy.value = true
  try {
    const { type, timezone, time, date, weekdays, monthDay, minutes } = definition.rule
    const rule = { type, timezone, time: type === 'INTERVAL' ? undefined : time,
      date: type === 'ONCE' ? date : undefined, weekdays: type === 'WEEKLY' ? weekdays : undefined,
      monthDay: type === 'MONTHLY' ? monthDay : undefined, minutes: type === 'INTERVAL' ? minutes : undefined }
    await schedules.apply({ action, id: task?.id, revision: task?.revision, definition: { ...definition, rule } })
    ElMessage.success(action === 'RUN' ? '已加入执行队列' : '操作成功')
    back()
  } catch (e) { notify(e) }
  finally { busy.value = false }
}
</script>

<template>
  <el-dialog :model-value="true" :title="title" width="min(660px, 94vw)" align-center
    :close-on-click-modal="false" @closed="emit('close')" append-to-body class="schedule-panel">
    <form v-if="draft" @submit.prevent="change(selected ? 'UPDATE' : 'CREATE', selected)">
      <label>任务名称<input v-model.trim="draft.name" required maxlength="100" placeholder="例如，每日 AI 资讯" /></label>
      <div class="line">
        <ModeSwitcher :mode="draft.toolMode" @update:mode="m => { draft!.toolMode = m; draft!.groupId = null }" />
        <GroupSelect v-if="draft.toolMode === 'KB_SEARCH'" v-model="draft.groupId" :groups="app.visibleGroups" required />
      </div>
      <label>任务指令<textarea v-model.trim="draft.prompt" rows="4" required maxlength="4000"
        placeholder="写下每次执行时助手需要完成的事，不依赖之前的聊天记录。" /></label>
      <div class="line">
        <label>执行频率<select v-model="draft.rule.type">
          <option v-for="(name,key) in frequencies" :key="key" :value="key">{{ name }}</option>
        </select></label>
        <label v-if="draft.rule.type === 'ONCE'">日期<input type="date" v-model="draft.rule.date" required /></label>
        <label v-if="draft.rule.type === 'MONTHLY'">每月几号<input type="number" min="1" max="31" v-model.number="draft.rule.monthDay" required /></label>
        <label v-if="draft.rule.type === 'INTERVAL'">间隔（分钟）<input type="number" min="15" max="525600" v-model.number="draft.rule.minutes" required /></label>
        <label v-else>时间<input type="time" v-model="draft.rule.time" required /></label>
      </div>
      <div v-if="draft.rule.type === 'WEEKLY'" class="week">
        <label v-for="(day,i) in days" :key="day"><input v-model="draft.rule.weekdays" type="checkbox" :value="i+1" />{{ day }}</label>
      </div>
      <small v-if="draft.rule.type !== 'INTERVAL'">时区 {{ draft.rule.timezone }}{{ draft.rule.type === 'MONTHLY' ? ' · 当月不存在该日期时跳过' : '' }}</small>
      <footer>
        <el-button @click="back">返回</el-button>
        <el-button type="primary" native-type="submit" :loading="busy">{{ selected ? '保存修改' : '创建任务' }}</el-button>
      </footer>
    </form>
    <template v-else-if="selected">
      <div class="line"><el-button @click="back">返回</el-button><strong>{{ selected.definition.name }}</strong></div>
      <p v-if="!runs.length" class="empty">{{ loading ? '正在加载…' : '暂无执行记录' }}</p>
      <article v-for="run in runs" :key="run.id">
        <div class="line">
          <strong>{{ format(run.startedAt ?? run.scheduledAt) }}</strong>
          <small>{{ run.manual ? '手动' : '定时' }} · {{ labels[run.status] }}</small>
          <el-button v-if="run.messageId && run.finishedAt" link type="primary" @click="openResult(run.id)">查看结果</el-button>
        </div>
        <p v-if="run.errorMessage" class="error">{{ run.errorMessage }}</p>
      </article>
    </template>
    <template v-else>
      <div class="line task-search">
        <input v-model="search" type="search" placeholder="搜索任务" aria-label="搜索任务" />
        <el-button type="primary" @click="edit()">＋ 新建任务</el-button>
      </div>
      <div v-if="!visible.length" class="empty">
        <template v-if="loading">正在加载…</template>
        <template v-else-if="search">没有匹配的任务</template>
        <template v-else>
          <svg class="clock-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" aria-hidden="true">
            <circle cx="12" cy="13" r="8.5"/><path d="M12 8v5l3.5 2M3 6l3-3m12 0 3 3"/>
          </svg>
          <h3>还没有定时任务</h3>
          <p>新建任务，让助手每天早上帮你整理资讯。</p>
        </template>
      </div>
      <article v-for="t in visible" :key="t.id">
        <div class="line">
          <strong>{{ t.definition.name }}</strong>
          <span :class="{active:t.status==='ACTIVE'}">{{ labels[t.status] }}</span>
        </div>
        <p>{{ describe(t.definition.rule) }} · {{ t.definition.groupId ? groupName(t.definition.groupId) : '普通对话' }}</p>
        <small v-if="t.nextRunAt">下次执行 {{ format(t.nextRunAt) }}</small>
        <p v-if="t.pauseReason" class="error">{{ t.pauseReason }}</p>
        <div class="actions">
          <el-button link type="primary" @click="history(t)">执行记录{{ t.unread ? ' (' + t.unread + ')' : '' }}</el-button>
          <small v-if="t.lastStatus">{{ labels[t.lastStatus] }}</small>
          <el-button link :disabled="busy || ['PENDING','RUNNING'].includes(t.lastStatus ?? '')" @click="change('RUN',t)">立即执行</el-button>
          <el-button link v-if="t.status !== 'ENDED'" :disabled="busy" @click="change(t.status === 'ACTIVE' ? 'PAUSE' : 'RESUME',t)">{{ t.status === 'ACTIVE' ? '暂停' : '恢复' }}</el-button>
          <el-button link @click="edit(t)">编辑</el-button>
          <el-button link type="danger" :disabled="busy" @click="change('DELETE',t)">删除</el-button>
        </div>
      </article>
    </template>
  </el-dialog>
  <el-dialog v-if="result" :model-value="true" title="执行结果" width="min(800px, 94vw)"
    align-center append-to-body @closed="result = undefined">
    <div style="max-height: 72dvh; overflow: auto">
      <AssistantMessage :message="result" :can-retry="false"
        @inspect-citation="citation => openCitation(citation, result?.groupId ?? null)" />
    </div>
  </el-dialog>
  <DocumentPreviewModal
    :visible="previewVisible"
    :document="previewDocument"
    @update:visible="(v: boolean) => (previewVisible = v)"
  />
</template>

<style scoped>
:global(.schedule-panel .el-dialog__body) { max-height: 74dvh; overflow: auto; }
.line, .actions, footer, .week { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.actions { margin-top: 10px; gap: 10px; }
.actions .el-button { margin: 0; }
.actions .el-button:first-child { padding-left: 0; }
.actions small { margin-right: auto; }
strong { font-size: 15px; color: var(--text-primary); overflow-wrap: anywhere; flex: 1; }
article { padding: 18px 0; border-bottom: 1px solid var(--border-default); }
article:last-child { border: none; }
article span { font-size: 12px; border-radius: 6px; padding: 3px 8px; background: var(--surface-subtle); }
.active { color: #11745a; background: #e5f6ee; }
p { margin: 7px 0; overflow-wrap: anywhere; }
small, .empty { color: var(--text-muted); font-size: 13px; }
.error { color: #b74532; }
.task-search .el-button { height: 42px; border: none; background: var(--brand-gradient); }
.task-search .el-button:hover { filter: brightness(1.08); }
.empty { padding: 32px 12px; text-align: center; }
.empty h3 { color: var(--text-primary); font-size: 16px; }
.clock-icon {
  width: 54px;
  margin: 0 auto 14px;
  padding: 12px;
  color: var(--brand-primary);
  border-radius: 16px;
  background: var(--surface-accent);
}
form { display: grid; gap: 16px; }
label { display: grid; gap: 7px; flex: 1; min-width: 100px; }
input:not([type=checkbox]), textarea, select {
  padding: 9px; border: 1px solid var(--border-default); border-radius: 8px;
  background: white; font: inherit; color: var(--text-primary); box-sizing: border-box;
  width: 100%; flex: 1; min-width: 0; outline-color: var(--brand-primary);
}
.line > select { min-width: 150px; }
textarea { resize: vertical; }
.week { gap: 6px; }
.week label { min-width: 30px; display: flex; justify-content: center; align-items: center; cursor: pointer; gap: 2px; }
.week input { accent-color: var(--brand-primary); }
footer { justify-content: flex-end; }
@media (max-width: 560px) {
  .actions { gap: 5px; }
  .actions small { flex-basis: 50%; }
  .line label { min-width: 120px; }
}
</style>
