import request from '@/utils/request'

const base = '/expert/service/preparations'
export const preparations = params => request({
  params,
  url: base
})
export const options = () => request({
  url: base + '/options'
})
export const availableExperts = (serviceStart, serviceEnd, preparationId, includeUnavailable = false) => request({
  url: base + '/available-experts',
  params: { serviceStart, serviceEnd, preparationId, includeUnavailable }
})
export const financeQueueAccess = () => request({
  url: base + '/finance-queue-access'
})
export const detail = id => request({
  url: base + '/' + encodeURIComponent(id)
})
export const orderDetail = order => request({
  url: base + '/order/' + encodeURIComponent(order)
})
export const nextNumber = () => request({
  url: base + '/next-number'
})
export const create = data => request({
  url: base,
  method: 'post',
  data,
  handleBusinessCodes: [409],
  headers: {
    repeatSubmit: false
  }
})
export const invitations = () => request({
  url: base + '/invitations'
})
export const replyInvitation = (id, invitation, data) => request({
  url: `${base}/${encodeURIComponent(id)}/invitations/${encodeURIComponent(invitation)}/reply`,
  method: 'post',
  data,
  headers: {
    repeatSubmit: false
  }
})
export const cancelInvitation = (id, invitation, data) => request({
  url: `${base}/${encodeURIComponent(id)}/invitations/${encodeURIComponent(invitation)}/cancel`,
  method: 'post',
  data
})
export const act = (id, action, data) => request({
  url: base + '/' + encodeURIComponent(id) + '/' + action,
  method: 'post',
  data,
  handleBusinessCodes: [409],
  headers: {
    repeatSubmit: false
  }
})
export const estimateArrangement = (id, arrangement) => request({
  url: base + '/' + encodeURIComponent(id) + '/estimate',
  method: 'post',
  data: arrangement,
  headers: {
    repeatSubmit: false
  }
})

export function submitDemandWithFiles(id, payload, files) {
  const data = new FormData()
  data.append('payload', new Blob([JSON.stringify(payload)], {
    type: 'application/json'
  }))
  for (const file of files) data.append('files', file)
  return request({
    url: id ? base + '/' + encodeURIComponent(id) + '/resubmit' : base,
    method: 'post',
    data,
    headers: {
      'Content-Type': 'multipart/form-data',
      repeatSubmit: false
    },
    handleBusinessCodes: [409]
  })
}

export async function downloadDemandAttachment(id, version, file) {
  const data = await request({
    url: base + '/' + encodeURIComponent(id) + '/versions/' + version + '/attachments/' +
      encodeURIComponent(file.fileId),
    responseType: 'blob'
  })
  if (data.type?.includes('json')) {
    const {
      ElMessage
    } = await import('element-plus')
    ElMessage.error(JSON.parse(await data.text()).msg || '附件下载失败')
    return
  }
  const {
    saveAs
  } = await import('file-saver')
  saveAs(data, file.fileName)
}
