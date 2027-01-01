<script setup lang="ts">
import { ref } from 'vue'
import { labels, item, section, type Section, type SectionType, type Homepage } from '@/types/homepage'
import FooterEditor from './FooterEditor.vue'

const sections = defineModel<Section[]>({ required: true })
const site = defineModel<Homepage['site']>('site', { required: true })
const emit = defineEmits<{ focusSection: [id: string] }>()
const selected = ref('')
const dragging = ref(-1)
const over = ref(-1)
const addType = ref<SectionType>('notice')

function select(id: string) {
  selected.value = selected.value === id ? '' : id
  if (selected.value) emit('focusSection', id)
}
function insert(type: SectionType, source?: Section) {
  const copy: Section = source ? JSON.parse(JSON.stringify(source)) : section(type)
  let n = 1
  copy.id = type
  while (sections.value.some(s => s.id === copy.id)) copy.id = type + '-' + ++n
  const footer = sections.value.findIndex(s => s.type === 'footer')
  const index = source ? sections.value.indexOf(source) + 1 : type === 'nav' ? 0 : footer < 0 ? sections.value.length : footer
  sections.value.splice(index, 0, copy)
  select(copy.id)
}
function move(from: number, to: number) {
  if (from < 0 || to < 0 || from === to || to >= sections.value.length) return
  const moved = sections.value.splice(from, 1)[0]!
  sections.value.splice(to, 0, moved)
  emit('focusSection', moved.id)
}
function remove(index: number) {
  if (confirm('确定移除此模块？发布后才会影响线上首页。')) {
    selected.value = ''
    sections.value.splice(index, 1)
  }
}
</script>

<template>
  <div class="modules">
    <p class="help">拖动左侧手柄排序，点击模块名称编辑内容。</p>
    <div v-for="(s, i) in sections" :key="s.id" class="module" :class="{ over: i === over, selected: selected === s.id }"
      @dragover.prevent="over = i" @drop.prevent="move(dragging, i); over = -1">
      <div class="module-bar">
        <span draggable="true" class="handle" title="拖动排序" @dragstart="dragging = i; $event.dataTransfer?.setData('text/plain', s.id)"
          @dragend="dragging = over = -1">⠿</span>
        <button class="module-title" :aria-expanded="selected === s.id" @click="select(s.id)">{{ labels[s.type] }}</button>
        <button title="上移" :disabled="i === 0" @click="move(i, i - 1)">↑</button>
        <button title="下移" :disabled="i === sections.length - 1" @click="move(i, i + 1)">↓</button>
        <el-switch v-model="s.enabled" size="small" :aria-label="labels[s.type] + '可见'" />
      </div>
      <div v-if="selected === s.id" class="fields">
        <small>页面锚点 #{{ s.id }}</small>
        <label v-if="['hero','features','workflow','cases'].includes(s.type)">标签<input v-model="s.tag" maxlength="80"></label>
        <label v-if="!['nav','footer'].includes(s.type)">标题<input v-model="s.title" maxlength="256"></label>
        <label v-if="['hero','cta'].includes(s.type)">标题第二行<input v-model="s.accent" maxlength="256"></label>
        <label v-if="s.type === 'text'">图片网址<input v-model.trim="s.accent" maxlength="256" placeholder="https://"></label>
        <label v-if="s.type !== 'nav'">描述<textarea v-model="s.description" maxlength="5000" rows="3" /></label>
        <div v-if="['nav','hero','cta'].includes(s.type)" class="pair">
          <label>左侧按钮<input v-model="s.primary" maxlength="80"></label>
          <label>右侧按钮<input v-model="s.secondary" maxlength="80"></label>
        </div>
        <FooterEditor v-if="s.type === 'footer'" v-model:site="site" v-model:items="s.items" />
        <template v-else-if="!['cta','notice','text'].includes(s.type)">
          <div v-for="(entry, j) in s.items" :key="j" class="entry fields">
            <div class="line"><b>第 {{ j + 1 }} 项</b><button @click="s.items.splice(j, 1)">移除</button></div>
            <label>名称<input v-model="entry.title" maxlength="128"></label>
            <label v-if="s.type === 'nav'">链接<input v-model.trim="entry.href" maxlength="2048" placeholder="#features、/login 或 https://"></label>
            <label v-else>说明<textarea v-model="entry.desc" rows="2" maxlength="1024" /></label>
          </div>
          <el-button :disabled="s.items.length >= 32" @click="s.items.push(item())">＋ 添加条目</el-button>
        </template>
        <div class="line">
          <el-button text type="primary" :disabled="sections.length >= 32 || ['nav','footer'].includes(s.type)" @click="insert(s.type, s)">复制模块</el-button>
          <el-button text type="danger" @click="remove(i)">删除模块</el-button>
        </div>
      </div>
    </div>
    <div class="line append">
      <select v-model="addType" aria-label="模块类型">
        <option v-for="(label, type) in labels" :key="type" :value="type">{{ label }}</option>
      </select>
      <el-button :disabled="sections.length >= 32 || (['nav','footer'].includes(addType) && sections.some(s => s.type === addType))" @click="insert(addType)">＋ 添加模块</el-button>
    </div>
  </div>
</template>

<style scoped>
.module { border: 1px solid var(--border-default); border-radius: 10px; margin-top: 8px; }
.module.over, .selected { border-color: var(--brand-primary-light); }
.module-bar { display: flex; align-items: center; padding: 6px 12px; gap: 4px; }
.module-bar button, .entry button { color: var(--text-secondary); background: none; padding: 5px; font-size: 14px; }
.module-bar button:hover, .selected .module-title { color: var(--brand-primary); }
.module-bar button:disabled { opacity:.3; }
.module-title { flex: 1; text-align: left; font-weight: 600; }
.handle { cursor: grab; font-size: 19px; color: var(--text-muted); user-select: none; }
.fields { padding: 12px; border-top: 1px solid var(--border-subtle); }
.entry { background: var(--surface-subtle); border-radius: 8px; }
.append { margin-top: 16px; }
</style>
