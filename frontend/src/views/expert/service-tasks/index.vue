<template>
  <div class="app-container service-workspace">
    <template v-if="!task">
      <div class="section-heading">
        <h2>服务工单</h2>
        <div>
          <el-button v-if="canViewPreparations" type="primary" @click="preparationOpen = !preparationOpen">{{ customerWorkspace ? '我的需求' : '服务需求与派单' }}</el-button>
          <el-button v-if="userStore.roles.includes('expert')" @click="invitationOpen = !invitationOpen">我的邀请</el-button>
        </div>
      </div>
      <PreparationPanel
        ref="queue"
        v-if="preparationOpen && canViewPreparations"
        :key="String(route.query.noticeId || route.query.preparationId || 'preparation')"
        :preparation-id="route.query.preparationId ? String(route.query.preparationId) : ''"
        @open-order="openNewOrder"
        class="preparation-area"
      />
      <InvitationPanel
        v-if="invitationOpen"
        :invitation-id="route.query.section==='invitations' ? String(route.query.recordId || '') : ''"
        @open-order="openNewOrder"
      />
      <ServiceSearchFields :statuses="customerWorkspace ? customerStatuses : orderStatuses" @search="filterOrders" />
      <el-table v-loading="loading" :data="rows" empty-text="暂无分配给你的服务工单">
        <el-table-column prop="workOrderNo" label="工单编号" min-width="220" />
        <el-table-column label="服务类型">
          <template #default="{row}">{{ serviceTypeName(row.serviceType) }}</template>
        </el-table-column>
        <el-table-column prop="serviceScope" label="服务范围" min-width="150" />
        <el-table-column :label="statusHeading" min-width="120">
          <template #default="{row}">{{ row.customerResultOnly ? outcome(row) : executionLabel(row.executionStatus) }}</template>
        </el-table-column>
        <el-table-column v-if="!customerWorkspace" label="待办与异常" min-width="110">
          <template #default="{row}">
            <template v-if="!row.customerResultOnly">
              <el-tag v-if="row.openIssueCount" type="warning" size="small">{{ row.openIssueCount }} 项异常</el-tag>
              <span v-else class="muted">无待核实异常</span>
              <span v-if="row.todoCount" class="todo-count">{{ row.todoCount }} 项待办</span>
            </template>
          </template>
        </el-table-column>
        <el-table-column v-if="!customerWorkspace" prop="nextActor" label="当前办理" min-width="120" />
        <el-table-column label="操作">
          <template #default="{row}">
            <el-button link type="primary" @click="openTask(row.orderId)">{{ row.customerResultOnly ? '查看结果' : '查看工单' }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <pagination
        v-show="total > 0"
        v-model:page="query.pageNum"
        v-model:limit="query.pageSize"
        :total="total"
        @pagination="loadList"
      />
    </template>
    <template v-else>
      <el-page-header
        title="工单列表"
        :content="serviceTypeName(task.serviceType) + ' · ' + task.workOrderNo"
        @back="back"
      >
        <template #extra>
          <el-tag
            :type="task.executionStatus?.startsWith('TERMINATED') ? 'info' : task.executionStatus === 'ARCHIVED' ? 'success' : 'primary'"
          >{{ task.customerResultOnly ? outcome(task) : executionLabel(task.executionStatus) }}</el-tag>
        </template>
      </el-page-header>
      <el-collapse v-if="!task.customerResultOnly" class="order-information">
        <el-collapse-item title="工单信息与阶段状态" name="information">
          <el-descriptions :column="summaryColumns" border class="summary">
            <el-descriptions-item label="服务范围">{{ task.serviceScope }}</el-descriptions-item>
            <el-descriptions-item label="地点">{{ task.serviceLocation }}</el-descriptions-item>
            <el-descriptions-item label="工作日期">{{ planPeriod(task.plannedStart, task.plannedEnd) }}</el-descriptions-item>
            <el-descriptions-item v-if="task.visibleSections.includes('execution')" label="安排及分工">{{ task.scheduleId }} / {{ task.divisionVersion }}</el-descriptions-item>
            <el-descriptions-item v-for="[key,name] in visibleStages" :key="key" :label="name">{{ key === 'executionStatus' ? executionLabel(task[key]) : key === 'expenseStatus' && task[key] === 'APPROVED' ? '待对账' : label(task[key]) }}</el-descriptions-item>
          </el-descriptions>
        </el-collapse-item>
      </el-collapse>
      <el-empty v-if="task.customerResultOnly && !task.reportReady" :description="outcome(task)" />
      <el-tabs v-else v-model="activeTab">
        <el-tab-pane v-if="!task.customerResultOnly" label="流程概览" name="overview">
          <WorkflowOverview :key="task.orderId" ref="overviewPanel" :experts="experts" :can-view-preparation="business"
            @plan="planInfo=$event" @changed="refresh"
            :task="task"
            :flow="workflow"
            :loading="workflowLoading"
            :error="workflowError"
            @retry="openTask(task.orderId)"
            @navigate="navigateSection"
          />
        </el-tab-pane>
        <el-tab-pane v-if="business && task.preparationId" lazy label="原始需求与派单" name="preparation">
          <PreparationPanel :order-id="task.orderId" @staff-changed="refresh" />
        </el-tab-pane>
        <el-tab-pane label="执行与材料" name="execution" v-if="task.visibleSections?.includes('execution')">
          <div class="section-heading">
            <h3>执行节点</h3>
            <div>
              <el-tag v-if="task.awaitingHandoff" type="warning">经办已决定更换专家，等待交接</el-tag>
              <el-button
                v-if="ownExpert && planInfo?.status && planInfo.status!=='PENDING' && !task.awaitingHandoff && !ownExpert.confirmedTime && editable"
                type="primary"
                @click="act(() => confirmTask(task.orderId))"
              >开始执行</el-button>
              <el-button
                v-if="ownExpert && !task.awaitingHandoff && editable && task.visibleSections.includes('coordination')"
                @click="navigateSection('coordination')"
              >延期与退出申请</el-button>
              <el-button
                v-if="business && ['COMPLETED', 'TERMINATED'].includes(task.executionStatus)"
                @click="archive"
              >{{ task.executionStatus === 'TERMINATED' ? '终止归档' : '归档工单' }}</el-button>
            </div>
          </div>
          <el-button v-if="planInfo?.canPlan" link type="primary" @click="navigateSection({section:'execution',stage:'NODE_PLAN'})">在流程图中管理节点计划</el-button>
          <el-table :data="task.nodes">
            <el-table-column prop="nodeName" label="节点" />
            <el-table-column label="责任人">
              <template #default="{row}">{{ memberName(row.responsibleUserId) }}</template>
            </el-table-column>
            <el-table-column label="期限">
              <template #default="{row}">{{ date(row.plannedEnd) }}</template>
            </el-table-column>
            <el-table-column label="进度">
              <template #default="{row}">
                <el-progress :percentage="row.progressPercent" />
              </template>
            </el-table-column>
            <el-table-column prop="latestSummary" label="最近说明" />
            <el-table-column v-if="planInfo?.canPlan && editable" label="计划维护">
              <template #default="{row}">
                <el-button
                  v-if="row.nodeStatus !== 'COMPLETED'"
                  link
                  type="primary"
                  @click="editDeadline(row)"
                >调整期限</el-button>
              </template>
            </el-table-column>
            <el-table-column v-if="ownExpert && !task.awaitingHandoff && editable" label="操作">
              <template #default="{row}">
                <el-tag v-if="row.confirmationPending" size="small" type="warning">交接确认中</el-tag>
                <el-tag v-else-if="row.paused || row.nodeStatus === 'PAUSED'" size="small" type="warning">已暂停</el-tag>
                <el-button
                  v-else-if="ownExpert.confirmedTime && row.responsibleUserId === context.currentUserId && row.nodeStatus !== 'COMPLETED'"
                  link
                  type="primary"
                  @click="editProgress(row)"
                >更新进度</el-button>
              </template>
            </el-table-column>
          </el-table>
          <DocumentPanel ref="executionPanel" :task="task" mode="process" @refresh="refresh" />
          <h3>任务成员</h3>
          <el-table :data="task.members">
            <el-table-column label="成员">
              <template #default="{row}">{{ memberLabel(row, task.members, row.userId) }}</template>
            </el-table-column>
            <el-table-column label="职责">
              <template #default="{row}">{{ label(row.responsibility) }}</template>
            </el-table-column>
            <el-table-column label="状态">
              <template #default="{row}">{{ label(row.memberStatus) }}</template>
            </el-table-column>
            <el-table-column prop="divisionVersion" label="分工版本" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane
          lazy
          label="异常处理"
          name="coordination"
          v-if="task.visibleSections?.includes('coordination')"
        >
          <ExceptionPanel ref="exceptionPanel" :task="task" :target="target" @refresh="refresh" />
        </el-tab-pane>
        <el-tab-pane v-if="progressSections.length" lazy label="服务进程" name="service-progress">
          <el-radio-group v-model="progressSection" @change="target = {}" aria-label="服务进程事项" class="progress-sections">
            <el-radio-button v-for="entry in progressSections" :key="entry.key" :value="entry.key">
              {{ entry.label }}
            </el-radio-button>
          </el-radio-group>
          <DocumentPanel v-if="progressSection === 'report'" ref="reportPanel" :task="task"
                         :target="target" mode="report" @refresh="refresh" />
          <FinancePanel v-else-if="['budget','expense'].includes(progressSection)" :key="progressSection"
                        :task="task" :budget-view="progressSection === 'budget'" :target="target" @refresh="refresh" />
          <FeedbackPanel v-else-if="['result','evaluation'].includes(progressSection)" :key="progressSection"
                         :task="task" :progress-view="progressSection" :target="target" @refresh="refresh" />
        </el-tab-pane>
        <el-tab-pane lazy label="全程记录" name="history" v-if="task.visibleSections?.includes('history')">
          <div class="section-heading">
            <h3>工单办理记录</h3>
            <el-button
              v-if="business && ['COMPLETED', 'TERMINATED'].includes(task.executionStatus)"
              type="primary"
              @click="archive"
            >{{ task.executionStatus === 'TERMINATED' ? '终止归档' : '归档工单' }}</el-button>
          </div>
          <WorkflowHistory :records="workflow?.timeline || []" full />
        </el-tab-pane>
      </el-tabs>
    </template>
    <el-dialog v-model="progressOpen" title="更新本人进度" width="min(520px, 95vw)">
      <el-form label-position="top">
        <el-form-item label="完成比例（%）" required>
          <el-input-number v-model="progress.progressPercent" :min="0" :max="100" />
        </el-form-item>
        <el-form-item label="执行说明" required>
          <el-input v-model="progress.executionSummary" type="textarea" maxlength="1000" />
        </el-form-item>
        <p>过程文档、照片和交付物请在“过程材料”中选择文件上传，可多次补交。</p>
      </el-form>
      <template #footer>
        <el-button
          type="primary"
          :loading="busy"
          :disabled="progress.progressPercent == null || !progress.executionSummary?.trim()"
          @click="saveProgress"
        >保存进度</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="startOpen" title="开始执行本人任务" width="min(520px,95vw)">
      <p>请先核对本人执行节点、计划期限及交接材料，确认后开始执行。</p>
      <template #footer>
        <el-button @click="startOpen = false">稍后办理</el-button>
        <el-button type="primary" :loading="busy" @click="act(() => confirmTask(task.orderId))">开始执行</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="deadlineOpen" title="调整节点期限" width="min(520px,95vw)">
      <el-form label-position="top">
        <el-form-item label="原节点截止时间">
          <span>{{ date(deadline.original) }}</span>
        </el-form-item>
        <el-form-item label="新节点截止时间" required>
          <el-date-picker
            v-model="deadline.plannedEnd"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
          />
        </el-form-item>
        <p>工作日期：{{ planPeriod(task?.plannedStart, task?.plannedEnd) }}</p>
        <el-alert
          v-if="deadlineExceedsPlan"
          title="新期限超出服务计划，须完成正式安排变更后生效，当前期限暂不改变。"
          type="warning"
          :closable="false"
        />
        <el-form-item label="修改理由" required>
          <el-input v-model="deadline.note" type="textarea" />
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="deadline.formalChange">涉及整体安排、占用或分工变更，提交正式变更</el-checkbox>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button
          type="primary"
          :loading="busy"
          :disabled="!deadline.plannedEnd || !deadline.note?.trim()"
          @click="act(() => changeNodeDeadline(task.orderId, deadline.nodeCode, deadline))"
        >保存计划变更</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import {
  computed,
  nextTick,
  onActivated,
  onDeactivated,
  onMounted,
  onUnmounted,
  ref,
  watch
} from 'vue'
import {
  useRoute,
  useRouter
} from 'vue-router'
import {
  useWindowSize
} from '@vueuse/core'
import {
  ElMessage,
  ElMessageBox
} from 'element-plus'
import {
  listTasks,
  getTask,
  confirmTask,
  updateProgress,
  archiveTask
} from '@/api/expert/serviceTask'
import DocumentPanel from './DocumentPanel.vue'
import FinancePanel from './FinancePanel.vue'
import FeedbackPanel from './FeedbackPanel.vue'
import WorkflowOverview from './WorkflowOverview.vue'
import ExceptionPanel from './ExceptionPanel.vue'
import WorkflowHistory from './WorkflowHistory.vue'
import ServiceSearchFields from './ServiceSearchFields.vue'
import PreparationPanel from './PreparationPanel.vue'
import InvitationPanel from './InvitationPanel.vue'
import {
  normalizedTime,
} from './scheduleTime'
import {
  pauseBackgroundSync,
  sameSnapshot
} from './backgroundSync'
import {
  executionLabel,
  memberLabel
} from './workflowLabels'
import useUserStore from '@/store/modules/user'
import {
  financeQueueAccess
} from '@/api/expert/servicePreparation'
import {
  getWorkflow,
  changeNodeDeadline
} from '@/api/expert/serviceWorkflow'

const stages = [
  ['executionStatus', '执行'],
  ['reportStatus', '报告'],
  ['expenseStatus', '费用'],
  ['evaluationStatus', '评价']
]
const visibleStages = computed(() => stages.filter(([key]) => task.value?.visibleSections?.includes({
  executionStatus: 'execution',
  reportStatus: 'report',
  expenseStatus: 'finance',
  evaluationStatus: 'feedback'
} [key])))
const canViewPreparations = ref(false),
  queue = ref(null)
const overviewPanel = ref(null)
const exceptionPanel = ref(null),
  executionPanel = ref(null),
  reportPanel = ref(null)
const demandRole = computed(() => userStore.roles.some(role => ['service_customer', 'business_operator']
  .includes(role)))
const customerWorkspace = computed(() => rows.value.length ? rows.value.every(row => row.customerResultOnly) :
  userStore.roles.includes('service_customer') && !userStore.roles.some(role => role !== 'service_customer' &&
    (role === 'expert' || role.startsWith('service_'))))
const outcome = order => order.reportReady ? '正式报告已发布' : order.outcomeClosed ? '服务已结束，无正式报告' : '等待正式报告'
const statusHeading = computed(() => customerWorkspace.value ? '成果状态' : rows.value.some(r => r
  .customerResultOnly) ? '执行或成果状态' : '执行状态')
const workflowLoading = ref(false),
  workflowError = ref(false)
let taskRequest = 0,
  taskPending = false,
  listRequest = 0,
  listPending = false
const userStore = useUserStore(),
  invitationOpen = ref(false)
const names = {
  WAIT_CONFIRM: '待专家启动',
  IN_PROGRESS: '进行中',
  COMPLETED: '已完成',
  ARCHIVED: '已归档',
  TERMINATED: '已终止 · 待结清',
  TERMINATED_ARCHIVED: '终止归档',
  PAUSED: '暂停等待',
  CONFIRMING: '交接确认中',
  NOT_SUBMITTED: '尚未提交',
  SUBMITTED: '已提交',
  APPROVED: '已通过',
  RETURNED: '已退回',
  NOT_APPLIED: '尚未申报',
  NOT_STARTED: '尚未开始',
  REVIEWED: '已审核',
  RECONCILED: '已结清',
  WAIVER_CONFIRMATION: '待专家本人确认',
  BUSINESS: '业务经办人员',
  LEAD_EXPERT: '牵头专家',
  COLLABORATOR: '协作专家',
  CUSTOMER: '需求方',
  CREDIT_MANAGER: '评价与信用管理人员',
  FINANCE_REVIEWER: '预算与费用审核人员',
  REPORT_REVIEWER: '报告审核人员',
  ACTIVE: '在办',
  REPLACED: '已交接',
  INACTIVE: '已退出',
  PENDING: '待处理',
  APPEAL_PENDING: '申诉处理中',
  PAID: '待对账',
  PAYABLE: '待对账',
  PART_PAID: '部分到账',
  DISPUTED: '差异待处理',
  PROCESSING: '办理中',
  PENDING_REVIEW: '待审核',
  PRECHECKED: '待高级财务复审',
  REJECTED: '已退回',
  PARTIAL: '部分专家已结清',
  COLLECTING: '待补充评价'
}
const label = value => names[value] || value || '—'
const serviceTypeName = value => ({
  SURVEY: '查勘服务',
  CONSULTATION: '咨询服务'
})[value] || value || '专家服务'
const date = value => value ? String(value).replace('T', ' ').slice(0, 19) : '—'
function planPeriod(start, end) {
  const startText = String(start || '')
  const endText = String(end || '')
  if (startText.endsWith('T00:00:00') && ['T23:59:59', 'T23:59:00'].some(suffix => endText.endsWith(suffix))) {
    return `${startText.slice(0, 10)} 至 ${endText.slice(0, 10)}`
  }
  return `${date(start)} 至 ${date(end)}`
}
const task = ref(null),
  context = computed(() => ({
    currentUserId: userStore.id
  })),
  rows = ref([]),
  total = ref(0),
  query = ref({
    pageNum: 1,
    pageSize: 10
  })
const activeTab = ref('overview'),
  loading = ref(false),
  busy = ref(false)
const workflow = ref(null),
  target = ref({}),
  preparationOpen = ref(false),
  deadlineOpen = ref(false),
  deadline = ref({}),
  startOpen = ref(false)
const route = useRoute(),
  router = useRouter(),
  {
    width
  } = useWindowSize()
const summaryColumns = computed(() => width.value < 760 ? 1 : 2)
const progressOpen = ref(false), planInfo=ref(null)
const progress = ref({})
const activeMembers = computed(() => (task.value?.members || []).filter(m => m.memberStatus === 'ACTIVE'))
const experts = computed(() => activeMembers.value.filter(m => ['LEAD_EXPERT', 'COLLABORATOR'].includes(m
  .responsibility)))
const ownExpert = computed(() => experts.value.find(m => m.userId === context.value.currentUserId))
const progressSection = ref('report')
const progressSections = computed(() => {
  const visible = task.value?.visibleSections || []
  const myDuties = activeMembers.value.filter(m => m.userId === context.value.currentUserId).map(m => m.responsibility)
  return [
    { key: 'report', label: '服务报告', visible: visible.includes('report') },
    { key: 'budget', label: '服务预算', visible: visible.includes('finance') && myDuties.some(x => ['FINANCE_REVIEWER','BUSINESS'].includes(x)) },
    { key: 'expense', label: '费用结算', visible: visible.includes('finance') },
    { key: 'result', label: '服务结果确认', visible: visible.includes('feedback') && (task.value?.customerResultOnly || myDuties.some(x => ['CUSTOMER','BUSINESS'].includes(x))) },
    { key: 'evaluation', label: '服务评价', visible: visible.includes('feedback') }
  ].filter(entry => entry.visible)
})
watch(progressSections, entries => {
  if (!entries.some(e => e.key === progressSection.value)) progressSection.value = entries[0]?.key || ''
}, { flush: 'sync' })
const business = computed(() => activeMembers.value.some(m => m.responsibility === 'BUSINESS' && m.userId ===
  context.value.currentUserId))
const editable = computed(() => ['WAIT_CONFIRM', 'IN_PROGRESS'].includes(task.value?.executionStatus))
const deadlineExceedsPlan = computed(() => !!deadline.value.plannedEnd && normalizedTime(deadline.value
  .plannedEnd) > normalizedTime(task.value?.plannedEnd))

function memberName(id) {
  const member = activeMembers.value.find(m => m.userId === id) || task.value?.members?.find(m => m.userId ===
    id)
  return member ? label(member.responsibility) + ' ' + memberLabel(member, task.value.members, id) : String(id)
}

const customerStatuses = { WAIT_RESULT:'待发布', PUBLISHED:'结果已发布' }
const orderStatuses = { WAIT_CONFIRM:'待确认', IN_PROGRESS:'执行中', COMPLETED:'已完成', TERMINATED:'已终止', ARCHIVED:'已归档', TERMINATED_ARCHIVED:'终止归档' }
function filterOrders(values) {
  query.value = {...values,pageNum:1,pageSize:query.value.pageSize}
  loadList()
}

async function loadList(background = false) {
  const silent = background === true
  if (silent && listPending) return
  const request = ++listRequest
  listPending = true
  loading.value = !silent
  try {
    const financial = userStore.roles.some(role => ['service_finance','service_finance_senior'].includes(role)) && !demandRole.value
    const [result, access] = await Promise.all([listTasks({
      ...query.value
    }), financial ? financeQueueAccess() : null])
    if (request !== listRequest || (silent && pauseBackgroundSync())) return
    canViewPreparations.value = demandRole.value || !!access?.data
    if (!silent || !sameSnapshot(rows.value, result.rows)) rows.value = result.rows
    total.value = result.total
  } finally {
    if (request === listRequest) {
      loading.value = false;
      listPending = false
    }
  }
}

function permitted(section) {
  if (section === 'service-progress') return progressSections.value.length > 0
  if (section === 'overview') return task.value && !task.value.customerResultOnly
  if (section === 'preparation') return business.value && !!task.value?.preparationId
  return task.value?.visibleSections?.includes(section)
}

async function openNewOrder(id) {
  preparationOpen.value = false
  invitationOpen.value = false
  if (route.query.orderId === id && !route.query.section) await openTask(id)
  else await router.push({
    path: route.path,
    query: {
      orderId: id
    }
  })
}

async function openTask(id, background = false) {
  if (background && taskPending) return
  const request = ++taskRequest
  taskPending = true
  try {
    await loadTask(id, request, background)
  } finally {
    if (request === taskRequest) taskPending = false
  }
}

async function loadTask(id, request, background) {
  const detail = (await getTask(id)).data
  if (request !== taskRequest || (background && (!active || pauseBackgroundSync()))) return
  const switched = task.value?.orderId !== detail.orderId
  const next = {
    ...detail,
    currentUserId: context.value.currentUserId
  }
  if (!background || !sameSnapshot(task.value, next)) task.value = next
  else {
    // Invitations, report versions and files can change independently of the order.
    const panel = {
      coordination: exceptionPanel,
      execution: executionPanel,
      'service-progress': progressSection.value === 'report' ? reportPanel : null
    } [activeTab.value]
    await panel?.value?.poll()
    if (request !== taskRequest || !active || pauseBackgroundSync()) return
  }
  if (switched || !permitted(activeTab.value)) {
    if (switched) progressSection.value = progressSections.value[0]?.key || ''
    activeTab.value = detail.customerResultOnly ? 'service-progress' : 'overview'
    target.value = {}
  }
  if (switched || detail.customerResultOnly) workflow.value = null
  workflowError.value = false
  workflowLoading.value = !detail.customerResultOnly && !background
  if (detail.customerResultOnly) return
  try {
    const flow = (await getWorkflow(id)).data
    if (request === taskRequest && (!background || (!pauseBackgroundSync() && !sameSnapshot(workflow.value,
        flow)))) workflow.value = flow
  } catch {
    if (request === taskRequest && (!background || !workflow.value)) workflowError.value = true
  } finally {
    if (request === taskRequest) workflowLoading.value = false
  }
}

async function refresh() {
  if (task.value) await openTask(task.value.orderId);
  window.dispatchEvent(new Event('service-todos-changed'))
}

function navigateSection(value) {
  const section = typeof value === 'string' ? value : value.section
  if (!permitted(section)) return
  if (value?.stage === 'NODE_PLAN') {
    activeTab.value='overview'
    nextTick(() => overviewPanel.value?.showPlan())
    return
  }
  if (['report','finance','feedback'].includes(section)) {
    const stage = typeof value === 'string' ? '' : value.stage || ''
    let desired = typeof value === 'object' && value.progressKey
    if (!desired) desired = section === 'report' ? 'report' : section === 'finance' ?
      (stage.includes('BUDGET') ? 'budget' : 'expense') : (stage.startsWith('RESULT') ? 'result' : 'evaluation')
    if (!progressSections.value.some(s => s.key === desired)) return
    progressSection.value = desired
    activeTab.value = 'service-progress'
  } else activeTab.value = section
  target.value = typeof value === 'string' ? {} : {
    stage: value.stage,
    recordId: value.recordId,
    nonce: Date.now()
  }
  if (target.value.stage === 'PROGRESS') {
    const row = task.value.nodes.find(n => n.nodeCode === target.value.recordId);
    if (row) editProgress(row)
  }
  if (target.value.stage === 'START' && task.value?.nodes?.length && ownExpert.value && !ownExpert.value.confirmedTime) startOpen.value =
    true
  if (target.value.stage === 'ARCHIVE') archive()
}

function back() {
  ++taskRequest;
  taskPending = false;
  target.value = {};
  task.value = null;
  activeTab.value = 'overview';
  if (route.query.orderId || route.query.preparationId || route.query.noticeId) router.replace({
    path: route.path,
    query: {}
  });
  loadList()
}

function editProgress(row) {
  progress.value = {
    nodeCode: row.nodeCode,
    progressPercent: row.progressPercent,
    executionSummary: ''
  }
  progressOpen.value = true
}

function editDeadline(row) {
  deadline.value = {
    nodeCode: row.nodeCode,
    original: row.plannedEnd,
    plannedEnd: row.plannedEnd,
    note: '',
    formalChange: false
  };
  deadlineOpen.value = true
}

function saveProgress() {
  return act(() => updateProgress(task.value.orderId, progress.value))
}

async function act(action) {
  if (busy.value) return
  busy.value = true
  try {
    await action()
    progressOpen.value = false
    deadlineOpen.value = false
    startOpen.value = false
    await refresh()
    ElMessage.success('已保存')
  } finally {
    busy.value = false
  }
}

async function archive() {
  try {
    await ElMessageBox.confirm(task.value.executionStatus === 'TERMINATED' ? '确认已发生费用均已结清、交接办理完毕，并将此工单终止归档？' :
      '确认各阶段已完成并归档此工单？', '归档工单')
  } catch {
    return
  }
  await act(() => archiveTask(task.value.orderId))
}

let ready = false,
  active = true,
  interval

async function openFromRoute() {
  if (!ready || !active) return
  const path = route.fullPath
  if (!route.query.orderId) {
    ++taskRequest;
    taskPending = false
  }
  if (route.query.section === 'invitations' && userStore.roles.includes('expert')) {
    ++taskRequest;
    taskPending = false;
    task.value = null;
    invitationOpen.value = true;
    preparationOpen.value = false;
    return
  }
  if (!route.query.orderId && route.query.preparationId && !canViewPreparations.value && userStore.roles.some(role => ['service_finance','service_finance_senior'].includes(role))) await loadList()
  if (path !== route.fullPath || !active) return
  if (!route.query.orderId && route.query.preparationId && canViewPreparations.value) {
    task.value = null;
    invitationOpen.value = false;
    preparationOpen.value = true;
    return
  }
  if (!route.query.orderId) return
  await openTask(String(route.query.orderId))
  if (path === route.fullPath && task.value?.orderId === route.query.orderId && route.query.section)
    navigateSection({
      section: String(route.query.section),
      stage: route.query.action,
      recordId: route.query.recordId
    })
}

watch(() => [route.query.orderId, route.query.section, route.query.recordId, route.query.action, route.query
  .preparationId, route.query.noticeId
], openFromRoute)
watch(() => [userStore.id, userStore.token, userStore.roles.join('|')], () => {
  ++taskRequest;
  ++listRequest;
  listPending = false;
  taskPending = false
  rows.value = [];
  total.value = 0;
  task.value = null;
  workflow.value = null;
  query.value.pageNum = 1
  canViewPreparations.value = demandRole.value;
  preparationOpen.value = false;
  invitationOpen.value = false
  if (ready && active && userStore.id) refreshWorkspace()
})

async function refreshWorkspace() {
  if (!route.query.orderId) await loadList()
  await openFromRoute()
}

function pollWorkspace() {
  if (!active || busy.value || taskPending || pauseBackgroundSync()) return
  if (!task.value) {
    loadList(true).catch(() => {})
    queue.value?.syncQueue().catch(() => {})
  } else if ((['overview', 'coordination', 'execution', 'service-progress'].includes(activeTab.value) || task.value
      .customerResultOnly && !task.value.reportReady && !task.value.outcomeClosed) &&
    !startOpen.value && !progressOpen.value && !deadlineOpen.value) {
    openTask(task.value.orderId, true).catch(() => {})
  }
}

onMounted(() => {
  ready = true
  interval = setInterval(pollWorkspace, 10000)
  refreshWorkspace()
})
onActivated(() => {
  if (!active) {
    active = true;
    refreshWorkspace()
  }
})
onDeactivated(() => {
  active = false
})
onUnmounted(() => {
  active = false;
  ready = false;
  ++listRequest;
  ++taskRequest
  clearInterval(interval)
})
</script>

<style scoped>
.progress-sections { display: flex; flex-wrap: wrap; justify-content: flex-start; margin: 0 0 18px; }
.section-heading {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}

.section-heading h2, .section-heading h3 {
  margin: 0;
}

.preparation-area {
  border: 1px solid var(--el-border-color);
  border-radius: 10px;
  padding: 18px;
  margin: 16px 0 24px;
}

.summary {
  margin: 20px 0;
}

.order-information {
  margin: 16px 0 8px;
  border-top: 0;
}

.order-information :deep(.el-collapse-item__header) {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.order-information :deep(.el-collapse-item__content) {
  padding-bottom: 0;
}

.history {
  margin: 16px 0;
  padding-left: 10px;
}

.service-workspace {
  min-width: 0;
}

.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.todo-count {
  display: block;
  font-size: 12px;
  margin-top: 4px;
  color: var(--el-color-primary);
}

@media(max-width: 760px) {
  .service-workspace {
    padding: 14px;
  }
  .summary {
    margin: 16px 0;
  }
  .service-workspace :deep(.el-descriptions__content) {
    overflow-wrap: anywhere;
  }
  .service-workspace :deep(.el-page-header__header) {
    flex-wrap: wrap;
    gap: 10px;
  }
  .service-workspace :deep(.el-page-header__left) {
    min-width: 0;
    margin-right: 0;
  }
  .service-workspace :deep(.el-page-header__back) {
    flex-shrink: 0;
  }
  .service-workspace :deep(.el-page-header__title) {
    white-space: nowrap;
  }
  .service-workspace :deep(.el-page-header__content) {
    min-width: 0;
    font-size: 14px;
    overflow-wrap: anywhere;
  }
  .service-workspace :deep(.el-tabs__item) {
    padding: 0 12px;
  }
}
</style>
