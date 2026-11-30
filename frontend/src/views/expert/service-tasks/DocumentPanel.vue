<template>
  <section>
    <h3>{{ mode === 'process' ? '过程材料与服务记录' : reportHeading }}</h3>
    <div v-if="canUpload" class="upload-area">
      <template v-if="mode === 'process'">
        <el-select v-model="nodeCode" placeholder="选择本人参与的节点" aria-label="材料所属节点">
          <el-option
            v-for="node in ownNodes"
            :key="node.nodeCode"
            :label="node.nodeName"
            :value="node.nodeCode"
          />
        </el-select>
        <el-select v-if="nodeCode" v-model="previousId" aria-label="材料版本">
          <el-option label="提交新文档" value="" />
          <el-option v-for="f in heads" :key="f.fileId" :value="f.fileId"
            :label="'更新 '+f.fileName+'（当前第 '+f.revision+' 版）'" />
        </el-select>
        <FilePicker
          :order-id="task.orderId"
          purpose="PROCESS"
          :node-code="nodeCode"
          :previous-file-id="previousId"
          :disabled="!nodeCode"
          @uploaded="uploaded"
        />
      </template>
    </div>
    <p v-else-if="mode==='process' && expert && !expert.confirmedTime">确认本人任务后可提交文件。</p>
    <ReportPanel
      v-if="mode==='report'"
      ref="report"
      :task="task"
      :target="target"
      :files="files"
      :result-only="task.customerResultOnly"
      @refresh="refresh"
    />
    <el-alert v-if="error" title="文件列表加载失败" type="error" :closable="false">
      <el-button link @click="load">重试</el-button>
    </el-alert>
    <DocumentVersions v-if="mode==='process'" :key="task.orderId+'-'+task.currentUserId" :task="task" :files="visible" />
  </section>
</template>
<script setup>
import {
  computed,
  ref,
  watch
} from 'vue'
import DocumentVersions from './DocumentVersions.vue'
import FilePicker from './FilePicker.vue'
import ReportPanel from './ReportPanel.vue'
import {
  pauseBackgroundSync,
  sameSnapshot
} from './backgroundSync'
import {
  listDocuments
} from '@/api/expert/serviceTask'
const props = defineProps({
  target: Object,
  task: Object,
  mode: String
})
const emit = defineEmits(['refresh'])
const files = ref([]),
  nodeCode = ref(''),
  error = ref(false)
const report = ref(null)
const previousId = ref('')
watch(nodeCode, () => { previousId.value = '' })
const experts = computed(() => (props.task.members || []).filter(m => m.memberStatus === 'ACTIVE' && [
  'LEAD_EXPERT', 'COLLABORATOR'
].includes(m.responsibility)))
const expert = computed(() => experts.value.find(m => m.userId === props.task.currentUserId))
const myRoles = computed(() => (props.task.members || []).filter(m => m.memberStatus === 'ACTIVE' && m
  .userId === props.task.currentUserId).map(m => m.responsibility))
const reportHeading = computed(() => myRoles.value.includes('REPORT_REVIEWER') ? '报告复核' : expert.value ?
  '报告提交' : (props.task.customerResultOnly || myRoles.value.includes('CUSTOMER')) ? '正式服务报告' : '报告记录')
const ownNodes = computed(() => (props.task.nodes || []).filter(n => n.responsibleUserId === props.task
  .currentUserId || n.participantUserIds?.includes(props.task.currentUserId)))
const canUpload = computed(() => !props.task.awaitingHandoff && expert.value?.confirmedTime && !['ARCHIVED',
    'TERMINATED', 'TERMINATED_ARCHIVED'
  ].includes(props.task.executionStatus) &&
  props.mode === 'process')
const visible = computed(() => files.value.filter(f => f.purpose === 'PROCESS'))
const heads = computed(() => {
  const replaced = new Set(visible.value.map(file => file.previousFileId))
  return visible.value.filter(file => file.nodeCode === nodeCode.value && !replaced.has(file.fileId))
})
async function uploaded(file) {
  await refresh()
  previousId.value = file.fileId
}

let sequence = 0

async function load(quiet = false) {
  const current = ++sequence
  const silent = quiet === true
  try {
    const result = await listDocuments(props.task.orderId)
    if (current !== sequence || (silent && pauseBackgroundSync())) return
    if (!silent || !sameSnapshot(files.value, result.data)) files.value = result.data
    error.value = false
  } catch {
    if (current === sequence && !silent) {
      error.value = true;
      files.value = []
    }
  }
}

defineExpose({
  poll: () => Promise.all([load(true), report.value?.poll()])
})

async function refresh() {
  await load();
  emit('refresh')
}

watch(() => props.task, (next, old) => {
  const sameOrder = next.orderId === old?.orderId && next.currentUserId === old?.currentUserId
  if (!sameOrder) {
    previousId.value = ''
    files.value = [];
    error.value = false
  }
  if (!ownNodes.value.some(n => n.nodeCode === nodeCode.value)) nodeCode.value = ownNodes.value[0]
    ?.nodeCode || ''
  load(sameOrder)
}, {
  immediate: true
})
</script>
<style scoped>
.upload-area {
  display: grid;
  gap: 12px;
  margin-bottom: 18px;
}

.upload-area .el-select {
  max-width: 320px;
}
</style>
