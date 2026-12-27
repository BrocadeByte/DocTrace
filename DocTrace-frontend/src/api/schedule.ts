import http from './http'
import type { AssistantMessageItem, AssistantToolMode } from '@/types/assistant'

export const frequencies = {
  ONCE: '单次', DAILY: '每天', WEEKLY: '每周', MONTHLY: '每月', INTERVAL: '固定间隔',
}
export const days = ['一','二','三','四','五','六','日']

export interface Rule {
  type: keyof typeof frequencies
  timezone: string
  time?: string
  date?: string
  weekdays?: number[]
  monthDay?: number
  minutes?: number
}
export interface Definition {
  name: string
  prompt: string
  toolMode: AssistantToolMode
  groupId: number | null
  rule: Rule
}
export interface Schedule {
  id: number
  revision: number
  definition: Definition
  status: 'ACTIVE' | 'PAUSED' | 'ENDED'
  pauseReason: string | null
  nextRunAt: string | null
  lastStatus: string | null
  unread: number
}
export interface Change {
  action: 'CREATE' | 'UPDATE' | 'PAUSE' | 'RESUME' | 'DELETE' | 'RUN'
  id?: number
  revision?: number
  definition: Definition
}
export interface Run {
  id: number
  status: string
  scheduledAt: string
  startedAt: string | null
  finishedAt: string | null
  manual: boolean
  messageId: number | null
  sessionId: number | null
  errorMessage: string | null
  unread: boolean
}

export function describe(rule: Rule) {
  switch (rule.type) {
    case 'DAILY': return '每天 ' + rule.time
    case 'WEEKLY': return '每周' + rule.weekdays?.map(n => days[n-1]).join('、') + ' ' + rule.time
    case 'MONTHLY': return '每月 ' + rule.monthDay + ' 日 ' + rule.time
    case 'INTERVAL': return '每 ' + rule.minutes + ' 分钟'
    case 'ONCE': return rule.date + ' ' + rule.time
  }
}

const base = '/assistant/schedules'
export const schedules = {
  list: async () => (await http.get<Schedule[]>(base)).data,
  unread: async () => (await http.get<number>(base + '/unread')).data,
  apply: (change: Change) => http.post(base, change),
  history: async (id: number) => (await http.get<Run[]>(base + '/' + id + '/runs')).data,
  read: (id: number, through: number) => http.post(base + '/' + id + '/read', null, { params: { through } }),
  result: async (id: number) => (await http.get<AssistantMessageItem>(base + '/results/' + id)).data,
  confirm: (sessionId: number, runId: string, approve: boolean, groupId?: number | null) =>
    http.post(base + '/confirm', { sessionId, runId, approve, groupId }),
}
