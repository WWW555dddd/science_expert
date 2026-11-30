<template>
  <section v-if="business || details.cases?.length" class="coordination">
    <header>
      <h3>异常核实与交接</h3>
      <el-button v-if="business && openNodes.length" size="small" type="primary" plain @click="newCase()">登记其他异常</el-button>
    </header>
    <el-table ref="caseTable" row-key="caseId" :data="details.cases" empty-text="暂无已核实异常">
      <el-table-column type="expand" width="42">
        <template #default="{ row }">
          <dl>
            <template
              v-for="file in (details.manifest || []).filter(x => x.caseId === row.caseId)"
              :key="file.fileId"
            >
              <dt>交接材料 · {{ nodeName(file.nodeCode) }}</dt>
              <dd><el-button
                  link
                  type="primary"
                  @click="downloadDocument(task.orderId,file.fileId,file.fileName)"
                >{{ file.fileName }} · {{ file.fileVersion }}</el-button> 上传人 {{ file.author }} · {{ time(file.createdTime) }}</dd>
            </template>
            <dt :data-case-id="row.caseId">联系记录</dt>
            <dd>{{ row.contact }}</dd>
            <dt>核实事实</dt>
            <dd>{{ row.facts }}</dd>
            <dt>已完成工作及材料</dt>
            <dd>{{ row.completedWork }}</dd>
            <dt>剩余工作</dt>
            <dd>{{ row.remainingWork }}</dd>
            <dt>核实人及时间</dt>
            <dd>{{ row.verifiedBy }} · {{ time(row.createdTime) }}</dd>
            <template v-if="row.attempts">
              <dt>重排请求</dt>
              <dd>已记录 {{ row.attempts }} 次安排响应 · {{ row.deliveryNote }}</dd>
            </template>
            <template v-if="row.planId">
              <dt>接续方案</dt>
              <dd>{{ row.planId }} · 分工 {{ row.divisionVersion }} · {{ row.successorExpertId }}</dd>
            </template>
            <template v-if="row.decision">
              <dt>经办决定</dt>
              <dd>{{ row.decision }} <span v-if="row.revisedEnd">· 新期限 {{ time(row.revisedEnd) }}</span></dd>
            </template>
          </dl>
        </template>
      </el-table-column>
      <el-table-column label="执行节点" min-width="108">
        <template #default="{ row }">{{ nodeName(row.nodeCode) }}</template>
      </el-table-column>
      <el-table-column label="异常类型" min-width="95">
        <template #default="{ row }">{{ label(reasonNames, row.reason) }}</template>
      </el-table-column>
      <el-table-column label="处置状态" min-width="120">
        <template #default="{ row }">{{ label(caseNames, row.status) }}</template>
      </el-table-column>
      <el-table-column v-if="business" label="办理" min-width="195">
        <template #default="{ row }">
          <el-button v-if="isOpen(row)" link type="primary" @click="act('continue', row)">继续或调整计划</el-button>
          <el-button
            v-if="['VERIFIED','REQUESTED','STALE'].includes(row.status) && details.localArrangement"
            link
            type="primary"
            @click="chooseSuccessor(row)"
          >选择接续专家</el-button>
          <el-button
            v-if="['VERIFIED','STALE'].includes(row.status) && !details.localArrangement"
            link
            type="primary"
            @click="act('request',row)"
          >决定更换专家</el-button>
          <el-button v-if="row.status === 'PROPOSED'" link type="primary" @click="act('handoff',row)">确认交接</el-button>
          <el-button
            v-if="['REQUESTED','INVITED','PROPOSED','STALE'].includes(row.status)"
            link
            @click="cancelPlan(row)"
          >取消本次重排</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-dialog v-model="visible" :title="titles[mode]" width="min(540px, 94vw)" append-to-body>
      <el-form label-position="top" @submit.prevent>
        <template v-if="mode === 'verify'">
          <el-form-item label="执行节点" required>
            <el-select v-model="form.nodeCode">
              <el-option v-for="n in openNodes" :key="n.nodeCode" :label="n.nodeName" :value="n.nodeCode" />
            </el-select>
          </el-form-item>
          <el-form-item label="异常类型" required>
            <el-select v-model="form.reason">
              <el-option v-for="(v,k) in reasonNames" :key="k" :label="v" :value="k" />
            </el-select>
          </el-form-item>
          <el-form-item v-for="[key, caption] in evidenceFields" :key="key" :label="caption" required>
            <el-input v-model="form[key]" type="textarea" :rows="2" maxlength="1000" />
          </el-form-item>
        </template>
        <template v-else-if="mode === 'continue' || mode === 'handoff'">
          <p v-if="mode === 'handoff'">{{ selected.successorExpertId }} 将按方案 {{ selected.planId }} 接手专家 {{ selected.originalUserId }} 的全部未完成节点。</p>
          <div v-if="mode === 'handoff'">
            <strong>交接材料</strong>
            <p v-if="!handoffFiles.length">当前涉及节点没有已上传的过程材料。</p>
            <p v-for="file in handoffFiles" :key="file.fileId"><el-button
                link
                type="primary"
                @click="downloadDocument(task.orderId,file.fileId,file.fileName)"
              >{{ file.fileName }} · 版本 {{ file.fileVersion }}</el-button> · {{ nodeName(file.nodeCode) }}</p>
          </div>
          <el-form-item :label="mode === 'handoff' ? '材料与剩余工作交接确认' : '经办决定与后续安排'" required>
            <el-input v-model="form.note" type="textarea" :rows="3" maxlength="1000" />
          </el-form-item>
          <el-form-item v-if="mode === 'continue'" label="撤销退出时的继续服务事实">
            <el-input v-model="form.continuedServiceFact" maxlength="1000" />
          </el-form-item>
        </template>
        <template v-else-if="mode === 'invite'">
          <p>接续工作：{{ selected.remainingWork }}</p>
          <el-form-item label="受邀专家" required>
            <el-select v-model="form.successorUserId" filterable aria-label="受邀专家">
              <el-option
                v-for="u in choices"
                :key="u.userId"
                :value="u.userId"
                :label="u.realName+' ('+u.expertId+')'"
              />
            </el-select>
          </el-form-item>
          <p>专家在「我的邀请」回复。接受后，请核对材料并确认交接。</p>
        </template>
        <template v-else-if="mode === 'request'">
          <p>将向安排服务提交专家 {{ selected.originalUserId }} 的核实记录、已完成工作和剩余事项。收到方案后由经办确认交接。</p>
          <p>剩余事项：{{ selected.remainingWork }}</p>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="!ready" @click="save">{{ titles[mode] }}</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
