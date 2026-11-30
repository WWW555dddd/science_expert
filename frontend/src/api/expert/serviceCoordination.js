import request from '@/utils/request'

function path(orderId) {
  return `/expert/service/${encodeURIComponent(orderId)}/coordination`
}

export function getCoordination(orderId) {
  return request({
    url: path(orderId),
    method: 'get'
  })
}

export function verifyException(orderId, data) {
  return request({
    url: `${path(orderId)}/cases`,
    method: 'post',
    data
  })
}

export function continueService(orderId, caseId, data) {
  return request({
    url: `${path(orderId)}/cases/${encodeURIComponent(caseId)}/continue`,
    method: 'post',
    data
  })
}

export function requestReplacement(orderId, caseId) {
  return request({
    url: `${path(orderId)}/cases/${encodeURIComponent(caseId)}/request`,
    method: 'post'
  })
}

export function confirmHandoff(orderId, caseId, data) {
  return request({
    url: `${path(orderId)}/cases/${encodeURIComponent(caseId)}/handoff`,
    method: 'post',
    data
  })
}

export function cancelReplacement(orderId, caseId) {
  return request({
    url: `${path(orderId)}/cases/${encodeURIComponent(caseId)}/cancel`,
    method: 'post',
    data: {}
  })
}

export function successorChoices(order) {
  return request({
    url: path(order) + '/successors',
    method: 'get'
  })
}

export function inviteSuccessor(order, id, userId) {
  return request({
    url: path(order) + '/cases/' + encodeURIComponent(id) + '/invite',
    method: 'post',
    data: {
      userId
    }
  })
}

export const replacementInvitations = () => request({
  url: '/expert/service/replacement-invitations'
})
export const replyReplacement = (order, id, data) => request({
  url: '/expert/service/' + encodeURIComponent(order) + '/replacement-invitations/' + encodeURIComponent(
    id) + '/reply',
  method: 'post',
  data
})
