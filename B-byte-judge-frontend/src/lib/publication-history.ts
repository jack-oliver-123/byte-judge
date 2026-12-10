import { reactive } from 'vue'

/**
 * 本次会话里「已确认发布过」的题目集合。
 *
 * 列表接口 `ProblemSummaryView` 不返回 `everPublished`，下架后的题目在列表里与从未发布的草稿
 * 同为 `DRAFT`，前端只能凭已经读到的证据把它标成「已下架」：
 * - 详情/编辑页读到 `everPublished = true`；
 * - 列表行状态本身是 `PUBLISHED`；
 * - 本次会话成功下架过该题。
 *
 * `everPublished` 只在首次发布时由 0 变 1（规格 006 §2.2），只增不减，所以这个缓存不需要失效；
 * 它是「已知为真」的旁证，不会把没发布过的题目标成已下架。
 */
const history = reactive(new Set<string>())

export function rememberPublished(problemId: string): void {
  history.add(problemId)
}

export function hasPublishedHistory(problemId: string): boolean {
  return history.has(problemId)
}

/** 退出登录或切换账号时清空，避免把上一个会话的结论带到新会话。 */
export function clearPublicationHistory(): void {
  history.clear()
}
