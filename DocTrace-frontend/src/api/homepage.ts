import http, { type ApiResponse } from './http'
import type { Homepage, Mode } from '@/types/homepage'

export interface Published { version: number; config: Homepage | null }
export interface Editor extends Published { revision: number; draft: boolean }
export interface Version { version: number; mode: Mode; note: string; actor: number; createdAt: string }

async function request<T>(url: string, method = 'GET', data?: unknown) {
  const response = await http.request<ApiResponse<T>>({ url, method, data })
  if (!response.data.success) throw new Error(response.data.message || '首页请求失败')
  return response.data.data
}

const admin = '/admin/homepage'
export const homepage = {
  published: (known: number) => request<Published>('/public/homepage?known=' + known),
  editor: () => request<Editor>(admin),
  save: (revision: number, config: Homepage, publish: boolean, note = '') =>
    request<Editor>(admin + (publish ? '/publish' : '/draft'), publish ? 'POST' : 'PUT', { revision, config, note }),
  history: (before?: number) => request<Version[]>(admin + '/history' + (before ? '?before=' + before : '')),
  snapshot: (version: number) => request<Homepage>(admin + '/history/' + version),
  rollback: (revision: number, version: number) =>
    request<Editor>(admin + '/history/' + version + '/rollback?revision=' + revision, 'POST'),
}
