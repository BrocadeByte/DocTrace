<script setup lang="ts">
import AdminHeader from './AdminHeader.vue'
import { ref, computed, onMounted, watch } from 'vue'
import {
  fetchMetricsOverview,
  fetchModelStats,
  type ModelStats,
  fetchUserRank,
  fetchGroupRank,
  type Period,
  type MetricsOverview,
  type UsageRankItem,
} from '@/api/metrics'
import CallLogPanel from './CallLogPanel.vue'
import { extractApiError } from '@/api/http'

// ── 时间段选项 ──
const periodOptions: { label: string; value: Period }[] = [
  { label: '今天', value: 'TODAY' },
  { label: '7天', value: 'LAST_7_DAYS' },
  { label: '14天', value: 'LAST_14_DAYS' },
  { label: '30天', value: 'LAST_30_DAYS' },
]

const selectedPeriod = ref<Period>('LAST_7_DAYS')

// ── 数据状态 ──
const overview = ref<MetricsOverview | null>(null)
const models = ref<ModelStats>()
const modelPeriod = ref<Period>('TODAY')
const modelError = ref('')
const tabs = ['统计概览', '调用日志', '用户排行'] as const
const tab = ref<typeof tabs[number]>('统计概览')
const logUser = ref<UsageRankItem>()
const logPeriod = ref<Period>('LAST_7_DAYS')
function showLogs(user?: UsageRankItem, period: Period = selectedPeriod.value) {
  logUser.value = user
  logPeriod.value = period
  tab.value = '调用日志'
}
function switchTab(next: typeof tabs[number]) {
  if (next === tab.value) return
  if (next === '调用日志') showLogs(undefined, 'LAST_7_DAYS')
  else tab.value = next
}
const amount = (n?: number, unit = '') => n == null ? '—' : formatNumber(n) + unit
const ms = (n?: number) => amount(n, ' ms')
const percent = (n?: number) => amount(n, '%')

let generation = 0
async function loadModels() {
  const current = ++generation
  modelError.value = ''
  models.value = undefined
  try {
    const result = await fetchModelStats(modelPeriod.value)
    if (current === generation) models.value = result
  } catch (err) {
    if (current === generation) modelError.value = extractApiError(err, '加载模型统计失败')
  }
}
watch(modelPeriod, loadModels)
const userRank = ref<UsageRankItem[]>([])
const groupRank = ref<UsageRankItem[]>([])

const loadingOverview = ref(false)
const loadingRank = ref(false)
const errorMsg = ref('')

// ── 格式化工具 ──
function formatNumber(n: number): string {
  return n.toLocaleString('zh-CN')
}

function formatCost(n: number): string {
  return n.toFixed(4)
}

function formatPercent(n: number): string {
  return n.toFixed(1) + '%'
}

function formatDate(dateStr: string): string {
  const parts = dateStr.split('-')
  if (parts.length === 3) return `${parts[1]}-${parts[2]}`
  return dateStr
}

// ── 用户头像颜色 ──
const AVATAR_COLORS = [
  'linear-gradient(135deg, #f59e0b, #ea580c)',
  'linear-gradient(135deg, #64748b, #475569)',
  'linear-gradient(135deg, #f97316, #ea580c)',
  'linear-gradient(135deg, #3b82f6, #2563eb)',
  'linear-gradient(135deg, #8b5cf6, #6d28d9)',
  'linear-gradient(135deg, #14b8a6, #0d9488)',
  'linear-gradient(135deg, #ec4899, #db2777)',
  'linear-gradient(135deg, #06b6d4, #0891b2)',
  'linear-gradient(135deg, #84cc16, #65a30d)',
  'linear-gradient(135deg, #f43f5e, #e11d48)',
]

function getAvatarColor(index: number): string {
  return (AVATAR_COLORS[index % AVATAR_COLORS.length] as string) ?? AVATAR_COLORS[0]!
}

function getInitial(name: string): string {
  return name.charAt(0).toUpperCase()
}

// ── 排行徽章类型 ──
function getRankBadgeClass(idx: number): string {
  if (idx === 0) return 'rank-badge--gold'
  if (idx === 1) return 'rank-badge--silver'
  if (idx === 2) return 'rank-badge--bronze'
  return ''
}

