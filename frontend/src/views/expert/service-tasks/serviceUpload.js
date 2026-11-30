export const acceptedFiles = '.pdf,.doc,.docx,.txt,.md,.markdown,.jpg,.jpeg,.png'

export function uploadError(file) {
  if (!file?.size) return '文件为空，请选择有内容的文件'
  if (file.size > 10 * 1024 * 1024) return '单个文件超过 10 MB，请压缩或拆分后上传'
  if (!/\.(pdf|docx?|txt|md|markdown|jpe?g|png)$/i.test(file.name)) {
    return '不支持此扩展名，请选择 PDF、Word、TXT、Markdown、JPG 或 PNG'
  }
  if (file.name.length > 200) return '文件名不能超过 200 个字符，请重命名后上传'
  return ''
}
