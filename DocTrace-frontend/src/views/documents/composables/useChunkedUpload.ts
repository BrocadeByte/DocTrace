import { ref } from 'vue'
import { isAxiosError } from 'axios'
import { completeDocumentUpload, initDocumentUpload, uploadDocumentChunk } from '@/api/document'
import { extractApiError } from '@/api/http'
import type { HashResult } from './uploadHash.worker'

const CHUNK_SIZE = 8 * 1024 * 1024
const CONCURRENCY = 3

async function hashFile(
  file: File,
  chunkSize: number,
  signal: AbortSignal,
  report: (percent: number) => void,
) {
  signal.throwIfAborted()
  const worker = new Worker(new URL('./uploadHash.worker.ts', import.meta.url), { type: 'module' })
  let abort: () => void
  return new Promise<HashResult>((resolve, reject) => {
    abort = () => reject(signal.reason)
    signal.addEventListener('abort', abort)
    worker.onmessage = ({
      data,
    }: MessageEvent<HashResult | { percent: number } | { error: string }>) => {
      if ('percent' in data) report(data.percent)
      else if ('error' in data) reject(new Error(data.error))
      else resolve(data)
    }
    worker.onerror = () => reject(new Error('无法计算文件指纹'))
    worker.postMessage({ file, chunkSize })
  }).finally(() => {
    signal.removeEventListener('abort', abort)
    worker.terminate()
  })
}

function waitForRetry(ms: number, signal: AbortSignal) {
  return new Promise<void>((resolve, reject) => {
    const abort = () => {
      clearTimeout(timer)
      reject(signal.reason)
    }
    const timer = setTimeout(() => {
      signal.removeEventListener('abort', abort)
      resolve()
    }, ms)
    signal.addEventListener('abort', abort, { once: true })
  })
}

// 仅对幂等请求重试。权限、参数、哈希等业务错误直接显示。
async function retryTransient<T>(
  send: () => Promise<T>,
  signal: AbortSignal,
  onRetry: () => void,
): Promise<T> {
  for (let attempt = 0; ; attempt++) {
    signal.throwIfAborted()
    try {
      return await send()
    } catch (cause) {
      if (signal.aborted || attempt >= 2 || !isAxiosError(cause)) throw cause
      const status = cause.response?.status
      if (status != null && status !== 408 && status !== 429 && status < 500) throw cause
      onRetry()
      await waitForRetry(600 * 2 ** attempt, signal)
    }
  }
}

export function useChunkedUpload() {
  const isUploading = ref(false)
  const error = ref('')
  const progress = ref(0)
  const stage = ref<'hashing' | 'init' | 'uploading' | 'completing' | ''>('')
  const paused = ref(false)
  const retrying = ref(0)
  const chunkProgress = ref({ uploaded: 0, total: 0, resumed: 0 })
  let controller: AbortController | undefined
  // 只复用本次选择的 File 对象，重新选择文件时重新计算。
  const fingerprints = new WeakMap<File, HashResult>()

  function reset() {
    error.value = ''
    progress.value = 0
    paused.value = false
    retrying.value = 0
    chunkProgress.value = { uploaded: 0, total: 0, resumed: 0 }
  }

  async function uploadFile(file: File, groupId: number) {
    if (isUploading.value) throw new Error('已有上传任务正在进行')
    reset()
    const task = new AbortController()
    controller = task
    const { signal } = task
    isUploading.value = true
    const report = (percent: number) => {
      progress.value = percent
    }
    const onRetry = () => {
      retrying.value++
    }
    try {
      stage.value = 'hashing'
      let hashes = fingerprints.get(file)
      if (!hashes) {
        hashes = await hashFile(file, CHUNK_SIZE, signal, report)
        fingerprints.set(file, hashes)
      }
      const sessionFileHash = hashes.fileHash
      stage.value = 'init'
      progress.value = 0
      const session = await initDocumentUpload(
        {
          groupId,
          fileHash: sessionFileHash,
          fileName: file.name,
          fileSize: file.size,
          contentType: file.type || 'application/octet-stream',
          chunkSize: CHUNK_SIZE,
          chunkCount: Math.ceil(file.size / CHUNK_SIZE),
        },
        signal,
      )
      if (session.instantUpload && session.documentId != null) {
        progress.value = 100
        return session.documentId
      }
      const { uploadId, chunkSize, chunkCount } = session
      if (
        !uploadId ||
        !chunkSize ||
        !chunkCount ||
        chunkSize < 5 * 1024 * 1024 ||
        chunkSize > 10 * 1024 * 1024 ||
        chunkCount !== Math.ceil(file.size / chunkSize)
      ) {
        throw new Error('服务端返回的上传会话参数无效')
      }
      const saved = new Set(session.uploadedChunks)
      if ([...saved].some((i) => !Number.isInteger(i) || i < 0 || i >= chunkCount)) {
        throw new Error('服务端返回的分片序号无效')
      }
      if (chunkSize !== CHUNK_SIZE && saved.size < chunkCount) {
        stage.value = 'hashing'
        hashes = await hashFile(file, chunkSize, signal, report)
        if (hashes.fileHash !== sessionFileHash) throw new Error('文件已更改，请重新选择')
      }
      stage.value = 'uploading'
      chunkProgress.value = { uploaded: saved.size, total: chunkCount, resumed: saved.size }
      const { chunkHashes } = hashes
      const loaded = Array.from({ length: chunkCount }, (_, i) =>
        saved.has(i) ? Math.min(chunkSize, file.size - i * chunkSize) : 0,
      )
      const updateProgress = () => {
        const total = loaded.reduce((sum, bytes) => sum + bytes, 0)
        progress.value = Math.min(99, Math.floor((total / file.size) * 100))
      }
      updateProgress()
      let next = 0
      const uploadNext = async () => {
        while (next < chunkCount) {
          signal.throwIfAborted()
          const chunkIndex = next++
          if (saved.has(chunkIndex)) continue
          const chunk = file.slice(chunkIndex * chunkSize, (chunkIndex + 1) * chunkSize)
          const chunkHash = chunkHashes[chunkIndex]
          if (!chunkHash) throw new Error('缺少分片指纹')
          await retryTransient(
            () =>
              uploadDocumentChunk(
                { uploadId, chunkIndex, chunkHash, chunk },
                (bytes) => {
                  if (signal.aborted) return
                  loaded[chunkIndex] = Math.max(
                    loaded[chunkIndex] ?? 0,
                    Math.min(bytes, chunk.size),
                  )
                  updateProgress()
                },
                signal,
              ),
            signal,
            onRetry,
          )
          signal.throwIfAborted()
          loaded[chunkIndex] = chunk.size
          chunkProgress.value.uploaded++
          updateProgress()
        }
      }
      await Promise.all(Array.from({ length: CONCURRENCY }, uploadNext))
      signal.throwIfAborted()
      stage.value = 'completing'
      const id = await retryTransient(
        () => completeDocumentUpload(uploadId, signal),
        signal,
        onRetry,
      )
      progress.value = 100
      return id
    } catch (cause) {
      paused.value = signal.aborted
      if (!signal.aborted) error.value = extractApiError(cause, '分片上传失败')
      task.abort()
      throw cause
    } finally {
      isUploading.value = false
      controller = undefined
      stage.value = ''
    }
  }

  function cancel() {
    if (stage.value === 'hashing' || stage.value === 'uploading') controller?.abort()
  }

  return {
    isUploading,
    progress,
    error,
    stage,
    paused,
    retrying,
    chunkProgress,
    reset,
    uploadFile,
    cancel,
  }
}
