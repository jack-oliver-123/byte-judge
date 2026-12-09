import type { DraftProgramView, ProgramReceipt, ValidationLanguage } from '@/types/api'

// FR-12: 校验程序与单个测试数据文件共用 1 MiB 上限，空文件不是程序。
export const MAX_PROGRAM_BYTES = 1024 * 1024
export const PROGRAM_LANGUAGE: ValidationLanguage = 'JAVA_21'

const programKeys = ['language', 'contentDigest', 'byteSize', 'fileName', 'updatedAt'] as const
const receiptKeys = ['language', 'contentDigest', 'byteSize', 'fileName', 'revision'] as const

function isProgramLanguage(value: unknown): value is ValidationLanguage {
  return value === PROGRAM_LANGUAGE
}

function hasOnlyKeys(value: object, keys: readonly string[]): boolean {
  return Object.keys(value).length === keys.length && keys.every((key) => Object.hasOwn(value, key))
}

/**
 * 回执字段严格校验：摘要必须是 64 位小写十六进制，大小必须是 1～1 MiB 的安全整数，
 * 语言必须正好是 JAVA_21。数字型 id 之类的宽松写法一律拒绝，避免把协议漂移当成成功。
 */
function hasProgramFields(value: unknown): boolean {
  const program = value as Partial<DraftProgramView> | null
  return (
    !!program &&
    typeof program === 'object' &&
    isProgramLanguage(program.language) &&
    typeof program.contentDigest === 'string' &&
    /^[0-9a-f]{64}$/.test(program.contentDigest) &&
    typeof program.byteSize === 'number' &&
    Number.isSafeInteger(program.byteSize) &&
    program.byteSize >= 1 &&
    program.byteSize <= MAX_PROGRAM_BYTES &&
    typeof program.fileName === 'string' &&
    program.fileName.length > 0 &&
    program.fileName.length <= 255
  )
}

export function isProgramView(value: unknown): value is DraftProgramView {
  if (!hasProgramFields(value)) return false
  const program = value as DraftProgramView
  return (
    hasOnlyKeys(program, programKeys) &&
    (program.updatedAt === null || program.updatedAt === undefined || typeof program.updatedAt === 'string')
  )
}

export function isProgramList(value: unknown): value is DraftProgramView[] {
  return Array.isArray(value) && value.every(isProgramView)
}

export function isProgramReceipt(value: unknown): value is ProgramReceipt {
  if (!hasProgramFields(value)) return false
  const receipt = value as ProgramReceipt
  return (
    hasOnlyKeys(receipt, receiptKeys) &&
    typeof receipt.revision === 'number' &&
    Number.isSafeInteger(receipt.revision) &&
    receipt.revision >= 0
  )
}

/** 上传前的本地检查；服务端仍会独立执行同一批规则。 */
export function programFileError(file: File | null): string {
  if (!file) return '请选择 Java 21 校验程序文件。'
  if (file.size === 0) return '校验程序不能是空文件。'
  if (file.size > MAX_PROGRAM_BYTES) return '校验程序不得超过 1 MiB。'
  return ''
}

export function formatProgramSize(byteSize: number): string {
  if (byteSize < 1024) return `${byteSize} 字节`
  return `${byteSize} 字节（${(byteSize / 1024).toFixed(1)} KiB）`
}
