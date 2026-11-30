// Service times are calendar values in Beijing. Compare the same wall clock even on another device.
export function preciseTime(value) {
  const text = String(value ?? '').trim().replace(' ', 'T')
  if (/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(text)) return text + ':00'
  return text.replace(/(\.\d*?)0+$/, '$1').replace(/\.$/, '')
}

export const normalizedTime = value => preciseTime(value).slice(0, 19)

export function firstSelectableSecond(value) {
  const time = preciseTime(value)
  if (!time.includes('.')) return time
  const whole = normalizedTime(time)
  const milliseconds = Date.parse(whole + 'Z')
  return Number.isFinite(milliseconds) ? new Date(milliseconds + 1000).toISOString().slice(0, 19) : whole
}

export const displayTime = value => normalizedTime(value).replace('T', ' ')
export const beijingNow = () => new Date(Date.now() + 8 * 3600000).toISOString().slice(0, 19)
export const calendarDate = value => normalizedTime(value).slice(0, 10)
export const displayDate = value => calendarDate(value)

export function dateRangeError(start, end, required = false) {
  if (required && (!start || !end)) return '请选择工作日期'
  if ((start && !/^\d{4}-\d{2}-\d{2}$/.test(calendarDate(start)))
    || (end && !/^\d{4}-\d{2}-\d{2}$/.test(calendarDate(end)))) return '请选择有效的工作日期'
  if (start && end && calendarDate(end) < calendarDate(start)) return '工作结束日期不能早于开始日期'
  return ''
}

export function outsideDateRange(start, end, demandStart, demandEnd) {
  const lower = calendarDate(demandStart)
  const upper = calendarDate(demandEnd)
  return [start, end].map(calendarDate)
    .some(date => date && ((lower && date < lower) || (upper && date > upper)))
}

export function dateRangeExpired(end, now = beijingNow()) {
  return !!end && calendarDate(end) < calendarDate(now)
}

export function outsideDemandPeriod(start, end, demandStart, demandEnd) {
  const lower = preciseTime(demandStart),
    upper = preciseTime(demandEnd)
  return [start, end].map(preciseTime).some(time => time && ((lower && time < lower) || (upper && time >
    upper)))
}

export function localDate(value) {
  const text = normalizedTime(value)
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/.test(text)) return null
  const date = new Date(text)
  if (Number.isNaN(date.getTime())) return null
  const parts = [date.getFullYear(), date.getMonth() + 1, date.getDate(), date.getHours(), date.getMinutes(),
    date.getSeconds()
  ]
  return parts.every((part, i) => part === Number(text.match(/\d+/g)[i])) ? date : null
}

function validCalendarTime(value) {
  const time = normalizedTime(value)
  const date = new Date(time + 'Z')
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 19) === time
}

export function periodError(start, end, required = false) {
  if (required && (!start || !end)) return '请填写服务计划开始和结束时间'
  if ((start && !validCalendarTime(start)) || (end && !validCalendarTime(end))) return '请填写有效的服务计划时间'
  if (start && end && normalizedTime(end) <= normalizedTime(start)) return '服务计划结束必须晚于服务计划开始'
  return ''
}

export function nodeTimeError(value, start, end, name = '未命名', required = false, future = false) {
  const label = `节点「${name}」`
  if (!value) return required ? `${label}请填写节点截止时间` : ''
  if (!validCalendarTime(value)) return `${label}截止时间格式不正确`
  if (!start || !end) return `${label}设置截止时间前，请先填写完整的服务计划时间`
  if (normalizedTime(value) < normalizedTime(start) || normalizedTime(value) > normalizedTime(end))
  return `${label}截止时间须在 ${displayTime(start)} 至 ${displayTime(end)} 之间`
  if (future && normalizedTime(value) <= beijingNow()) return `${label}截止时间必须晚于当前时间，请重新安排`
  return ''
}
