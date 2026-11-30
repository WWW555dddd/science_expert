import request from '@/utils/request'

const base = '/expert/service'
const taskUrl = id => base + '/tasks/' + encodeURIComponent(id)
const post = (url, data) => request({ url, method: 'post', data })

export const financeDetails = id => request({ url: taskUrl(id) + '/finance', method: 'get' })
export const requestBudget = (id, data) => post(taskUrl(id) + '/budgets', data)
export const reviewBudget = (id, budgetId, data) => post(taskUrl(id) + '/budgets/' + encodeURIComponent(budgetId) + '/review', data)
export const submitExpense = (id, data) => post(taskUrl(id) + '/expenses', data)
export const precheckExpense = (id, claimId, data) =>
  post(taskUrl(id) + '/expenses/' + encodeURIComponent(claimId) + '/precheck', data)
export const reviewExpense = (id, claimId, data) =>
  post(taskUrl(id) + '/expenses/' + encodeURIComponent(claimId) + '/review', data)