// ── SVG 趋势图数据 ──
const CHART_WIDTH = 900
const CHART_HEIGHT = 220
const trendMetric = ref<'requests' | 'tokens'>('requests')

const trendChart = computed(() => {
  const trend = overview.value?.dailyTrend ?? []
  if (!trend.length) return null

  const values = trend.map(day => day[trendMetric.value])
  const rawStep = Math.max(1, Math.max(...values) / 4)
  const unit = 10 ** Math.floor(Math.log10(rawStep))
  const step = Math.ceil(rawStep / unit) * unit
  const yTicks = [0, 1, 2, 3, 4].map(i => i * step)
  const toX = (i: number) => trend.length === 1 ? CHART_WIDTH / 2 : i * CHART_WIDTH / (trend.length - 1)
  const toY = (value: number) => CHART_HEIGHT * (1 - value / (step * 4))
  const points = values.map((value, i) => `${toX(i)},${toY(value)}`).join(' ')
  const lastX = toX(trend.length - 1)
  const labels = Math.min(7, trend.length)
  const xLabels = Array.from({ length: labels }, (_, i) => {
    const index = Math.round(i * (trend.length - 1) / Math.max(1, labels - 1))
    return { x: toX(index), label: formatDate(trend[index]!.date) }
  })

  return {
    points, yTicks, xLabels,
    area: `M${toX(0)},${CHART_HEIGHT} L${points} L${lastX},${CHART_HEIGHT} Z`,
    samples: trend.map((day, i) => ({
      date: day.date,
      value: day[trendMetric.value].toLocaleString(),
      x: toX(i) / CHART_WIDTH * 100,
      y: toY(day[trendMetric.value]) / CHART_HEIGHT * 100,
    })),
    gridYs: yTicks.map(toY),
    color: trendMetric.value === 'requests' ? '#4363f5' : '#099b91',
  }
})

function refreshOverview() {
  void loadModels()
  void loadOverview()
}

async function loadOverview() {
  loadingOverview.value = true
  errorMsg.value = ''
  try {
    overview.value = await fetchMetricsOverview()
  } catch (err) {
    errorMsg.value = extractApiError(err, '加载概览数据失败')
  } finally {
    loadingOverview.value = false
  }
}

let rankGeneration = 0
const rankError = ref('')
async function loadRanks() {
  const current = ++rankGeneration
  rankError.value = ''
  loadingRank.value = true
  try {
    const [users, groups] = await Promise.all([
      fetchUserRank(selectedPeriod.value, 10),
      fetchGroupRank(selectedPeriod.value, 10),
    ])
    if (current !== rankGeneration) return
    userRank.value = users
    groupRank.value = groups
  } catch (err) {
    if (current === rankGeneration) rankError.value = extractApiError(err, '加载排行数据失败')
  } finally {
    if (current === rankGeneration) loadingRank.value = false
  }
}

watch([selectedPeriod, tab], () => {
  if (tab.value === '用户排行') loadRanks()
})

onMounted(() => {
  refreshOverview()
})
</script>

