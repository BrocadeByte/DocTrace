<script setup lang="ts">
import { ref, onBeforeUnmount, nextTick, watch, computed, reactive } from 'vue'
import { uploadDocument } from '@/api/document'
import { extractApiError } from '@/api/http'
import { useChunkedUpload } from '../composables/useChunkedUpload'

const props = defineProps<{
  visible: boolean
  groupId: number | null
  groupLabel: string
}>()

const emit = defineEmits<{
  'update:visible': [val: boolean]
  uploaded: []
}>()

const file = ref<File | null>(null)
const progress = ref(0)
const loading = ref(false)
const errorMsg = ref('')
const success = ref(false)
const fileInputRef = ref<HTMLInputElement | null>(null)
const dragging = ref(false)

const allowedExts = ['.txt', '.md', '.pdf', '.docx']
const MAX_FILE_SIZE = 256 * 1024 * 1024
const CHUNKED_THRESHOLD = 10 * 1024 * 1024

const chunked = reactive(useChunkedUpload())

const isUploading = computed(() => loading.value || chunked.isUploading)
const displayProgress = computed(() => success.value ? 100 : chunked.isUploading ? chunked.progress : progress.value)
onBeforeUnmount(chunked.cancel)
const displayError = computed(() => errorMsg.value || chunked.error)
const isChunkedActive = computed(() => chunked.isUploading)

function resetState() {
  file.value = null
  progress.value = 0
  loading.value = false
  errorMsg.value = ''
  success.value = false
  dragging.value = false
  chunked.reset()
}

watch(
  () => props.visible,
  (val) => {
    if (val) {
      resetState()
      nextTick(() => fileInputRef.value?.click())
    }
  },
)

function validateFile(f: File): string | null {
  const ext = '.' + f.name.split('.').pop()?.toLowerCase()
  if (!allowedExts.includes(ext)) {
    return `不支持的文件类型（支持: ${allowedExts.join(', ')}）`
  }
  if (!f.size) return '上传文件不能为空'
  if (f.size > MAX_FILE_SIZE) {
    return `文件大小不能超过 ${formatSize(MAX_FILE_SIZE)}`
  }
  return null
}

function onFilePicked(e: Event) {
  const input = e.target as HTMLInputElement
  if (isUploading.value) return
  const f = input.files?.[0]
  input.value = ''
  if (!f) return
  chunked.reset()
  const err = validateFile(f)
  if (err) {
    errorMsg.value = err
    file.value = null
    return
  }
  errorMsg.value = ''
  file.value = f
}

function onDrop(e: DragEvent) {
  e.preventDefault()
  dragging.value = false
  if (isUploading.value) return
  const f = e.dataTransfer?.files?.[0]
  if (!f) return
  chunked.reset()
  const err = validateFile(f)
  if (err) {
    errorMsg.value = err
    file.value = null
    return
  }
  errorMsg.value = ''
  file.value = f
}

function onDragOver(e: DragEvent) {
  e.preventDefault()
  dragging.value = true
}

function onDragLeave() {
  dragging.value = false
}

async function handleUpload() {
  if (isUploading.value || !file.value || props.groupId === null) return

  loading.value = true
  errorMsg.value = ''
  progress.value = 0
  try {
    if (file.value.size > CHUNKED_THRESHOLD) {
      await chunked.uploadFile(file.value, props.groupId)
    } else {
      await uploadDocument({
        groupId: props.groupId,
        file: file.value,
        onProgress: (loaded, total) => {
          if (total) {
            progress.value = Math.round((loaded / total) * 100)
          }
        },
      })
    }
    success.value = true
    file.value = null
    setTimeout(() => {
      emit('uploaded')
      emit('update:visible', false)
    }, 800)
  } catch (err) {
    if (!chunked.error && !chunked.paused) {
      errorMsg.value = extractApiError(err, '上传文件失败')
    }
  } finally {
    loading.value = false
  }
}

function close() {
  if (isUploading.value) return
  emit('update:visible', false)
}

