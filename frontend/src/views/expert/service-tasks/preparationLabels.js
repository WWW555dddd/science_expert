import {
  normalizedTime,
  periodError
} from './scheduleTime'

export const serviceTypes = {
  SURVEY: '现场查勘',
  CONSULTATION: '咨询服务'
}
export const regions = {
  LOCAL: '本地',
  TRAVEL: '异地'
}
export const states = {
  INTAKE: '待经办受理',
  REVISION: '待需求方修改',
  REJECTED: '需求已拒绝',
  DRAFT: '待申报首次预算',
  REVIEW: '预算待审',
  RETURNED: '首次预算已退回',
  APPROVED: '预算已批准',
  CREATED: '已建单'
}
export const accountLabel = user => user.nick_name && user.user_name && user.nick_name !== user.user_name ?
  user.nick_name + '（' + user.user_name + '）' : user.user_name || user.nick_name
export const decisions = {
  APPROVE: '受理通过',
  RETURN: '退回修改',
  REJECT: '拒绝需求'
}
export const money = value => value == null ? '—' : Number(value).toLocaleString('zh-CN', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2
}) + ' 元'
export const dateText = value => normalizedTime(value).replace('T', ' ') || '—'
export const signedMoney = value => (value > 0 ? '+' : '') + money(value)

export function estimateBasis(item) {
  if (item.code !== 'SERVICE' || !item.basis) return item.basis
  // Earlier snapshots store the unit and quantity in the formula itself.
  return item.basis.replace(/^(\d+(?:\.\d+)?)\s*元\/人天\s*×\s*(\d+)\s*人天$/, '$1 元/人/天 × $2 天（各专家工作天数合计）')
}

export function formatExpertWorkload(row) {
  const quantity = row?.quantity ?? row?.workDays
  if (quantity == null) return '历史未记录'
  return quantity + (row.billingUnit === 'VISIT' ? ' 次' : ' 天')
}

export const validAmount = value => Number.isFinite(value) && value > 0 && value < 1e12
export const positiveInteger = (value, max) => Number.isInteger(value) && value >= 1 && value <= max

export const reportDeliverable = '经复核通过的专家服务报告'

export function editableDemand(demand = {}) {
  const places = demand.locations?.length ? demand.locations : [{level: 'ADDRESS', address: demand.serviceLocation}]
  const groups = demand.workloads?.length ? demand.workloads : [{
    grade: 'GENERAL', unit: 'DAY', people: demand.expertCount ?? 1, quantity: demand.personDays ?? 1
  }]
  return {
    ...demand,
    deliverables: reportDeliverable,
    locations: places.map(place => ({
      ...place, level: 'ADDRESS', areaPath: [...(place.areaPath || [])],
      address: place.level === 'ADDRESS' ? place.address || '' : ''
    })),
    workloads: groups.map(group => ({
      grade: group.grade, people: group.people,
      days: group.unit === 'DAY' && positiveInteger(group.quantity / group.people, 365)
        ? group.quantity / group.people : undefined
    }))
  }
}

export function groupPersonDays(group) {
  return positiveInteger(group.people, 100) && positiveInteger(group.days, 365)
    ? group.people * group.days : null
}

export function demandSubmission(form) {
  const locations = form.locations.map(place => ({...place, address: place.address.trim()}))
  const workloads = form.workloads.map(group => ({
    grade: group.grade, unit: 'DAY', people: group.people, quantity: groupPersonDays(group)
  }))
  return {
    ...form, locations, workloads, deliverables: reportDeliverable,
    serviceLocation: locations.map(place => [...place.areaPath, place.address].join('')).join('、').slice(0, 255),
    expertCount: workloads.reduce((sum, row) => sum + (row.people || 0), 0),
    personDays: workloads.reduce((sum, row) => sum + (row.quantity || 0), 0),
    expectedStart: normalizedTime(form.expectedStart),
    expectedEnd: normalizedTime(form.expectedEnd),
    requestedBudget: form.requestedBudget ?? null,
    budgetReason: undefined
  }
}

export function demandError(d) {
  if (!d.serviceType || !d.region) return '请选择服务类型和地区'
  if (!d.locations.length || d.locations.some(place => !place.address)) return '请填写每一处服务地点的具体地址'
  if (!d.serviceScope?.trim()) return '请填写服务范围'
  const timeError = periodError(d.expectedStart, d.expectedEnd, true)
  if (timeError) return timeError
  if (!positiveInteger(d.expertCount, 100)) return '预计专家人数须为 1 至 100 的整数'
  if (!d.workloads.length || d.workloads.some(w => !w.grade || !positiveInteger(w.people, 100) ||
      !positiveInteger(w.quantity / w.people, 365))) return '请选择职称档位，并按每人 1 至 365 个整天填写'
  if (d.requestedBudget != null && !validAmount(d.requestedBudget)) return '请填写有效的预计总支出'
  return ''
}