<template>
  <div class="metrics-page">
    <!-- 页头 -->
    <AdminHeader
      title="使用统计"
      description="每轮提问计一次请求，可能触发多次模型调用。概览和排行含历史估算，费用按请求时的费率计算。"
      :busy="tab === '统计概览' ? loadingOverview : loadingRank"
      :on-refresh="tab === '统计概览' ? refreshOverview : tab === '用户排行' ? loadRanks : undefined"
    />

    <nav class="metrics-tabs admin-tabs" aria-label="使用统计视图">
      <button v-for="name in tabs" :key="name" :aria-pressed="tab === name" @click="switchTab(name)">{{ name }}</button>
    </nav>
    <CallLogPanel v-if="tab === '调用日志'" :user="logUser" :period="logPeriod" />
    <template v-else-if="tab === '统计概览'">
    <!-- 错误提示 -->
    <div v-if="errorMsg" class="error-banner">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none">
        <circle cx="12" cy="12" r="10" stroke="currentColor" stroke-width="1.5" />
        <path d="M12 8V12" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
        <circle cx="12" cy="16" r="0.5" fill="currentColor" stroke="none" />
      </svg>
      <span>{{ errorMsg }}</span>
    </div>

    <!-- ── KPI 卡片 ── -->
    <div v-if="loadingOverview" class="loading-placeholder">
      <div class="skeleton-card" v-for="i in 4" :key="i" />
    </div>
    <div v-else-if="overview" class="kpi-grid">
      <div class="kpi-card kpi-card--blue">
        <div class="kpi-card__icon">
          <svg width="20" height="20" viewBox="0 0 24 24" fill="none">
            <path d="M13 2L3 14H12L11 22L21 10H12L13 2Z" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round" />
          </svg>
        </div>
        <div class="kpi-card__label">今日用户请求</div>
        <div class="kpi-card__value">{{ formatNumber(overview.todayRequests) }}</div>
      </div>
      <div class="kpi-card kpi-card--teal">
        <div class="kpi-card__icon">
          <svg width="20" height="20" viewBox="0 0 24 24" fill="none">
            <path d="M4 19.5A2.5 2.5 0 016.5 17H20" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
            <path d="M6.5 2H20V22H6.5A2.5 2.5 0 014 19.5V4.5A2.5 2.5 0 016.5 2Z" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round" />
          </svg>
        </div>
        <div class="kpi-card__label">今日 Token 消耗</div>
        <div class="kpi-card__value">{{ formatNumber(overview.todayTokens) }}</div>
      </div>
      <div class="kpi-card kpi-card--amber">
        <div class="kpi-card__icon">
          <svg width="20" height="20" viewBox="0 0 24 24" fill="none">
            <path d="M12 1V23M17 5H9.5C7.567 5 6 6.567 6 8.5C6 10.433 7.567 12 9.5 12H14.5C16.433 12 18 13.567 18 15.5C18 17.433 16.433 19 14.5 19H6" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </div>
        <div class="kpi-card__label">今日预估费用（元）</div>
        <div class="kpi-card__value">{{ formatCost(overview.todayCost) }}</div>
      </div>
      <div class="kpi-card kpi-card--green">
        <div class="kpi-card__icon">
          <svg width="20" height="20" viewBox="0 0 24 24" fill="none">
            <path d="M22 11.08V12C21.9988 14.1564 21.3005 16.2547 20.0093 17.9818C18.7182 19.709 16.9033 20.9725 14.8354 21.5839C12.7674 22.1953 10.5573 22.1219 8.53447 21.3746C6.51168 20.6273 4.78465 19.2461 3.61096 17.4371C2.43727 15.628 1.87979 13.4881 2.02168 11.3363C2.16356 9.18457 2.99721 7.13633 4.39828 5.49707C5.79935 3.85782 7.69279 2.71538 9.79619 2.24015C11.8996 1.76491 14.1003 1.98234 16.07 2.86" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
            <path d="M22 4L12 14.01L9 11.01" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </div>
        <div class="kpi-card__label">今日请求成功率</div>
        <div class="kpi-card__value">{{ formatPercent(overview.todaySuccessRate) }}</div>
      </div>
    </div>
    <div v-else class="empty-state">
      <p>暂无概览数据</p>
    </div>

    <section class="section-card model-panel">
      <div class="section-card__header model-head">
        <h2 class="section-card__title">模型用量与性能</h2>
        <div class="period-tabs">
          <button v-for="opt in periodOptions" :key="opt.value" class="period-tab"
            :class="{ active: modelPeriod === opt.value }" :aria-pressed="modelPeriod === opt.value"
            @click="modelPeriod = opt.value">{{ opt.label }}</button>
        </div>
      </div>
      <p v-if="modelError" class="error-banner">{{ modelError }}</p>
      <p v-else-if="!models" class="model-note">正在加载模型统计…</p>
      <template v-else>
        <div class="model-grid">
          <div><span>模型调用</span><strong>{{ amount(models.calls) }}</strong>
            <small>成功率 {{ percent(models.successRate) }} · 工具 {{ models.toolCalls }} · 摘要 {{ models.summaryCalls }}</small></div>
          <div><span>缓存命中率</span><strong>{{ percent(models.cacheRate) }}</strong>
            <small>命中 {{ amount(models.cachedTokens) }} / 可统计输入 {{ amount(models.cacheInputTokens) }}</small></div>
          <div><span>平均首 Token 延迟</span><strong>{{ ms(models.firstTokenMs) }}</strong>
            <small>P95 {{ ms(models.p95FirstTokenMs) }} · {{ models.timedCalls }} 次流式调用</small></div>
          <div><span>生成速度</span><strong>{{ amount(models.tokensPerSecond, ' T/s') }}</strong>
            <small>含推理输出 · {{ models.speedSamples }} 次有效采样</small></div>
        </div>
        <dl class="model-data">
          <div><dt>模型返回 Token</dt><dd>{{ amount(models.totalTokens) }}</dd></div>
          <div><dt>输入</dt><dd>{{ amount(models.inputTokens) }}</dd></div>
          <div><dt>输出</dt><dd>{{ amount(models.outputTokens) }}</dd></div>
          <div><dt>其中推理</dt><dd>{{ amount(models.reasoningTokens) }}</dd></div>
          <div><dt>平均首正文</dt><dd>{{ ms(models.firstTextMs) }}</dd></div>
          <div><dt>用户等待首段正文</dt><dd>{{ ms(models.firstReplyMs) }}</dd></div>
          <div><dt>平均调用耗时</dt><dd>{{ ms(models.durationMs) }}</dd></div>
          <div><dt>P95 调用耗时</dt><dd>{{ ms(models.p95DurationMs) }}</dd></div>
        </dl>
        <p class="model-note">
          {{ amount(models.requests) }} 次用户请求中，{{ amount(models.legacyRequests) }} 次历史请求没有调用明细，历史估算 {{ amount(models.estimatedTokens) }} Token。
          {{ models.missingUsage }} 次模型调用缺少用量。未提供或不适用的指标显示为「—」。
        </p>
        <p class="model-note">
          上下文压缩 {{ models.compactions }} 次<template v-if="models.beforeTokens">，累计估算 {{ amount(models.beforeTokens) }} → {{ amount(models.afterTokens) }} Token，减少 {{ formatPercent((1 - models.afterTokens / models.beforeTokens) * 100) }}</template>。
          首 Token 包括推理或工具内容，首正文仅计算文本。速度按有效流式输出 Token 总数除以首 Token 后的累计生成秒数计算。
        </p>
        <button class="link-action open-logs" @click="showLogs(undefined, modelPeriod)">查看调用日志 →</button>
      </template>
    </section>

    <!-- ── 趋势图（SVG 面积折线图） ── -->
    <div class="section-card">
      <div class="section-card__header">
        <h2 class="section-card__title">请求与用量趋势</h2>
        <span class="section-card__hint">近 30 天 · 仅显示有请求的日期</span>
      </div>

      <div v-if="trendChart" class="trend-chart-area">
        <div class="period-tabs" role="group" aria-label="趋势指标">
          <button class="period-tab" :class="{ active: trendMetric === 'requests' }"
            :aria-pressed="trendMetric === 'requests'" @click="trendMetric = 'requests'">请求量</button>
          <button class="period-tab" :class="{ active: trendMetric === 'tokens' }"
            :aria-pressed="trendMetric === 'tokens'" @click="trendMetric = 'tokens'">Token 消耗</button>
        </div>

        <div class="trend-chart-body">
          <!-- Y 轴 -->
          <div class="trend-y-axis">
            <span v-for="tick in trendChart.yTicks.slice().reverse()" :key="tick">
              {{ tick.toLocaleString() }}
            </span>
          </div>

          <!-- SVG 画布 -->
          <div class="trend-svg-wrap">
            <svg viewBox="0 0 900 220" preserveAspectRatio="none" class="trend-svg">
              <defs>
                <linearGradient id="trendFill" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" :stop-color="trendChart.color" stop-opacity="0.25" />
                  <stop offset="100%" :stop-color="trendChart.color" stop-opacity="0.02" />
                </linearGradient>
              </defs>
              <line v-for="y in trendChart.gridYs" :key="y" :y1="y" :y2="y" x1="0" x2="900"
                stroke="#e6ebf6" stroke-dasharray="5 5" />
              <path :d="trendChart.area" fill="url(#trendFill)" />
              <polyline :points="trendChart.points" fill="none" :stroke="trendChart.color"
                stroke-width="2.5" stroke-linejoin="round" vector-effect="non-scaling-stroke" />
            </svg>
            <div class="chart-samples" :style="{ color: trendChart.color }">
              <span v-for="sample in trendChart.samples" :key="sample.date"
                tabindex="0" class="chart-sample" role="img"
                :class="{ 'align-left': sample.x < 30, 'align-right': sample.x > 70 }"
                :style="{ left: sample.x + '%', top: sample.y + '%' }"
                :aria-label="sample.date + ' · ' + sample.value">
                <span aria-hidden="true">{{ formatDate(sample.date) }} · {{ sample.value }}</span>
              </span>
            </div>
            <!-- X 轴标签 -->
            <div class="trend-x-labels">
              <span
                v-for="(xl, xi) in trendChart.xLabels"
                :key="xi"
                :style="{ left: (xl.x / 900) * 100 + '%' }"
              >{{ xl.label }}</span>
            </div>
          </div>
        </div>
      </div>
      <div v-else-if="!loadingOverview" class="empty-state">
        <p>暂无趋势数据</p>
      </div>
    </div>

    </template>
    <div v-else class="rank-grid">
      <div v-if="rankError" class="error-banner">{{ rankError }}</div>
      <!-- 用户排行 -->
      <div class="section-card">
        <div class="section-card__header">
          <h2 class="section-card__title">用户排行 · 前 10 名</h2>
        </div>

        <div class="period-tabs">
          <button
            v-for="opt in periodOptions"
            :key="opt.value"
            class="period-tab"
            :class="{ active: selectedPeriod === opt.value }"
            @click="selectedPeriod = opt.value"
          >
            {{ opt.label }}
          </button>
        </div>

        <div v-if="loadingRank" class="loading-inline">
          <span>加载中...</span>
        </div>
        <table v-else-if="userRank.length > 0" class="rank-table">
          <thead>
            <tr>
              <th class="rank-num-col">#</th>
              <th>用户</th>
              <th class="num-col">请求次数</th>
              <th class="num-col">模型调用</th>
              <th class="num-col">Token</th>
              <th class="num-col">缓存命中率</th>
              <th class="num-col">预估费用</th>
              <th class="num-col">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, idx) in userRank" :key="item.id">
              <td class="rank-num-col">
                <span class="rank-badge" :class="getRankBadgeClass(idx)">{{ idx + 1 }}</span>
              </td>
              <td class="name-col">
                <div class="user-chip">
                  <span class="user-chip__avatar" :style="{ background: getAvatarColor(idx) }">
                    {{ getInitial(item.name) }}
                  </span>
                  <span class="user-chip__name">{{ item.name }}<small v-if="item.userCode !== item.name">{{ item.userCode || '#' + item.id }}</small></span>
                </div>
              </td>
              <td data-label="请求次数" class="num-col">{{ formatNumber(item.totalRequests) }}</td>
              <td data-label="模型调用" class="num-col">{{ amount(item.calls) }}</td>
              <td data-label="Token" class="num-col">{{ formatNumber(item.totalTokens) }}</td>
              <td data-label="缓存命中率" class="num-col">{{ percent(item.cacheRate) }}</td>
              <td data-label="预估费用" class="num-col num-col--cost">¥{{ item.totalCost.toFixed(6) }}</td>
              <td class="num-col"><button class="link-action" @click="showLogs(item)">查看日志</button></td>
            </tr>
          </tbody>
        </table>
        <div v-else class="empty-state">
          <p>暂无用户排行数据</p>
        </div>
      </div>

      <!-- 群组排行 -->
      <div class="section-card">
        <div class="section-card__header">
          <h2 class="section-card__title">群组排行 · 前 10 名</h2>
          <span class="section-card__hint">{{ periodOptions.find(opt => opt.value === selectedPeriod)?.label }}</span>
        </div>

        <div v-if="loadingRank" class="loading-inline">
          <span>加载中...</span>
        </div>
        <table v-else-if="groupRank.length > 0" class="rank-table">
          <thead>
            <tr>
              <th class="rank-num-col">#</th>
              <th>群组</th>
              <th class="num-col">请求次数</th>
              <th class="num-col">Token</th>
              <th class="num-col">预估费用</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, idx) in groupRank" :key="item.id">
              <td class="rank-num-col">
                <span class="rank-badge" :class="getRankBadgeClass(idx)">{{ idx + 1 }}</span>
              </td>
              <td class="name-col">{{ item.name }}</td>
              <td data-label="请求次数" class="num-col">{{ formatNumber(item.totalRequests) }}</td>
              <td data-label="Token" class="num-col">{{ formatNumber(item.totalTokens) }}</td>
              <td data-label="预估费用" class="num-col num-col--cost">¥{{ item.totalCost.toFixed(6) }}</td>
            </tr>
          </tbody>
        </table>
        <div v-else class="empty-state">
          <p>暂无群组排行数据</p>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped src="./admin.css">@container (max-width: 800px) {
  .rank-table, .rank-table tbody { display: block; }
  .rank-table thead { display: none; }
  .rank-table tr {
    display: grid;
    grid-template-columns: 26px minmax(0, 1fr) repeat(2, minmax(0, 1.35fr));
    gap: 12px 8px;
    align-items: center;
    border-top: 1px solid var(--border-default);
    padding: 16px 0;
  }
  .rank-table td { padding: 0; border: 0; width: auto; }
  .rank-table .name-col { grid-column: 2 / 4; }
  .rank-table .num-col { grid-column: span 1; text-align: left; white-space: normal; overflow-wrap: anywhere; }
  .rank-table td[data-label]:nth-child(3n) { grid-column: 1 / 3; }
  .rank-table td[data-label]::before { display: block; content: attr(data-label); color: var(--text-muted); font-size: 12px; margin-bottom: 4px; }
  .rank-table td:has(.link-action) { grid-area: 1 / 4; text-align: right; }
}
</style>
<style scoped>
/* ── 页头 ── */
.metrics-tabs { margin-bottom: 18px; }

