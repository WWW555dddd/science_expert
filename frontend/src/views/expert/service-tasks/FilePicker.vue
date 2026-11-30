<template>
  <div>
    <el-upload
      :show-file-list="false"
      :http-request="upload"
      :before-upload="validate"
      :disabled="disabled || busy"
      :accept="acceptedFiles"
    >
      <el-button type="primary" plain :loading="busy" :disabled="disabled">{{ label }}</el-button>
      <template #tip>
        <div class="el-upload__tip">支持 PDF、Word、TXT、Markdown、JPG、PNG，单个文件不超过 10 MB。</div>
      </template>
    </el-upload>
    <p v-if="selected">已提交：{{ selected }}</p>
  </div>
</template>
<script setup>
import { acceptedFiles, uploadError } from './serviceUpload'
import {
  ref
} from 'vue'
import {
  ElMessage
} from 'element-plus'
import {
  uploadDocument
} from '@/api/expert/serviceTask'
const props = defineProps({
  orderId: String,
  purpose: String,
  nodeCode: String,
  previousFileId: String,
  settlementId: [String, Number],
  disabled: Boolean,
  label: {
    type: String,
    default: '选择文件并上传'
  }
})
const emit = defineEmits(['uploaded', 'busy'])
const busy = ref(false),
  selected = ref('')

function validate(file) {
  const reason = uploadError(file)
  if (reason) {
    ElMessage.error(reason)
    return false
  }
  return true
}

async function upload({
  file
}) {
  busy.value = true;
  emit('busy', true)
  try {
    const form = new FormData()
    form.append('file', file);
    form.append('purpose', props.purpose)
    if (props.nodeCode) form.append('nodeCode', props.nodeCode)
    if (props.previousFileId) form.append('previousFileId', props.previousFileId)
    if (props.settlementId) form.append('settlementId', props.settlementId)
    const result = await uploadDocument(props.orderId, form)
    selected.value = result.data.fileName
    emit('uploaded', result.data)
    ElMessage.success('文件已提交')
  } finally {
    busy.value = false;
    emit('busy', false)
  }
}
</script>
