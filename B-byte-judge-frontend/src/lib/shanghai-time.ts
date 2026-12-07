const localTimeOptions = {
  timeZone: 'Asia/Shanghai',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false,
} as const

const clock = new Intl.DateTimeFormat('zh-CN', localTimeOptions)
const dateAndClock = new Intl.DateTimeFormat('zh-CN', {
  ...localTimeOptions,
  month: '2-digit',
  day: '2-digit',
})

export function formatShanghaiTime(value: Date) {
  return clock.format(value)
}

export function formatShanghaiDateTime(value: Date) {
  return dateAndClock.format(value)
}