.error-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px 18px;
  background: linear-gradient(135deg, rgba(239, 68, 68, 0.08), rgba(239, 68, 68, 0.03));
  border: 1px solid rgba(239, 68, 68, 0.2);
  border-radius: var(--radius-sm);
  color: #dc2626;
  font-size: 14px;
  font-weight: 500;
  margin-bottom: 24px;
}
.error-banner svg {
  flex-shrink: 0;
  color: #ef4444;
}

/* ── KPI 卡片网格 ── */
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
  margin-bottom: 20px;
}
.kpi-card {
  display: grid;
  grid-template-columns: 36px minmax(0, 1fr);
  align-items: center;
  gap: 8px 10px;
  padding: 18px 20px;
  background: white;
  border: 1px solid var(--border-default);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xs);
  transition: transform .2s, box-shadow .2s;
}
.kpi-card:hover { transform: translateY(-2px); box-shadow: var(--shadow-md); }
.kpi-card__icon {
  width: 36px;
  height: 36px;
  border-radius: 11px;
  display: grid;
  place-items: center;
}
.kpi-card--blue .kpi-card__icon {
  background: #eff6ff;
  color: #3b82f6;
}
.kpi-card--teal .kpi-card__icon {
  background: #f0fdfa;
  color: #14b8a6;
}
.kpi-card--amber .kpi-card__icon {
  background: #fffbeb;
  color: #f59e0b;
}
.kpi-card--green .kpi-card__icon {
  background: #f0fdf4;
  color: #22c55e;
}

