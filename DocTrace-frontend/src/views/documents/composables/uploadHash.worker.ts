import { sha256 } from '@noble/hashes/sha2.js'
import { bytesToHex } from '@noble/hashes/utils.js'

export type HashResult = { fileHash: string; chunkHashes: string[] }

// 单次读取一个分片，主线程只接收进度和摘要。局域网 HTTP 环境也能使用。
self.onmessage = async ({ data }: MessageEvent<{ file: File; chunkSize: number }>) => {
  const { file, chunkSize } = data
  try {
    const digest = sha256.create()
    const chunkHashes: string[] = []
    for (let start = 0; start < file.size; start += chunkSize) {
      const end = Math.min(start + chunkSize, file.size)
      const bytes = new Uint8Array(await file.slice(start, end).arrayBuffer())
      digest.update(bytes)
      chunkHashes.push(bytesToHex(sha256(bytes)))
      self.postMessage({ percent: Math.floor((end / file.size) * 100) })
    }
    self.postMessage({ fileHash: bytesToHex(digest.digest()), chunkHashes } satisfies HashResult)
  } catch {
    self.postMessage({ error: '读取文件失败，请重新选择文件' })
  }
}
