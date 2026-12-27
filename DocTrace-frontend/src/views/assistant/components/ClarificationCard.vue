<script setup lang="ts">
import { computed, ref } from 'vue'
import { describe } from '@/api/schedule'
import { useAppStore } from '@/stores/app'
import GroupSelect from './GroupSelect.vue'
import type { AssistantClarification, ConfirmationChoice } from '@/types/assistant'

const props = defineProps<{ card: AssistantClarification; busy: boolean }>()
const emit = defineEmits<{ resolve: [choice: ConfirmationChoice] }>()
const app = useAppStore()
const definition = computed(() => props.card.schedule?.definition)
const selected = ref<number | null>(null)
const picked = ref<number[]>([])
const custom = ref('')
const mode = ref<'SELECT' | 'ORIGINAL' | 'EDIT'>(props.card.prompt.options.length ? 'SELECT' : 'EDIT')
const ready = computed(() => mode.value === 'EDIT'
  ? !!custom.value.trim() : mode.value === 'ORIGINAL' || picked.value.length > 0)

function toggle(index: number) {
  if (!props.card.prompt.allowMultiple || mode.value !== 'SELECT') picked.value = [index]
  else if (picked.value.includes(index)) picked.value = picked.value.filter(i => i !== index)
  else picked.value.push(index)
  mode.value = 'SELECT'
}

function submit() {
  if (!ready.value || props.busy) return
  if (mode.value === 'EDIT') emit('resolve', { action: 'EDIT', customAnswer: custom.value.trim() })
  else if (mode.value === 'SELECT') emit('resolve', { action: 'SELECT', optionIndexes: picked.value })
  else emit('resolve', { action: 'ORIGINAL' })
}
</script>

<template>
  <div v-if="card.status !== 'WAITING_CONFIRMATION'" class="resolved">
    {{ card.prompt.question }}
    <span>{{ card.status === 'CANCELLED' ? '已取消' : '已确认' }}</span>
  </div>
  <form v-else-if="definition" @submit.prevent="emit('resolve', { action: 'SELECT', scheduleGroupId: selected })">
    <fieldset :disabled="busy">
      <legend>{{ card.prompt.question }}</legend>
      <section class="proposal">
        <strong>{{ definition.name }}</strong>
        <div>{{ describe(definition.rule) }} · {{ definition.rule.timezone }}</div>
        <div v-if="definition.toolMode === 'CHAT'">普通对话</div>
        <div v-else-if="definition.groupId">知识库 · {{ app.visibleGroups.find(g => g.groupId === definition?.groupId)?.groupName ?? '小组 #' + definition.groupId }}</div>
        <template v-else>
          请选择本次任务使用的知识库
          <GroupSelect v-model="selected" :groups="app.visibleGroups" required />
        </template>
        <p>{{ definition.prompt }}</p>
      </section>
      <footer>
        <button type="button" @click="emit('resolve', { action: 'CANCEL' })">取消</button>
        <button type="submit" :disabled="definition.toolMode === 'KB_SEARCH' && !definition.groupId && !selected">
          {{ busy ? '处理中…' : '确认' }}
        </button>
      </footer>
    </fieldset>
  </form>
  <form v-else @submit.prevent="submit">
    <fieldset :disabled="busy">
      <legend>{{ card.prompt.question }}</legend>
      <p v-if="card.prompt.description">{{ card.prompt.description }}</p>
      <small v-if="card.prompt.allowMultiple && card.prompt.options.length">可选择多项</small>
      <label v-for="(option, index) in card.prompt.options" :key="index">
        <input :type="card.prompt.allowMultiple ? 'checkbox' : 'radio'" name="option"
          :checked="mode === 'SELECT' && picked.includes(index)" @change="toggle(index)" />
        {{ option }}
      </label>
      <label>
        <input v-model="mode" type="radio" name="option" value="ORIGINAL" />
        保留原问题
      </label>
      <label>
        <input v-model="mode" type="radio" name="option" value="EDIT" />
        自己补充
      </label>
      <textarea v-if="mode === 'EDIT'" v-model="custom" rows="2" maxlength="4000"
        aria-label="补充内容" placeholder="请输入补充信息或修改后的问题" />
      <footer>
        <button type="button" @click="emit('resolve', { action: 'CANCEL' })">取消</button>
        <button type="submit" :disabled="!ready">{{ busy ? '处理中…' : '确认并继续' }}</button>
      </footer>
    </fieldset>
  </form>
</template>

<style scoped>
.proposal { padding: 12px; margin-top: 12px; border-radius: 10px; background: var(--surface-subtle); overflow-wrap: anywhere; line-height: 1.8; font-size: 14px; }
.proposal p { white-space: pre-wrap; max-height: 200px; overflow: auto; }
.proposal select { width: 100%; padding: 8px; border: 1px solid var(--border-default); border-radius: 8px; }
/* 确认表单沿用回答气泡，窄屏时随消息列收缩。 */
form { width: 460px; max-width: 100%; }
textarea:focus { outline:none; border-color:var(--brand-primary); box-shadow:0 0 0 3px var(--surface-accent); }
label:hover { border-color: #a9b0ed; }
fieldset { padding: 0; margin: 0; border: none; min-width: 0; }
legend, .resolved { max-width: 100%; color: var(--text-primary); font-weight: 600; overflow-wrap: anywhere; }
p, small, .resolved span { color: var(--text-muted); font-size: 13px; font-weight: normal; }
.resolved span { margin-left: 12px; }
label, textarea { display: flex; gap: 10px; align-items: center; padding: 10px 12px; border: 1px solid var(--border-subtle); border-radius: 8px; font-size: 14px; margin-top: 8px; cursor: pointer; overflow-wrap: anywhere; }
label:has(:checked) { background: var(--surface-accent); color: var(--brand-primary-dark); border-color: var(--brand-primary); }
input { accent-color: var(--brand-primary); flex-shrink: 0; }
textarea { width: 100%; resize: vertical; box-sizing: border-box; cursor: text; font-family: inherit; }
footer { margin-top: 16px; display: flex; justify-content: flex-end; gap: 8px; flex-wrap: wrap; }
button { border: none; background: transparent; border-radius: 8px; padding: 9px 14px; cursor: pointer; color: var(--text-muted); }
button[type=submit] { background: var(--brand-primary); color: white; }
button:disabled { opacity: .55; cursor: default; }
</style>