.kpi-card__label {
  font-size: 13px;
  font-weight: 500;
  color: var(--text-muted);
}
.kpi-card__value {
  grid-column: 1 / -1;
  overflow-wrap: anywhere;
  font-variant-numeric: tabular-nums;
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-size: clamp(22px, 2vw, 28px);
  font-weight: 700;
  color: var(--text-primary);
  letter-spacing: -0.02em;
  margin-top: 4px;
}

/* ── 加载骨架 ── */
.loading-placeholder {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 20px;
  margin-bottom: 28px;
}
.skeleton-card {
  height: 140px;
  background: linear-gradient(
    90deg,
    var(--surface-muted) 25%,
    var(--surface-subtle) 50%,
    var(--surface-muted) 75%
  );
  background-size: 200% 100%;
  animation: shimmer 1.5s ease-in-out infinite;
  border-radius: 16px;
}

@keyframes shimmer {
  0% { background-position: -200% 0; }
  100% { background-position: 200% 0; }
}

/* ── 通用区域卡片 ── */
.section-card {
  background: var(--surface-white);
  border-radius: 16px;
  box-shadow: var(--shadow-xs);
  border: 1px solid var(--border-default);
  padding: 24px;
  margin-bottom: 24px;
}
.section-card__header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 18px;
}
.section-card__title {
  font-size: 17px;
  font-weight: 700;
  color: var(--text-primary);
}
.section-card__hint {
  font-size: 13px;
  color: var(--text-muted);
}

