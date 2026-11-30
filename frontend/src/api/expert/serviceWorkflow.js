import request from '@/utils/request'

const coordination = order => `/expert/service/${encodeURIComponent(order)}/coordination`
const issue = (order, id) => `${coordination(order)}/issues/${encodeURIComponent(id)}`
export const getWorkflow = order => request({
  url: `/expert/service/tasks/${encodeURIComponent(order)}/workflow`
})
export const submitIssue = (order, data) => request({
  url: `${coordination(order)}/issues`,
  method: 'post',
  data
})
export const replyToIssue = (order, id, data) => request({
  url: `${issue(order, id)}/reply`,
  method: 'post',
  data
})
export const recordHandover = (order, id, data) => request({
  url: `${issue(order, id)}/handover`,
  method: 'post',
  data
})
export const withdrawIssue = (order, id) => request({
  url: `${issue(order, id)}/withdraw`,
  method: 'post',
  data: {}
})
export const contactIssue = (order, id, data) => request({
  url: `${issue(order, id)}/contacts`,
  method: 'post',
  data
})
export const decideIssue = (order, id, data) => request({
  url: `${issue(order, id)}/decision`,
  method: 'post',
  data
})
export const listServiceTodos = params => request({
  url: '/expert/service/todos',
  params
})
export const serviceTodoCounts = () => request({
  url: '/expert/service/todos/counts'
})
export const readServiceTodo = id => request({
  url: `/expert/service/todos/${encodeURIComponent(id)}/read`,
  method: 'post',
  data: {}
})
export const changeNodeDeadline = (order, node, data) => request({
  url: `/expert/service/${encodeURIComponent(order)}/nodes/${encodeURIComponent(node)}/deadline`,
  method: 'post',
  data
})
