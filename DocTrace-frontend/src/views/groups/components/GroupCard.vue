<script setup lang="ts">
import { ElMessage } from 'element-plus'

async function copyCode(value: string) {
  try {
    await navigator.clipboard.writeText(value)
    ElMessage.success('已复制组织 ID')
  } catch {
    ElMessage.warning('无法访问剪贴板，请从小组详情中手动复制')
  }
}

defineProps<{
  title: string
  description?: string
  code?: string
  time?: string
  tagText?: string
  tagType?: 'default' | 'accent' | 'success' | 'warning' | 'danger'
}>()

const emit = defineEmits<{
  click: []
}>()
</script>

<template>
  <article
    class="glass-card"
    :class="tagType ? `glass-card-${tagType}` : ''"
    @click="emit('click')"
  >
    <div class="glass-header">
      <span v-if="code" class="group-symbol" aria-hidden="true">
        <svg width="21" height="21" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
          <circle cx="9" cy="8" r="3.5"/><path d="M2 20v-1a5 5 0 0 1 5-5h4a5 5 0 0 1 5 5v1M16 5a3 3 0 0 1 0 6m2 3q4 1 4 6"/>
        </svg>
      </span>
      <h3 class="glass-title">
        <button v-if="code" type="button" @click.stop="emit('click')">{{ title }}</button>
        <template v-else>{{ title }}</template>
      </h3>
      <div v-if="tagText" class="glass-tag">{{ tagText }}</div>
    </div>

    <p v-if="description" class="glass-desc">{{ description }}</p>

    <slot name="meta"></slot>

    <div class="glass-footer" v-if="code || time || $slots.actions">
      <div class="glass-footer-info">
        <button v-if="code" type="button" class="glass-code" aria-label="复制完整组织 ID" :title="'复制组织 ID ' + code" @click.stop="copyCode(code)">
          <span>组织 ID</span>
          <code>{{ code.length > 18 ? code.slice(0, 9) + '…' + code.slice(-5) : code }}</code>
          <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true"><rect x="8" y="8" width="13" height="13" rx="3"/><path d="M4 16q-1 0-1-2V6q0-3 3-3h8q2 0 2 2"/></svg>
        </button>
        <span v-if="time" class="glass-time">{{ time }}</span>
      </div>
      <div class="glass-actions" v-if="$slots.actions">
        <slot name="actions"></slot>
      </div>
    </div>
  </article>
</template>

<style scoped>
.glass-card { display:flex; flex-direction:column; min-width:0; cursor:pointer; background:white; border:1px solid var(--border-default); padding:20px; border-radius:var(--radius-lg); box-shadow:var(--shadow-xs); transition:border-color .16s,box-shadow .16s; }
.glass-card:hover { border-color:#bac2f4; box-shadow:0 5px 16px #314ca010; }
.glass-card-accent .glass-tag { color:var(--brand-primary-dark); background:var(--surface-accent); border-color:transparent; }
.glass-card-success .glass-tag { color:#087c71; background:#e6faf4; }
.glass-card-warning .glass-tag { color:#a86412; background:#fff5e7; }
.glass-card-danger .glass-tag { color:#b42343; background:#fff1f3; }
.group-symbol {
  flex: none;
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  color: #345ee5;
  background: linear-gradient(120deg, #e4efff, #edecff);
  border-radius: 12px;
}
.glass-title button { font:inherit; color:inherit; text-align:left; background:none; overflow-wrap:anywhere; }
.glass-code { background:var(--surface-subtle); display:flex; align-items:center; gap:7px; border-radius:7px; padding:7px 9px; white-space:nowrap; max-width:100%; }
.glass-code:hover { background:var(--surface-accent); color:var(--brand-primary); }
.glass-code code { overflow:hidden; text-overflow:ellipsis; }
.glass-code svg { flex:none; }
.glass-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}

.glass-title {
  flex: 1;
  min-width: 0;
  font-size: 1rem;
  font-weight: 700;
  margin: 0;
  color: var(--text-primary);
  line-height: 1.4;
  word-break: break-word;
}

.glass-tag {
  flex-shrink: 0;
  display: inline-block;
  padding: 3px 10px;
  background: rgba(139, 92, 246, 0.1);
  border: 1px solid rgba(139, 92, 246, 0.2);
  border-radius: 20px;
  font-size: 0.75rem;
  font-weight: 600;
  color: #8b5cf6;
}

.glass-desc {
  font-size: 0.9rem;
  color: var(--text-secondary);
  line-height: 1.7;
  margin: 0 0 16px 0;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  flex: 1;
}

.glass-footer {
  flex-wrap:wrap;
  gap:12px;
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  margin-top: auto;
  padding-top: 14px;
  border-top: 1px solid var(--border-default);
}

.glass-footer-info {
  min-width:0;
  max-width:100%;
  display: flex;
  flex: 1 1 100%;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.glass-code { color: var(--text-secondary); }
.glass-code code { font-size: 12px; }
.glass-time {
  font-size: 0.8rem;
  color: var(--text-muted);
}

.glass-actions {
  display: flex;
  gap: 8px;
}
</style>