function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    :close-on-click-modal="false"
    :close-on-press-escape="!isUploading"
    :show-close="!isUploading"
    width="460px"
    align-center append-to-body
    @update:model-value="(val: boolean) => { if (!val) close() }"
  >
    <template #header="{ titleId }">
      <div class="upload-dialog__header">
        <h2 :id="titleId" class="upload-dialog__title">添加新文档</h2>
      </div>
    </template>

    <div class="upload-dialog">
      <p class="upload-dialog__group">
        目标群组：<strong>{{ groupLabel }}</strong>
      </p>

      <!-- Drop zone -->
      <div
        v-if="!success"
        class="upload-dialog__zone"
        role="button" :tabindex="isUploading ? -1 : 0"
        @keydown.enter.prevent="!isUploading && fileInputRef?.click()"
        @keydown.space.prevent="!isUploading && fileInputRef?.click()"
        :class="{ 'is-dragging': dragging, 'is-filled': !!file }"
        @click="!isUploading && fileInputRef?.click()"
        @drop="onDrop"
        @dragover="onDragOver"
        @dragleave="onDragLeave"
      >
        <template v-if="!file">
          <div class="upload-dialog__zone-icon">
            <svg width="32" height="32" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
              <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
              <polyline points="17 8 12 3 7 8" />
              <line x1="12" y1="3" x2="12" y2="15" />
            </svg>
          </div>
          <p class="upload-dialog__zone-text">
            <strong>点击选择文件</strong>
            <span>或将文件拖拽到此处</span>
          </p>
          <p class="upload-dialog__zone-hint">支持 TXT · MD · PDF · DOCX，最大 256 MB</p>
        </template>
        <template v-else>
          <div class="upload-dialog__file-icon">
            <svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
              <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z" />
              <polyline points="14 2 14 8 20 8" />
            </svg>
          </div>
          <p class="upload-dialog__file-name">{{ file.name }}</p>
          <p class="upload-dialog__file-size">{{ formatSize(file.size) }}</p>
          <span v-if="!isUploading" class="upload-dialog__file-change">更换文件</span>
        </template>
      </div>

      <input
        ref="fileInputRef"
        type="file"
        accept=".txt,.md,.pdf,.docx"
        class="upload-dialog__file-input"
        :disabled="isUploading"
        @change="onFilePicked"
      />

      <!-- Progress -->
      <div v-if="isUploading || success" class="upload-dialog__progress">
        <div v-if="isChunkedActive && chunked.stage" class="upload-dialog__stage">
          <span v-if="chunked.stage === 'hashing'">正在计算文件指纹…</span>
          <span v-else-if="chunked.stage === 'init'">正在初始化上传...</span>
          <span v-else-if="chunked.stage === 'uploading'">
            已确认 {{ chunked.chunkProgress.uploaded }}/{{ chunked.chunkProgress.total }} 片
            <span v-if="chunked.chunkProgress.resumed"> · 复用 {{ chunked.chunkProgress.resumed }} 片</span>
          </span>
          <span v-else-if="chunked.stage === 'completing'">正在合并并校验文件…</span>
          <span v-if="chunked.retrying"> · 已重试 {{ chunked.retrying }} 次</span>
        </div>
        <div v-if="chunked.stage !== 'init'" class="upload-dialog__progress-row">
          <div class="upload-dialog__progress-track">
            <div
              class="upload-dialog__progress-fill"
              :class="{ 'is-done': success }"
              :style="{ width: displayProgress + '%' }"
            />
          </div>
          <span class="upload-dialog__progress-text">
            <template v-if="success">上传成功</template>
            <template v-else>{{ chunked.stage === 'uploading' ? '已发送 ' : '' }}{{ displayProgress }}%</template>
          </span>
        </div>
      </div>

      <p v-if="chunked.paused" class="upload-dialog__stage" role="status">
        已暂停。上传会话从创建起保留 24 小时，重新选择同一文件也可续传。
      </p>

      <div v-if="displayError" class="upload-dialog__error" role="alert">
        <div class="upload-dialog__error-icon">
          <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
            <circle cx="12" cy="12" r="10" />
            <line x1="12" y1="8" x2="12" y2="12" />
            <line x1="12" y1="16" x2="12.01" y2="16" />
          </svg>
        </div>
        <span class="upload-dialog__error-text">{{ displayError }}</span>
      </div>

    </div>
    <template #footer>
      <el-button v-if="chunked.stage === 'hashing' || chunked.stage === 'uploading'" @click="chunked.cancel()">
        暂停上传
      </el-button>
      <el-button v-if="!isChunkedActive || success" :disabled="isUploading" @click="close">
        {{ success ? '关闭' : '取消' }}
      </el-button>
      <el-button v-if="!success" type="primary" :disabled="!file || isUploading" :loading="isUploading" @click="handleUpload">
        {{ isUploading ? '上传中…' : chunked.paused ? '继续上传' : displayError ? '重试' : '开始上传' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.upload-dialog__header {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.upload-dialog__eyebrow {
  font-family: 'Poppins', sans-serif;
  font-size: 0.7rem;
  font-weight: 600;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--brand-primary);
}

.upload-dialog__title {
  margin: 0;
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-size: 1.2rem;
  font-weight: 700;
  color: var(--text-primary);
}

.upload-dialog {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.upload-dialog__group {
  margin: 0;
  font-size: 0.85rem;
  color: var(--text-secondary);
}

.upload-dialog__group strong {
  color: var(--text-primary);
  font-weight: 600;
}

/* Drop zone */
.upload-dialog__zone {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 36px 20px;
  border: 2px dashed var(--border-default);
  border-radius: var(--radius-md);
  background: var(--surface-subtle);
  cursor: pointer;
  color: var(--text-muted);
  transition: all 0.2s ease;
}

.upload-dialog__zone:hover,
.upload-dialog__zone.is-dragging {
  border-color: var(--brand-primary);
  background: rgba(74, 144, 217, 0.04);
  color: var(--brand-primary);
}

.upload-dialog__zone.is-filled {
  border-style: solid;
  border-color: var(--brand-primary);
  background: rgba(74, 144, 217, 0.04);
  color: var(--text-primary);
}

.upload-dialog__zone-icon,
.upload-dialog__file-icon {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 56px;
  height: 56px;
  border-radius: 50%;
  background: rgba(74, 144, 217, 0.1);
  color: var(--brand-primary);
}

.upload-dialog__zone-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  align-items: center;
  margin: 0;
  font-size: 0.9rem;
  color: var(--text-primary);
  text-align: center;
}

.upload-dialog__zone-text strong {
  font-weight: 600;
  color: var(--brand-primary);
}

.upload-dialog__zone-text span {
  color: var(--text-muted);
  font-size: 0.82rem;
}

.upload-dialog__zone-hint {
  margin: 0;
  font-size: 0.75rem;
  color: var(--text-muted);
  letter-spacing: 0.02em;
}

.upload-dialog__file-name {
  margin: 4px 0 0;
  font-size: 0.95rem;
  font-weight: 600;
  color: var(--text-primary);
  word-break: break-all;
  text-align: center;
  max-width: 340px;
}

.upload-dialog__file-size {
  margin: 0;
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.78rem;
  color: var(--text-muted);
}

.upload-dialog__file-change {
  margin-top: 6px;
  padding: 4px 14px;
  font-family: inherit;
  font-size: 0.78rem;
  font-weight: 600;
  color: var(--brand-primary);
  background: #fff;
  border: 1px solid rgba(74, 144, 217, 0.3);
  border-radius: 100px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.upload-dialog__file-change:hover {
  background: var(--surface-accent);
  border-color: var(--brand-primary);
}

.upload-dialog__file-input {
  display: none;
}

/* Progress */
.upload-dialog__progress {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.upload-dialog__stage {
  font-size: 0.8rem;
  color: var(--brand-primary);
  font-weight: 600;
  text-align: center;
  padding: 4px 0;
}

.upload-dialog__progress-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

.upload-dialog__progress-track {
  flex: 1;
  height: 6px;
  background: var(--surface-muted);
  border-radius: 3px;
  overflow: hidden;
}

.upload-dialog__progress-fill {
  height: 100%;
  background: linear-gradient(90deg, var(--brand-primary), var(--brand-accent));
  border-radius: 3px;
  transition: width 0.3s ease;
}

.upload-dialog__progress-fill.is-done {
  background: var(--el-color-success);
}

.upload-dialog__progress-text {
  font-family: 'JetBrains Mono', monospace;
  font-size: 0.82rem;
  font-weight: 600;
  color: var(--text-secondary);
  min-width: 60px;
  text-align: right;
}

/* Error with retry */
.upload-dialog__error {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  background: rgba(239, 68, 68, 0.06);
  border: 1px solid rgba(239, 68, 68, 0.15);
  border-radius: var(--radius-sm);
}

.upload-dialog__error-icon {
  display: flex;
  color: #dc2626;
  flex-shrink: 0;
}

.upload-dialog__error-text {
  flex: 1;
  font-size: 0.82rem;
  color: #b91c1c;
  line-height: 1.4;
}

</style>