import {
  downloadDocument
} from '@/api/expert/serviceTask'
import {
  computed,
  ref,
  watch,
  nextTick
} from 'vue'
import {
  ElMessage,
  ElMessageBox
} from 'element-plus'
import {
  successorChoices,
  inviteSuccessor,
  confirmHandoff,
  continueService,
  requestReplacement,
  verifyException,
  cancelReplacement
} from '@/api/expert/serviceCoordination'

const props = defineProps({
  task: {
    type: Object,
    required: true
  },
  target: Object,
  details: {
    type: Object,
    required: true
  }
})
const emit = defineEmits(['refresh'])
const reasonNames = {
  LATE_START: '到期未启动',
  OVERDUE: '节点超期',
  STALLED: '进度停滞',
  UNRESPONSIVE: '持续未响应',
  WITHDRAWAL: '中途退出',
  SCOPE_CHANGE: '范围变更'
}
const caseNames = {
  VERIFIED: '已核实待处置',
  REQUESTED: '待安排',
  INVITED: '待接续专家答复',
  CANCEL_PENDING: '等待取消回执',
  PROPOSED: '待确认交接',
  CONFIRMING: '交接确认中',
  CANCELLED: '已取消',
  STALE: '方案已过期',
  HANDED_OVER: '已交接',
  RESOLVED_BY_HANDOFF: '随关联交接办结',
  CONTINUED: '已决定继续'
}
const choices = ref([])

async function chooseSuccessor(row) {
  const order = props.task.orderId
  const result = await successorChoices(order)
  if (order !== props.task.orderId) return
  choices.value = result.data.filter(u => String(u.userId) !== String(row.originalUserId))
  act('invite', row)
}

const titles = {
  invite: '邀请接续专家',
  verify: '登记核实结果',
  continue: '继续或调整计划',
  request: '决定更换专家',
  handoff: '确认交接'
}
const evidenceFields = [
  ['contact', '联系记录'],
  ['facts', '核实事实'],
  ['completedWork', '已完成工作及材料'],
  ['remainingWork', '剩余工作']
]
const details = computed(() => props.details)
const saving = ref(false)
const visible = ref(false)
const selected = ref(null)
const handoffFiles = computed(() => (details.value.manifest || []).filter(f => f.caseId === selected.value
  ?.caseId))
const mode = ref('verify')
const form = ref({})
const label = (names, code) => names[code] || code
const time = value => value ? String(value).replace('T', ' ').slice(0, 19) : ''
const isOpen = row => ['VERIFIED', 'REQUESTED', 'INVITED', 'PROPOSED', 'STALE'].includes(row.status)
const hasOpenCase = code => (details.value.cases || []).some(c => c.nodeCode === code &&
  (isOpen(c) || ['CONFIRMING', 'CANCEL_PENDING'].includes(c.status)))
