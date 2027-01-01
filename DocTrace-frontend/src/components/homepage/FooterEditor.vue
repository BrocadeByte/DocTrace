<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { item, safeLink, type Homepage, type Item } from '@/types/homepage'

const site = defineModel<Homepage['site']>('site', { required: true })
const items = defineModel<Item[]>('items', { required: true })
const bottom = ref(true)
const source = ref('')
const visible = computed(() => items.value.filter(link => link.bottom === bottom.value))

function insert() {
  items.value.push({ ...item(), bottom: bottom.value, newTab: true })
}
function move(link: Item, offset: number) {
  const neighbor = visible.value[visible.value.indexOf(link) + offset]
  if (!neighbor) return
  const from = items.value.indexOf(link)
  const to = items.value.indexOf(neighbor)
  items.value.splice(from, 1)
  items.value.splice(to, 0, link)
}
function importAnchors() {
  // 只读取模板内的文字与链接属性，绝不挂载粘贴的节点。
  const template = document.createElement('template')
  template.innerHTML = source.value
  const links = Array.from(template.content.querySelectorAll('a'), anchor => {
    const title = anchor.textContent.trim()
    const href = anchor.getAttribute('href')?.trim() ?? ''
    return { ...item(title, '', href), bottom: bottom.value, newTab: anchor.getAttribute('target')?.toLowerCase() === '_blank' }
  })
  if (!links.length || links.some(link => !link.title || !link.href || link.title.length > 128 ||
    link.href.length > 2048 || safeLink(link.href) !== link.href)) {
    ElMessage.error('请粘贴带有文字及有效网址的 a 标签')
    return
  }
  if (items.value.length + links.length > 32) {
    ElMessage.error('页脚合计最多 32 个链接')
    return
  }
  items.value.push(...links)
  source.value = ''
  ElMessage.success('已添加 ' + links.length + ' 个链接')
}
</script>

<template>
  <label>页脚版权<input v-model="site.copyright" maxlength="256"></label>
  <label>备案信息<input v-model="site.filing" maxlength="128" placeholder="填写备案号"></label>
  <label>备案链接（新标签页打开）<input v-model.trim="site.filingUrl" maxlength="2048" placeholder="https://"></label>
  <el-radio-group v-model="bottom">
    <el-radio-button :value="true">底部链接</el-radio-button>
    <el-radio-button :value="false">栏目链接</el-radio-button>
  </el-radio-group>
  <small>{{ bottom ? '显示在版权和备案信息旁边。' : '同名栏目下的链接会自动分组。' }}</small>
  <label>粘贴一个或多个链接标签
    <textarea v-model="source" rows="3" placeholder='&lt;a href="https://example.com" target="_blank"&gt;自定义信息&lt;/a&gt;' />
  </label>
  <div class="line">
    <el-button type="primary" plain :disabled="!source.trim()" @click="importAnchors">导入链接</el-button>
    <el-button :disabled="items.length >= 32" @click="insert">＋ 手动添加</el-button>
  </div>
  <div v-for="(link, index) in visible" :key="index" class="entry fields">
    <div class="line">
      <b>链接 {{ index + 1 }}</b>
      <div>
        <el-button link :disabled="!index" @click="move(link, -1)">上移</el-button>
        <el-button link :disabled="index === visible.length - 1" @click="move(link, 1)">下移</el-button>
        <el-button link type="danger" @click="items.splice(items.indexOf(link), 1)">移除</el-button>
      </div>
    </div>
    <label v-if="!bottom">栏目<input v-model="link.group" maxlength="64"></label>
    <label>链接文字<input v-model="link.title" maxlength="128"></label>
    <label>网址<input v-model.trim="link.href" maxlength="2048" placeholder="https://"></label>
    <label class="line">新标签页打开<el-switch v-model="link.newTab" size="small" /></label>
  </div>
</template>
<style scoped>
.entry { background: var(--surface-subtle); border-radius: 8px; padding: 12px; }
</style>
