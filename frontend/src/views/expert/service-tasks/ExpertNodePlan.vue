<template>
  <slot :plan="plan" :choices="choices" :busy="busy || confirming" :save-draft="saveDraft" :confirm-plan="confirmPlan" />
  <el-alert v-if="failure && task.visibleSections?.includes('execution')" type="error" title="节点计划加载失败" :closable="false">
    <el-button link @click="load">重新加载</el-button>
  </el-alert>
  <section v-if="plan && (activeKey === 'plan' || step)" class="node-editor">
    <template v-if="activeKey === 'plan'">
      <h4>专家确定节点计划</h4>
      <p>{{ plan.status === 'PENDING' ? '在流程图上选择本单需要的节点，并填写负责人和截止时间。' : '执行计划已定稿' }} · {{ plan.templateVersion }}</p>
      <p v-if="plan.canPlan && plan.status === 'CONFIRMED'">点击图中尚未选用的节点，可以补选符合执行顺序的步骤。</p>
      <p v-for="c in plan.cancellations" :key="c.node_code">已取消{{ choices.find(n => n.code === c.node_code)?.name }} · {{ c.reason }} · {{ c.cancelled_at }}</p>
    </template>
    <template v-else>
      <h4>{{ step.name }} · {{ step.required ? '必选' : '可选' }}</h4>
      <el-form v-if="plan.canPlan && !step.cancelled && (plan.status === 'PENDING' || !step.selected)" label-position="top">
        <el-button v-if="!step.required && plan.status === 'PENDING'" @click="selectStep(step)">{{ step.selected ? '移出计划' : '选用节点' }}</el-button>
        <template v-if="step.selected || plan.status !== 'PENDING'">
          <div class="node-fields">
            <el-form-item label="负责专家"><el-select v-model="step.responsibleUserId" :aria-label="step.name+'负责专家'">
              <el-option v-for="m in experts" :key="m.memberId" :label="m.displayName || m.expertId" :value="m.userId"/>
            </el-select></el-form-item>
            <el-form-item label="其他参与专家"><el-select v-model="step.participantUserIds" multiple clearable>
              <el-option v-for="m in experts.filter(m => m.userId !== step.responsibleUserId)" :key="m.memberId" :label="m.displayName || m.expertId" :value="m.userId"/>
            </el-select></el-form-item>
            <el-form-item label="截止时间"><NodeDeadlinePicker v-model="step.plannedEnd" :start="task.plannedStart" :end="task.plannedEnd" :node-name="step.name"/></el-form-item>
          </div>
          <el-button v-if="plan.status === 'CONFIRMED'" type="primary" :loading="busy" @click="supplement">确认补选</el-button>
        </template>
      </el-form>
      <template v-else-if="row">
        <p>负责专家：{{ experts.find(m => m.userId === row.responsibleUserId)?.displayName || row.responsibleUserId }} · 截止 {{ row.plannedEnd?.replace('T',' ') }} · 进度 {{ row.progressPercent }}%</p>
        <p v-if="row.paused">本节点已暂停，恢复后可继续登记进度。</p>
        <p v-if="row.confirmationPending">专家交接待确认，当前负责人继续有效。</p>
        <p v-if="row.latestSummary">{{ row.latestSummary }}</p>
        <el-button link type="primary" @click="emit('execute',row)">查看执行与材料</el-button>
        <el-button v-if="plan.canPlan && !step.required && row.nodeStatus === 'PENDING'" link :disabled="busy" @click="cancel">取消此节点</el-button>
      </template>
      <p v-else-if="step.cancelled">取消原因：{{ step.cancelled.reason }}</p>
      <p v-else>{{ step.selected ? '已选用，待计划定稿。' : '本单尚未选用。' }}</p>
    </template>
  </section>
</template>
<script setup>
import {
  ref,
  computed,
  watch,
  onBeforeUnmount
} from 'vue'
import request from '@/utils/request'
import {
  ElMessageBox
} from 'element-plus'
import NodeDeadlinePicker from './NodeDeadlinePicker.vue'
const props = defineProps({
  task: Object,
  experts: Array,
  activeKey: String,
  planStage: String
})
const emit = defineEmits(['changed', 'plan', 'execute'])
const plan = ref(null),
  choices = ref([]),
  busy = ref(false),
  confirming = ref(false),
  failure = ref(false)
