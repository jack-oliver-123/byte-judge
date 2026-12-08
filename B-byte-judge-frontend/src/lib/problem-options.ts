import type { ArtifactKind } from '@/api/problems'
import type { ProblemSummary } from '@/types/api'

type Difficulty = NonNullable<ProblemSummary['difficulty']>

export const difficultyLabels: Record<Difficulty, string> = {
  EASY: '简单',
  MEDIUM: '中等',
  HARD: '困难',
}

export const unsetDifficultyLabel = '未设置'

export function isProblemDifficulty(value: unknown): value is Difficulty {
  return typeof value === 'string' && Object.hasOwn(difficultyLabels, value)
}

export function displayDifficulty(value: unknown) {
  return isProblemDifficulty(value) ? difficultyLabels[value] : unsetDifficultyLabel
}

export const artifactKindLabels: Record<ArtifactKind, string> = {
  SAMPLE_INPUT: '样例输入',
  SAMPLE_OUTPUT: '样例期望输出',
  HIDDEN_INPUT: '隐藏输入',
  HIDDEN_OUTPUT: '隐藏期望输出',
}

export function isArtifactKind(value: unknown): value is ArtifactKind {
  return typeof value === 'string' && Object.hasOwn(artifactKindLabels, value)
}
