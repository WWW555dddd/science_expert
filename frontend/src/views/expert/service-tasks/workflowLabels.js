const kinds = {
  DELAY: '延期申请',
  WITHDRAWAL: '退出申请',
  LATE_START: '到期未启动',
  OVERDUE: '节点超期',
  STALLED: '进度停滞',
  UNRESPONSIVE: '联系回复超时',
  SCOPE_CHANGE: '范围变更'
}
const statuses = {
  PENDING: '待核实',
  CONTACTED: '联系核实中',
  VERIFIED: '已核实',
  WITHDRAWN: '已撤回',
  CONTINUED: '继续执行',
  ADJUSTED: '已调整计划',
  PAUSED: '暂停等待',
  RESUMED: '已恢复',
  REPLACING: '重新安排中',
  AWAITING_ADJUSTMENT: '等待安排调整',
  REQUESTED: '待接续方案',
  PROPOSED: '待确认交接',
  CONFIRMING: '交接确认中',
  HANDOFF_CONFIRMING: '交接确认中',
  HANDED_OVER: '已完成交接',
  TERMINATED: '已终止',
  RESOLVED: '已办结',
  CLOSED: '已办结',
  CANCELLED: '已取消',
  RESOLVED_BY_HANDOFF: '随交接办结'
}
export const issueKind = kind => kinds[kind] || kind
const executionStates = {
  WAIT_CONFIRM: '待专家启动',
  IN_PROGRESS: '执行中',
  COMPLETED: '执行已完成',
  PAUSED: '执行已暂停',
  CONFIRMING: '交接确认中',
  TERMINATED: '执行已终止',
  ARCHIVED: '工单已归档',
  TERMINATED_ARCHIVED: '终止后已归档'
}
export const executionLabel = status => executionStates[status] || status || '—'

export function memberLabel(member, members, fallback) {
  const name = member?.displayName?.trim()
  if (!name) return fallback
  const duplicate = members.some(other => other.userId !== member.userId && other.displayName?.trim() === name)
  return duplicate ? name + '（账号 ' + member.userId + '）' : name
}

export const issueStatus = status => ({
  RESUME_PENDING: '恢复待安排回执',
  STALE: '方案需刷新',
  CANCEL_PENDING: '等待取消回执',
  ...statuses
})[status] || status
export const issueClosed = status => ['WITHDRAWN', 'CONTINUED', 'ADJUSTED', 'RESUMED', 'HANDED_OVER',
  'TERMINATED', 'RESOLVED', 'CLOSED', 'CANCELLED', 'RESOLVED_BY_HANDOFF'
].includes(status)
const latestDecision = issue => [...(issue.events || [])].reverse().find(event => ['CONTINUE', 'RESUME',
  'ADJUST', 'PAUSE', 'REPLACE', 'TERMINATE'
].includes(event.eventType))?.eventType

export function exceptionSteps(issue) {
  if (issue.status === 'WITHDRAWN') return ['提出申请', '申请已撤回']
  if (issue.status === 'CANCELLED' || issue.caseStatus === 'CANCELLED') return ['待核实', '经办决定', '重排已取消']
  if (issue.status === 'TERMINATED') return ['待核实', '经办决定', '终止服务']
  if (['PAUSED', 'RESUMED'].includes(issue.status) || latestDecision(issue) === 'RESUME') return ['待核实', '经办决定',
    '暂停等待', '恢复执行'
  ]
  if (latestDecision(issue) === 'CONTINUE' || issue.status === 'CONTINUED') return ['待核实', '经办决定', '继续原安排']
  if (issue.caseId || issue.kind === 'WITHDRAWAL') return ['待核实', '经办决定', '待重排方案', '确认交接', '接续执行']
  return ['待核实', '经办决定', '等待安排生效', '继续执行']
}

export function issueStep(issue) {
  if (issueClosed(issue.status)) return exceptionSteps(issue).length - 1
  if (['CONFIRMING', 'HANDOFF_CONFIRMING', 'PROPOSED'].includes(issue.caseStatus || issue.status)) return 3
  if (['REPLACING', 'REQUESTED', 'PAUSED', 'AWAITING_ADJUSTMENT', 'RESUME_PENDING'].includes(issue.status))
    return 2
  return ['CONTACTED', 'VERIFIED'].includes(issue.status) ? 1 : 0
}