/* ── 趋势图表（SVG 面积折线图） ── */
.trend-chart-area {
  display: flex;
  flex-direction: column;
}

.trend-chart-body {
  padding-right: 14px;
  display: flex;
  gap: 12px;
}

.trend-y-axis {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding-bottom: 22px;
  min-width: 40px;
  text-align: right;
  font-size: 11px;
  color: var(--text-muted);
}

.trend-svg-wrap {
  flex: 1;
  position: relative;
}
.trend-svg {
  overflow: visible;
  width: 100%;
  height: 220px;
  display: block;
}

.chart-samples { position: absolute; inset: 0 0 22px; }
.chart-sample {
  position: absolute;
  transform: translate(-50%, -50%);
  padding: 5px;
  cursor: crosshair;
}
.chart-sample::before {
  content: '';
  display: block;
  width: 6px;
  height: 6px;
  border: 2px solid currentColor;
  border-radius: 50%;
  background: white;
}
.chart-sample span {
  display: none;
  position: absolute;
  bottom: 100%;
  left: 50%;
  transform: translateX(-50%);
  background: var(--text-primary);
  color: white;
  font-size: 12px;
  padding: 5px 9px;
  border-radius: 7px;
  white-space: nowrap;
}
.chart-sample:hover, .chart-sample:focus { z-index: 1; }
.chart-sample:hover span, .chart-sample:focus span { display: block; }
.chart-sample.align-left span { left: 0; transform: none; }
.chart-sample.align-right span { left: auto; right: 0; transform: none; }
.trend-x-labels {
  height: 16px;
  display: flex;
  justify-content: space-between;
  position: relative;
  margin-top: 6px;
  font-size: 10px;
  color: var(--text-muted);
  padding: 0 2px;
}
.trend-x-labels span {
  position: absolute;
  transform: translateX(-50%);
  white-space: nowrap;
}

