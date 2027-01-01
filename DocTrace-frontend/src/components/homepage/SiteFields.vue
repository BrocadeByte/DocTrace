<script setup lang="ts">
import { ElMessage } from 'element-plus'
import type { Homepage } from '@/types/homepage'

const site = defineModel<Homepage['site']>({ required: true })
defineProps<{ mode: Homepage['mode'] }>()
const images = { logo: '网站 Logo', favicon: '浏览器图标', background: '主视觉背景' }

function upload(e: Event, key: keyof typeof images) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  const limit = key === 'background' ? 512 : 256
  if (!['image/png', 'image/jpeg', 'image/gif', 'image/webp'].includes(file.type) || file.size > limit * 1024) {
    ElMessage.error('请使用不超过 ' + limit + ' KB 的 PNG、JPEG、GIF 或 WebP 图片')
    return
  }
  const reader = new FileReader()
  reader.onload = () => { site.value[key] = String(reader.result) }
  reader.onerror = () => ElMessage.error('图片读取失败')
  reader.readAsDataURL(file)
}
</script>

<template>
  <details class="basic">
    <summary>网站基础信息</summary>
    <div class="fields">
      <label>网站名称<input v-model="site.name" maxlength="64"></label>
      <label>浏览器标题<input v-model="site.title" maxlength="128" placeholder="留空使用网站名称和知识工作台"></label>
      <label>网站描述<textarea v-model="site.description" maxlength="512" rows="2" /></label>
      <template v-for="(label, key) in images" :key="key">
        <div v-if="key === 'favicon' || mode === 'VISUAL' || (key === 'logo' && mode === 'HTML')" class="fields asset">
          <div class="line">
            {{ label }}
            <label class="upload">上传图片<input hidden type="file" accept="image/png,image/jpeg,image/webp,image/gif" @change="upload($event, key)"></label>
          </div>
          <div class="line">
            <span v-if="site[key].startsWith('data:')">已上传图片</span>
            <input v-else v-model.trim="site[key]" maxlength="2048" :placeholder="key === 'background' ? '图片网址或 #RRGGBB，留空使用渐变' : '图片网址'">
            <el-button v-if="site[key]" link @click="site[key] = ''">清除</el-button>
          </div>
        </div>
      </template>
      <label v-if="mode === 'VISUAL'" class="line">主题颜色<input v-model="site.primary" type="color"></label>
      <label v-if="mode === 'HTML'">页脚版权<input v-model="site.copyright" maxlength="256"></label>
      <small v-if="mode === 'VISUAL'">在「页脚」模块中编辑版权、备案信息和底部链接。</small>
    </div>
  </details>
</template>
<style scoped>
.basic { border-bottom: 1px solid var(--border-default); padding-bottom: 16px; }
summary { cursor: pointer; font-size: 14px; font-weight: 600; }
.basic > .fields { margin-top: 16px; }
.asset { gap: 6px; }
.upload { color: var(--brand-primary); cursor: pointer; }
</style>
