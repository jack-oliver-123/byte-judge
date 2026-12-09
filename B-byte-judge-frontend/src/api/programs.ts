import { request } from '@/api/http'
import { PROGRAM_LANGUAGE, isProgramReceipt } from '@/api/program-payload'
import type { ProgramReceipt } from '@/types/api'

// 后端按语言寻址校验程序：槽位在路径里，语言与 expectedRevision 走查询参数，正文只有 file。
function programPath(id: string, expectedRevision: number): string {
  const query = new URLSearchParams({
    language: PROGRAM_LANGUAGE,
    expectedRevision: String(expectedRevision),
  })
  return `/admin/problems/${id}/draft/program?${query}`
}

function programBody(file: File): FormData {
  const body = new FormData()
  body.set('file', file)
  return body
}

/** 首次上传。槽位已满时后端显式拒绝，不会静默覆盖。 */
export function uploadProgram(
  id: string,
  file: File,
  expectedRevision: number,
  headers: Record<string, string>,
): Promise<ProgramReceipt> {
  return request(
    programPath(id, expectedRevision),
    { method: 'POST', body: programBody(file), headers, signal: AbortSignal.timeout(30000) },
    isProgramReceipt,
  )
}

/** 替换已存在程序的字节；语言与槽位保持不变。 */
export function replaceProgram(
  id: string,
  file: File,
  expectedRevision: number,
  headers: Record<string, string>,
): Promise<ProgramReceipt> {
  return request(
    programPath(id, expectedRevision),
    { method: 'PUT', body: programBody(file), headers, signal: AbortSignal.timeout(30000) },
    isProgramReceipt,
  )
}

/** 删除当前语言的程序并释放槽位，返回被删程序的元数据与新修订号。 */
export function deleteProgram(
  id: string,
  expectedRevision: number,
  headers: Record<string, string>,
): Promise<ProgramReceipt> {
  return request(
    programPath(id, expectedRevision),
    { method: 'DELETE', headers, signal: AbortSignal.timeout(30000) },
    isProgramReceipt,
  )
}
