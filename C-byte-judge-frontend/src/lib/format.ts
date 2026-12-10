import type {
  Difficulty,
  PracticeStatus,
  SubmissionStatus,
  Verdict,
} from '@/types/api'

const timeFormat = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false,
})

export function formatTime(value: string | null | undefined): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return timeFormat.format(date)
}

export function formatDuration(ms: number | null | undefined): string {
  return ms === null || ms === undefined ? '—' : `${ms} ms`
}

export function formatMemory(kb: number | null | undefined): string {
  if (kb === null || kb === undefined) return '—'
  return kb >= 1024 ? `${(kb / 1024).toFixed(1)} MiB` : `${kb} KiB`
}

export const difficultyLabels: Record<Difficulty, string> = {
  EASY: '简单',
  MEDIUM: '中等',
  HARD: '困难',
}

export const practiceStatusLabels: Record<PracticeStatus, string> = {
  NOT_TRIED: '未尝试',
  TRIED: '已尝试',
  PASSED: '已通过',
}

export const submissionStatusLabels: Record<SubmissionStatus, string> = {
  QUEUED: '排队中',
  RUNNING: '评测中',
  FINISHED: '已结束',
  FAILED: '失败',
}

export const verdictLabels: Record<Verdict, string> = {
  AC: '答案正确',
  WA: '答案错误',
  CE: '编译错误',
  TLE: '时间超限',
  MLE: '内存超限',
  RE: '运行错误',
  OLE: '输出超限',
  SE: '平台错误',
}

export function verdictType(verdict: Verdict | null): 'success' | 'danger' | 'warning' | 'info' {
  if (verdict === 'AC') return 'success'
  if (verdict === 'SE') return 'warning'
  if (verdict) return 'danger'
  return 'info'
}