const hasOpenIssue = code => details.value.issues.some(i => ['PENDING', 'CONTACTED', 'PAUSED', 'REPLACING',
    'RESUME_PENDING', 'AWAITING_ADJUSTMENT'
  ].includes(i.status) &&
  (i.nodeCode === code || i.nodeCodes?.includes(code)))
const duty = role => props.task.members?.some(m => m.memberStatus === 'ACTIVE' && m.responsibility === role &&
  String(m.userId) === String(props.task.currentUserId))
const business = computed(() => duty('BUSINESS') && ['IN_PROGRESS', 'WAIT_CONFIRM'].includes(props.task
  .executionStatus))
const nodeName = code => props.task.nodes?.find(n => n.nodeCode === code)?.nodeName || code
const openNodes = computed(() => (props.task.nodes || []).filter(n => n.nodeStatus !== 'COMPLETED' && !
  hasOpenCase(n.nodeCode) && !hasOpenIssue(n.nodeCode)))
const ready = computed(() => {
  const f = form.value
  if (mode.value === 'verify') return f.nodeCode && f.reason && evidenceFields.every(([k]) => f[k]?.trim())
  if (mode.value === 'invite') return !!f.successorUserId
  if (mode.value === 'request') return true
  return !!f.note?.trim()
})

const caseTable = ref(null)
let openedTarget

async function followTarget() {
  const target = props.target
  if (!target || target.stage !== 'HANDOFF' || openedTarget === target) return
  const row = details.value.cases?.find(c => c.caseId === target.recordId)
  if (!row) return
  openedTarget = target
  await nextTick()
  caseTable.value?.toggleRowExpansion(row, true)
  await nextTick()
  caseTable.value?.$el.querySelector('[data-case-id="' + CSS.escape(row.caseId) + '"]')?.scrollIntoView({
    block: 'center'
  })
  if (!business.value) return
  if (row.status === 'PROPOSED') act('handoff', row)
  else if (details.value.localArrangement && ['VERIFIED', 'REQUESTED', 'STALE'].includes(row.status))
    await chooseSuccessor(row)
  else if (['VERIFIED', 'STALE'].includes(row.status)) act('request', row)
}

watch(() => props.target, () => {
  openedTarget = null;
  followTarget()
})
watch(details, followTarget, {
  flush: 'post',
  immediate: true
})
watch([() => props.task.orderId, () => props.task.currentUserId], () => {
  visible.value = false
})

function newCase() {
  form.value = {
    nodeCode: openNodes.value[0]?.nodeCode,
    reason: 'STALLED'
  }
  mode.value = 'verify'
  visible.value = true
}

function act(action, row) {
  mode.value = action
  selected.value = row
  form.value = {
    note: '',
    plannedEnd: null
  }
  visible.value = true
}

async function cancelPlan(row) {
  try {
    await ElMessageBox.confirm('取消本次重新安排请求，并保留原安排及核实记录？', '取消重排', {
      confirmButtonText: '确认取消',
      cancelButtonText: '返回'
    })
  } catch {
    return
  }
  await cancelReplacement(props.task.orderId, row.caseId)
  emit('refresh')
}

async function save() {
  if (!ready.value || saving.value) return
  const order = props.task.orderId
  const id = selected.value?.caseId
  const f = form.value
  saving.value = true
  try {
    switch (mode.value) {
      case 'verify':
        await verifyException(order, f);
        break
      case 'invite':
        await inviteSuccessor(order, id, f.successorUserId);
        break
      case 'continue':
        await continueService(order, id, {
          decision: f.note,
          continuedServiceFact: f.continuedServiceFact,
          plannedEnd: f.plannedEnd || null
        });
        break
      case 'request':
        await requestReplacement(order, id);
        break
      case 'handoff': {
        const {
          data
        } = await confirmHandoff(order, id, {
          note: f.note,
          planId: selected.value.planId,
          divisionVersion: selected.value.divisionVersion
        })
        if (order !== props.task.orderId) return
        visible.value = false
        emit('refresh')
        if (data.status === 'HANDED_OVER') ElMessage.success('交接已生效，接续专家现在可办理任务')
        else if (data.status === 'STALE') ElMessage.warning(data.decision || '安排条件已变化，请重新核对')
        else ElMessage.info(data.deliveryNote || '交接确认已提交，等待正式回执')
        return
      }
    }
    if (order !== props.task.orderId) return
    visible.value = false
    emit('refresh')
    ElMessage.success('已保存')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.coordination header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 20px 0 10px;
}

.coordination h3 {
  margin: 0;
  font-size: 16px;
}

dl {
  display: grid;
  grid-template-columns: max-content 1fr;
  gap: 6px 16px;
  margin: 12px 16px;
}

dt {
  color: var(--el-text-color-secondary);
}

dd {
  margin: 0;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
</style>