const base = computed(() => '/expert/service/tasks/' + encodeURIComponent(props.task.orderId) + '/node-plan')
const step = computed(() => choices.value.find(n => props.activeKey === 'node:' + n.code))
const row = computed(() => props.task.nodes?.find(n => n.nodeCode === step.value?.code))
let sequence = 0
onBeforeUnmount(() => { sequence++ })
async function load() {
  const id = ++sequence
  if (!props.task.visibleSections?.includes('execution')) return
  try {
    const {
      data
    } = await request({
      url: base.value
    })
    if (id !== sequence) return
    failure.value = false
    plan.value = data
    choices.value = data.templates.map(t => {
      const saved = data.draft?.find(n => n.nodeCode === t.code)
      return {
        ...t,
        selected: data.status === 'PENDING' ? t.required || !!saved : data.selectedCodes.includes(t.code),
        cancelled: data.cancellations?.find(c => c.node_code === t.code),
        responsibleUserId: saved?.responsibleUserId ?? (props.experts.length === 1 ? props.experts[0]
          .userId : null),
        participantUserIds: saved?.participantUserIds || [],
        plannedEnd: saved?.plannedEnd || props.task.plannedEnd
      }
    })
    emit('plan', data)
  } catch {
    if (id === sequence) failure.value = true
  }
}
watch([() => props.task.orderId, () => props.task.visibleSections?.includes('execution')], () => {
  plan.value = null;
  choices.value = [];
  failure.value = false;
  emit('plan', null);
  load()
}, {
  immediate: true
})
watch([() => props.planStage, () => props.task.executionStatus, () => props.task.awaitingHandoff,
  () => props.task.nodes?.map(node => node.nodeCode).join(',')
], (current, previous) => {
  if (plan.value && current.some((value, i) => value !== previous[i])) load()
})

function selectStep(n) {
  if (plan.value?.canPlan && plan.value.status === 'PENDING' && !n.required) n.selected = !n.selected
}

function payload(n) {
  return {
    nodeCode: n.code,
    responsibleUserId: n.responsibleUserId,
    participantUserIds: n.participantUserIds.filter(id => id !== n.responsibleUserId),
    plannedEnd: n.plannedEnd
  }
}
async function change(url, method, data) {
  if (busy.value) return
  busy.value = true
  try {
    await request({
      url,
      method,
      data
    })
    await load()
    emit('changed')
  } finally {
    busy.value = false
  }
}

function planPayload(nodes) {
  return {
    templateVersion: plan.value.templateVersion,
    nodes: nodes.map(payload)
  }
}

const canSubmit = computed(() => plan.value?.canPlan && plan.value.status === 'PENDING' && !busy.value && !confirming.value)

function saveDraft() {
  if (!canSubmit.value) return
  return change(base.value + '/draft', 'put', planPayload(choices.value.filter(n => n.selected)))
}

async function confirmPlan() {
  if (!canSubmit.value) return
  const selected = choices.value.filter(n => n.selected)
  const data = planPayload(selected)
  const version = sequence
  const url = base.value
  confirming.value = true
  try {
    await ElMessageBox.confirm(
      `本单共选用 ${selected.length} 个执行节点：${selected.map(n => n.name).join(' → ')}。确认后将按此计划执行。`,
      '确认整个计划',
      { confirmButtonText: '确认定稿', cancelButtonText: '返回修改', closeOnClickModal: false }
    )
  } catch {
    return
  } finally {
    confirming.value = false
  }
  if (version === sequence && url === base.value && canSubmit.value) {
    await change(url, 'post', data)
  }
}

function supplement() {
  return change(base.value + '/supplements', 'post', payload(step.value))
}
async function cancel() {
  const node = step.value
  let answer
  try {
    answer = await ElMessageBox.prompt('请说明取消原因', '取消' + node.name, {
      inputValidator: v => !!v?.trim() || '请填写原因'
    })
  } catch {
    return
  }
  await change(base.value + '/' + node.code + '/cancel', 'post', {
    reason: answer.value.trim()
  })
}
</script>
<style scoped>
.node-editor {
  margin: 12px 0;
  padding: 16px;
  border: 1px solid var(--el-border-color);
  border-radius: 8px
}

.node-editor h4 {
  margin: 0 0 12px
}

.node-fields {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 12px;
  margin-top: 14px
}
</style>
