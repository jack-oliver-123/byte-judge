/** Convert a local datetime-local value (Asia/Shanghai display timezone) to a UTC ISO instant. */
export function localDateTimeToUtc(value: string): string | undefined {
  if (!value) return undefined
  const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/.exec(value)
  if (!match) return undefined
  const date = new Date(
    Date.UTC(
      Number(match[1]),
      Number(match[2]) - 1,
      Number(match[3]),
      Number(match[4]) - 8,
      Number(match[5]),
    ),
  )
  return Number.isNaN(date.getTime()) ? undefined : date.toISOString()
}
