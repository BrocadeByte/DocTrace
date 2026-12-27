import http from './http'
import type { ApiResponse } from './http'

// ─────────────────────────────────────────────
// 类型定义
// ─────────────────────────────────────────────

/** 时间段枚举 */
export type Period = 'TODAY' | 'LAST_7_DAYS' | 'LAST_14_DAYS' | 'LAST_30_DAYS'

/** 仪表盘概览 */
export interface MetricsOverview {
  todayRequests: number
  todayTokens: number
  todayCost: number
  todaySuccessRate: number
  dailyTrend: Array<{
    date: string
    requests: number
    tokens: number
    cost: number
  }>
}

export interface ModelCall {
  requestId: number
  createdAt: string
  module: string
  model: string
  kind: 'CHAT' | 'TOOL' | 'SUMMARY'
  status: string
  finishReason?: string
  inputTokens?: number
  outputTokens?: number
  cachedTokens?: number
  reasoningTokens?: number
  firstTokenMs?: number
  firstTextMs?: number
  durationMs: number
  tokensPerSecond?: number
  cost?: number
}

export interface CallLog extends Omit<ModelCall, 'kind' | 'status'> {
  userId: number
  userCode?: string
  username?: string
  displayName?: string
  groupName?: string
  sessionId?: string
  sequence?: number
  kind?: ModelCall['kind']
  status?: 'OK' | 'ERROR' | 'CANCELLED'
  totalTokens?: number
  estimated: boolean
  requestSuccess: boolean
  requestTokens: number
  requestCost?: number
}

export interface CallQuery {
  period?: Period
  from?: string
  to?: string
  keyword?: string
  userId?: number
  requestId?: string
  model?: string
  module?: string
  kind?: string
  status?: string
  page: number
  size: number
}

export interface CallPage {
  summary: { rows: number; requests: number; calls: number; tokens: number; cost: number; missingUsage: number }
  items: CallLog[]
}

async function getCalls<T>(path: string, params?: CallQuery): Promise<T> {
  const { data } = await http.get<ApiResponse<T>>('/admin/metrics/calls' + path, { params })
  return unwrapApiResponse(data, '加载调用日志失败')
}

export const fetchCalls = (params: CallQuery) => getCalls<CallPage>('', params)
export const fetchCallModels = () => getCalls<string[]>('/models')
export const fetchCallChain = (id: number) => getCalls<CallLog[]>('/' + id)

export interface ModelStats {
  requests: number
  legacyRequests: number
  estimatedTokens: number
  calls: number
  missingUsage: number
  inputTokens: number
  outputTokens: number
  totalTokens: number
  reasoningTokens?: number
  cachedTokens?: number
  cacheInputTokens?: number
  cacheRate?: number
  successRate?: number
  firstTokenMs?: number
  p95FirstTokenMs?: number
  firstTextMs?: number
  firstReplyMs?: number
  durationMs?: number
  p95DurationMs?: number
  tokensPerSecond?: number
  timedCalls: number
  speedSamples: number
  summaryCalls: number
  toolCalls: number
  compactions: number
  beforeTokens: number
  afterTokens: number
  recent: ModelCall[]
}

export async function fetchModelStats(period: Period): Promise<ModelStats> {
  const { data } = await http.get<ApiResponse<ModelStats>>('/admin/metrics/models', { params: { period } })
  return unwrapApiResponse(data, '加载模型统计失败')
}

/** 使用统计 */
export interface UsageStats {
  totalPromptTokens: number
  totalCompletionTokens: number
  totalTokens: number
  totalCost: number
  totalRequests: number
  successRequests: number
  failedRequests: number
  successRate: number
  avgLatencyMs: number
  avgRpm: number
  avgTpm: number
}

/** 使用排行项 */
export interface UsageRankItem {
  id: number
  name: string
  userCode?: string
  calls?: number
  cacheRate?: number
  totalRequests: number
  totalTokens: number
  totalCost: number
}

/** 趋势数据项 */
export interface TrendItem {
  date: string
  requests: number
  tokens: number
  cost: number
}

// ─────────────────────────────────────────────
// API 函数
// ─────────────────────────────────────────────

/**
 * 获取仪表盘概览（今日指标 + 30天趋势）
 *
 * GET /api/admin/metrics/overview
 */
export async function fetchMetricsOverview(): Promise<MetricsOverview> {
  const { data } = await http.get<ApiResponse<MetricsOverview>>('/admin/metrics/overview')
  return unwrapApiResponse(data, '加载概览数据失败')
}

/**
 * 获取平台整体统计
 *
 * GET /api/admin/metrics/platform?period=
 */
export async function fetchPlatformStats(period: Period): Promise<UsageStats> {
  const { data } = await http.get<ApiResponse<UsageStats>>('/admin/metrics/platform', {
    params: { period },
  })
  return unwrapApiResponse(data, '加载平台统计失败')
}

/**
 * 获取用户级别统计
 *
 * GET /api/admin/metrics/user/{userId}?period=
 */
export async function fetchUserStats(userId: number, period: Period): Promise<UsageStats> {
  const { data } = await http.get<ApiResponse<UsageStats>>(`/admin/metrics/user/${userId}`, {
    params: { period },
  })
  return unwrapApiResponse(data, '加载用户统计失败')
}

/**
 * 获取群组级别统计
 *
 * GET /api/admin/metrics/group/{groupId}?period=
 */
export async function fetchGroupStats(groupId: number, period: Period): Promise<UsageStats> {
  const { data } = await http.get<ApiResponse<UsageStats>>(`/admin/metrics/group/${groupId}`, {
    params: { period },
  })
  return unwrapApiResponse(data, '加载群组统计失败')
}

/**
 * 获取趋势数据
 *
 * GET /api/admin/metrics/trend?period=&module=
 */
export async function fetchTrend(period: Period, module?: string): Promise<TrendItem[]> {
  const { data } = await http.get<ApiResponse<TrendItem[]>>('/admin/metrics/trend', {
    params: { period, module },
  })
  return unwrapApiResponse(data, '加载趋势数据失败')
}

/**
 * 获取用户排行
 *
 * GET /api/admin/metrics/rank/users?period=&limit=
 */
export async function fetchUserRank(period: Period, limit = 10): Promise<UsageRankItem[]> {
  const { data } = await http.get<ApiResponse<UsageRankItem[]>>('/admin/metrics/rank/users', {
    params: { period, limit },
  })
  return unwrapApiResponse(data, '加载用户排行失败')
}

/**
 * 获取群组排行
 *
 * GET /api/admin/metrics/rank/groups?period=&limit=
 */
export async function fetchGroupRank(period: Period, limit = 10): Promise<UsageRankItem[]> {
  const { data } = await http.get<ApiResponse<UsageRankItem[]>>('/admin/metrics/rank/groups', {
    params: { period, limit },
  })
  return unwrapApiResponse(data, '加载群组排行失败')
}

// ─────────────────────────────────────────────
// 工具函数
// ─────────────────────────────────────────────

/**
 * 解包 ApiResponse，若 success 为 false 则抛出错误
 */
function unwrapApiResponse<T>(payload: ApiResponse<T>, fallbackMessage: string): T {
  if (!payload.success) {
    throw new Error(payload.message ?? fallbackMessage)
  }
  return payload.data
}
