import request from '@/utils/request'

const base = order => `/expert/service/${encodeURIComponent(order)}/feedback`
export const getFeedback = order => request({ url: base(order), method: 'get' })
export const recordResult = (order, data) => request({ url: base(order) + '/results', method: 'post', data })
export const submitRating = (order, data) => request({ url: base(order) + '/ratings', method: 'post', data })

const act = (order, id, action, data) => request({
  url: `${base(order)}/ratings/${encodeURIComponent(id)}/${action}`, method: 'post', data
})

export const reviewRating = (order, id, data) => act(order, id, 'review', data)
export const submitAppeal = (order, id, data) => act(order, id, 'appeals', data)
export const resolveAppeal = (order, id, data) => act(order, id, 'appeal-decision', data)
