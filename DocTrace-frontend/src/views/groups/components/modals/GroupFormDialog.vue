<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'

const props = defineProps<{ kind: 'join' | 'create'; loading: boolean }>()
const visible = defineModel<boolean>('visible', { required: true })
const error = defineModel<string>('error', { required: true })
const emit = defineEmits<{ submit: [value: string, description: string] }>()
const joining = computed(() => props.kind === 'join')
const title = computed(() => joining.value ? '加入小组' : '创建小组')
const field = ref<HTMLInputElement>()
const value = ref('')
const description = ref('')

watch(visible, (open) => {
  if (open) {
    value.value = ''
    description.value = ''
    error.value = ''
  }
})
watch(error, async (message) => {
  if (!message) return
  await nextTick()
  field.value?.focus()
})

function submit() {
  if (props.loading) return
  if (!value.value.trim()) {
    error.value = joining.value ? '请输入组织 ID' : '请输入小组名称'
    return
  }
  emit('submit', value.value.trim(), description.value.trim())
}
</script>

<template>
  <el-dialog
    v-model="visible" class="group-form" width="452px" align-center append-to-body
    :title="title" :show-close="!loading" :close-on-click-modal="false"
    :close-on-press-escape="!loading" @opened="field?.focus()"
  >
    <template #header="{ titleId }">
      <div class="dialog-heading">
        <span class="dialog-symbol">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true">
            <circle cx="9" cy="8" r="3.5" /><path d="M2.5 20v-1a6.5 5 0 0 1 13 0v1M19 8v6m-3-3h6"/>
          </svg>
        </span>
        <h2 :id="titleId">{{ title }}</h2>
      </div>
    </template>

    <form :id="'form-' + kind" @submit.prevent="submit" @input="error = ''">
      <label :for="kind">{{ joining ? '组织 ID' : '小组名称' }}</label>
      <input
        :id="kind" ref="field" v-model="value" :maxlength="joining ? 80 : 128"
        :placeholder="joining ? '输入小组管理员提供的组织 ID' : '例如，产品设计组'"
        :disabled="loading" autocomplete="off" :aria-invalid="!!error"
        :aria-describedby="error ? kind + '-error' : joining ? 'join-hint' : undefined"
      />
      <p v-if="error" :id="kind + '-error'" class="field-error" role="alert">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
          <circle cx="12" cy="12" r="9" /><path d="M12 7v6m0 2v2"/>
        </svg>
        {{ /组织\s*ID\s*不存在/i.test(error) ? '组织 ID 不存在，请核对后重新输入。' : error }}
      </p>
      <p v-else-if="joining" id="join-hint">管理员批准后，你可以在「我加入的组」中找到它。</p>
      <template v-if="!joining">
        <label for="group-description">小组描述 <small>选填</small></label>
        <textarea id="group-description" v-model="description" :disabled="loading" maxlength="512" rows="3" placeholder="简要说明小组用途或协作范围" />
      </template>
    </form>
    <template #footer>
      <el-button :disabled="loading" @click="visible = false">取消</el-button>
      <el-button type="primary" native-type="submit" :form="'form-' + kind" :loading="loading">
        {{ joining ? '提交申请' : '创建小组' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-heading { display: flex; align-items: center; gap: 12px; }
.dialog-symbol { display: grid; place-items: center; width: 40px; height: 40px; border-radius: 12px; color: var(--brand-primary); background: var(--surface-accent); }
h2 { font-size: 18px; color: var(--text-primary); }
label { display: block; font-weight: 600; font-size: 14px; margin-bottom: 8px; color: var(--text-primary); }
small { margin-left: 6px; font-weight: 400; color: var(--text-muted); }
input, textarea { display: block; width: 100%; border: 1px solid #cfd6e2; border-radius: 10px; padding: 11px 13px; font: inherit; font-size: 14px; color: var(--text-primary); outline: 0; resize: vertical; transition: box-shadow .16s, border-color .16s; }
input::placeholder, textarea::placeholder { color: #8590a4; }
input:focus, textarea:focus { border-color: var(--brand-primary); box-shadow: 0 0 0 3px var(--surface-accent); }
input[aria-invalid="true"] { border-color: #df475c; box-shadow: 0 0 0 3px #fff0f2; }
p { margin: 9px 0 0; font-size: 13px; line-height: 1.55; color: var(--text-muted); }
.field-error { display: flex; gap: 6px; color: #bd2641; align-items: flex-start; overflow-wrap: anywhere; }
.field-error svg { margin-top: 2px; flex: none; }
label:not(:first-child) { margin-top: 20px; }
</style>
