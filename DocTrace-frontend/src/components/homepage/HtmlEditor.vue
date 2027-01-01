<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { defaults, type Homepage } from '@/types/homepage'
import CodeEditor from './CodeEditor.vue'

const page = defineModel<Homepage>({ required: true })
const tab = ref<'html' | 'css'>('html')
const full = ref(false)
const file = ref<HTMLInputElement>()
const formatting = ref(false)
const variables = '{{siteName}}、{{siteLogo}}、{{loginUrl}}、{{copyright}}、{{version}}'

async function format() {
  const key = tab.value
  const source = page.value[key]
  formatting.value = true
  try {
    const [prettier, html, css] = await Promise.all([
      import('prettier/standalone'), import('prettier/plugins/html'), import('prettier/plugins/postcss'),
    ])
    const result = await prettier.format(source, { parser: key, plugins: [html, css] })
    if (page.value[key] === source) page.value[key] = result
  } catch {
    ElMessage.error('格式化失败，请检查代码语法')
  } finally { formatting.value = false }
}
async function upload() {
  const selected = file.value?.files?.[0]
  if (!selected) return
  file.value!.value = ''
  if (selected.size > 1500000) return ElMessage.error('文件过大')
  if (!confirm('导入会替换当前 HTML 和 CSS，是否继续？')) return
  const content = await selected.text()
  if (content.length > 500000) return ElMessage.error('HTML 最多 50 万字符')
  page.value.html = content
  page.value.css = ''
  tab.value = 'html'
}
function download() {
  const content = page.value.html
  const style = '<style>\n' + page.value.css.replace(/<\/style/gi, '<\\/style') + '\n</style>'
  const result = /<\/head>/i.test(content) ? content.replace(/<\/head>/i, () => style + '</head>') : style + '\n' + content
  const link = document.createElement('a')
  link.href = URL.createObjectURL(new Blob([result], { type: 'text/html;charset=utf-8' }))
  link.download = 'homepage.html'
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 1000)
}
function template() {
  if (!confirm('使用内置模板替换当前 HTML 和 CSS？')) return
  const original = defaults()
  page.value.html = original.html
  page.value.css = original.css
}
</script>

<template>
  <div class="source" :class="{ full }" @keydown.esc="full = false">
    <div class="line">
      <el-radio-group v-model="tab" size="small">
        <el-radio-button value="html">HTML</el-radio-button>
        <el-radio-button value="css">CSS</el-radio-button>
      </el-radio-group>
      <div>
        <el-button link type="primary" :loading="formatting" @click="format">格式化</el-button>
        <el-button link type="primary" @click="full = !full">{{ full ? '退出全屏' : '全屏' }}</el-button>
      </div>
    </div>
    <CodeEditor v-for="key in (['html', 'css'] as const)" v-show="tab === key" :key="key" v-model="page[key]" :language="key" />
    <div>
      <input ref="file" hidden type="file" accept=".htm,.html" @change="upload">
      <el-button size="small" @click="file?.click()">导入 HTML</el-button>
      <el-button size="small" @click="download">导出</el-button>
      <el-button size="small" @click="template">内置模板</el-button>
    </div>
    <small>支持 {{ variables }}。版本变量指首页发布版本。脚本、表单和外部样式表不会运行。预览中禁用链接跳转。</small>
  </div>
</template>
<style scoped>
.source { display: flex; flex-direction: column; gap: 12px; min-width: 0; }
.source.full { position: fixed; inset: 0; background: white; padding: 24px; z-index: 1500; }
.source .code { height: 360px; }
.full .code { flex: 1; min-height: 0; }
</style>
