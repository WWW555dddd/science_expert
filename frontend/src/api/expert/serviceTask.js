import request from '@/utils/request'

const base = '/expert/service/tasks'
export const listTasks = params => request({
  url: base,
  params
})
export const getTask = id => request({
  url: base + '/' + encodeURIComponent(id)
})
export const confirmTask = id => request({
  url: base + '/' + id + '/confirm',
  method: 'post'
})
export const updateProgress = (id, data) => request({
  url: base + '/' + id + '/progress',
  method: 'post',
  data
})
export const archiveTask = id => request({
  url: base + '/' + id + '/archive',
  method: 'post'
})
export const listDocuments = id => request({
  url: `${base}/${id}/documents`
})
export const compareDocuments = (id, before, after) => request({
  url: `${base}/${id}/documents/compare`,
  params: { before, after },
  timeout: 120000
})

export async function previewDocument(id, fileId) {
  const blob = await request({ url: `${base}/${id}/documents/${fileId}/preview`, responseType: 'blob', timeout: 120000 })
  if (blob.type?.includes('json')) {
    const error = JSON.parse(await blob.text())
    throw new Error(error.msg || '预览失败')
  }
  return blob
}

export const uploadDocument = (id, data) => request({
  url: `${base}/${id}/documents`,
  method: 'post',
  data,
  headers: {
    'Content-Type': 'multipart/form-data',
    repeatSubmit: false
  },
  timeout: 120000
})

export async function downloadDocument(id, fileId, name) {
  if (!name) name = (await listDocuments(id)).data.find(file => file.fileId === fileId)?.fileName || '服务凭证'
  const data = await request({
    url: `${base}/${id}/documents/${fileId}/download`,
    responseType: 'blob',
    timeout: 120000
  })
  if (data.type?.includes('json')) {
    const error = JSON.parse(await data.text())
    const {
      ElMessage
    } = await import('element-plus')
    ElMessage.error(error.msg || '下载失败')
    return
  }
  const url = URL.createObjectURL(data)
  const link = document.createElement('a')
  link.href = url;
  link.download = name;
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export const submitReport = (id, data) => request({
  url: `${base}/${id}/reports/submit`,
  method: 'post',
  data
})
export const reviewReport = (id, data) => request({
  url: `${base}/${id}/reports/review`,
  method: 'post',
  data
})

export const resultReply = (id, data) => request({
  url: base + "/" + id + "/result-reply",
  method: "post",
  data
})
export const getReportFacts = id => request({
  url: `${base}/${id}/reports`
})
export const markNoService = (id, data) => request({
  url: base + "/" + id + "/feedback/service-evidence",
  method: "post",
  data
})