/* ── 时间段选择器（分段胶囊） ── */
.period-tabs {
  display: flex;
  gap: 4px;
  margin-bottom: 20px;
  background: #f1f5f9;
  border-radius: 10px;
  padding: 4px;
  width: fit-content;
}
.period-tab {
  padding: 7px 16px;
  font-size: 13px;
  font-weight: 500;
  border-radius: 8px;
  color: var(--text-secondary);
  cursor: pointer;
  transition: all 0.15s ease;
  border: none;
  background: none;
  font-family: inherit;
}
.period-tab:hover {
  color: var(--text-primary);
}
.period-tab.active {
  background: #fff;
  color: #3b82f6;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.08);
}

/* ── 排行区域 ── */
.rank-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
}

/* ── 排行表格 ── */
.rank-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}
.rank-table th {
  text-align: left;
  padding: 12px 14px;
  font-size: 11px;
  font-weight: 600;
  color: var(--text-muted);
  text-transform: uppercase;
  letter-spacing: 0.06em;
  border-bottom: 2px solid #e2e8f0;
  white-space: nowrap;
}
.rank-table td {
  padding: 14px;
  border-bottom: 1px solid #f1f5f9;
  color: var(--text-primary);
}
.rank-table tbody tr {
  transition: background 0.15s;
}
.rank-table tbody tr:hover {
  background: #f8fafc;
}
.rank-table tbody tr:last-child td {
  border-bottom: none;
}

.rank-num-col {
  width: 44px;
  text-align: center;
}
.num-col {
  text-align: right;
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-weight: 500;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}
.num-col--cost {
  color: var(--text-primary);
}
.name-col {
  font-weight: 500;
  max-width: 120px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* ── 排名徽章 ── */
.rank-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border-radius: 8px;
  font-size: 12px;
  font-weight: 700;
  color: var(--text-muted);
  background: #f1f5f9;
}
.rank-badge--gold {
  background: linear-gradient(135deg, #fbbf24, #f59e0b);
  color: #fff;
}
.rank-badge--silver {
  background: linear-gradient(135deg, #94a3b8, #64748b);
  color: #fff;
}
.rank-badge--bronze {
  background: linear-gradient(135deg, #f97316, #ea580c);
  color: #fff;
}

/* ── 用户芯片 ── */
.user-chip {
  display: flex;
  align-items: center;
  gap: 10px;
}
.user-chip__avatar {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  color: #fff;
  flex-shrink: 0;
}
.user-chip__name {
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* ── 空状态 ── */
.empty-state {
  text-align: center;
  padding: 40px 20px;
  color: var(--text-muted);
  font-size: 14px;
}

/* ── 加载中 ── */
.loading-inline {
  text-align: center;
  padding: 40px 20px;
  color: var(--text-muted);
  font-size: 14px;
}

/* ── 响应式 ── */
@media (max-width: 1024px) {
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .loading-placeholder {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .rank-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .kpi-grid { gap: 10px; margin-bottom: 14px; }
  .kpi-card { grid-template-columns: 26px minmax(0, 1fr); padding: 13px 10px; gap: 6px; }
  .kpi-card__icon { width: 26px; height: 26px; border-radius: 8px; }
  .kpi-card__icon svg { width: 16px; }
  .kpi-card__label { font-size: 12px; }
  .kpi-card__value { font-size: 20px; }
  .period-tab { padding: 7px 12px; }
  .trend-x-labels span:nth-child(even):not(:last-child) { display: none; }
  .trend-svg {
    height: 160px;
  }
  .section-card {
    padding: 20px 18px;
  }
}

.model-panel { min-width: 0; font-variant-numeric: tabular-nums; }
.model-head { flex-wrap: wrap; gap: 12px; }
.model-head .period-tabs { margin: 0; flex-wrap: wrap; }
.model-grid, .model-data { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 16px; }
.model-grid > div { background: var(--surface-subtle); padding: 16px; border-radius: 12px; }
.model-grid span, .model-data dt { color: var(--text-secondary); font-size: 13px; }
.model-grid strong { display: block; margin-top: 6px; font-size: clamp(20px, 1.65vw, 26px); color: var(--text-primary); }
.model-data { padding: 4px 16px; margin: 20px 0; }
.model-data dd { margin: 5px 0 0; font-size: 16px; color: var(--text-primary); font-weight: 600; }
.model-note, .model-panel small { display: block; margin: 5px 0 0; font-size: 12px; line-height: 1.6; color: var(--text-secondary); }
.link-action { background: none; border: 0; cursor: pointer; color: var(--brand-primary-dark); font: inherit; font-weight: 600; }
.link-action { font-size: 13px; padding: 0; }
.link-action:hover { text-decoration: underline; }
.open-logs { margin-top: 16px; }
.rank-grid .section-card { container-type: inline-size; min-width: 0; overflow-x: auto; }
.rank-table .num-col { text-align: right; }
.rank-table .name-col { max-width: 220px; }
.user-chip__name small { display: block; color: var(--text-secondary); font-weight: 400; margin-top: 3px; }
@media (max-width: 1100px) {
  .model-grid, .model-data { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
}
@media (max-width: 540px) {
  .model-grid > div { padding: 10px; overflow-wrap: anywhere; }
  .model-grid strong { font-size: 17px; }
  .model-data { padding: 0; }
}
@container (max-width: 800px) {
  .rank-table, .rank-table tbody { display: block; }
  .rank-table thead { display: none; }
  .rank-table tr {
    display: grid;
    grid-template-columns: 26px minmax(0, 1fr) repeat(2, minmax(0, 1.35fr));
    gap: 12px 8px;
    align-items: center;
    border-top: 1px solid var(--border-default);
    padding: 16px 0;
  }
  .rank-table td { padding: 0; border: 0; width: auto; }
  .rank-table .name-col { grid-column: 2 / 4; }
  .rank-table .num-col { grid-column: span 1; text-align: left; white-space: normal; overflow-wrap: anywhere; }
  .rank-table td[data-label]:nth-child(3n) { grid-column: 1 / 3; }
  .rank-table td[data-label]::before { display: block; content: attr(data-label); color: var(--text-muted); font-size: 12px; margin-bottom: 4px; }
  .rank-table td:has(.link-action) { grid-area: 1 / 4; text-align: right; }
}
</style>
