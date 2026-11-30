<template>
  <section ref="panel" class="exception-panel" v-loading="loading">
    <div class="exception-header">
      <div>
        <h3>异常申请与协调</h3>
        <p>先联系核实，再决定后续安排。申请待核实期间仍可继续执行本人任务。</p>
      </div>
      <div class="exception-actions">
        <el-button v-if="details.canApply" @click="start('DELAY')">申请延期</el-button>
        <el-button v-if="details.canApply" type="warning" plain @click="start('WITHDRAWAL')">申请退出本工单</el-button>
      </div>
    </div>
    <el-alert v-if="error" title="异常记录读取失败" type="error" :closable="false">
      <el-button link @click="load">重新加载</el-button>
    </el-alert>
    <el-empty v-if="!error && !details.issues.length" :image-size="72" description="暂无申请或待核实事项" />
    <article
      v-for="item in details.issues"
      :key="item.issueId"
      :data-issue-id="item.issueId"
      class="exception-card"
      :class="{ closed: issueClosed(item.status) }"
    >
      <header>
        <div>
          <el-tag :type="issueClosed(item.status) ? 'success' : 'warning'" effect="light">{{ outcome(item) }}</el-tag>
          <strong>{{ issueKind(item.kind) }}</strong>
          <span class="applicant">{{ item.applicantName || `专家 ${item.applicantId}` }}</span>
        </div>
        <time>{{ time(item.createdTime) }}</time>
      </header>
      <p class="issue-reason">{{ item.reason }}</p>
      <dl>
        <template v-if="item.nodeCode">
          <dt>涉及节点</dt>
          <dd>{{ nodeName(item.nodeCode) }}</dd>
        </template>
        <template v-if="item.nodeCodes?.length > 1">
          <dt>涉及工作</dt>
          <dd>{{ item.nodeCodes.map(nodeName).join('、') }}</dd>
        </template>
        <template v-if="item.requestedEnd">
          <dt>预计完成</dt>
          <dd>{{ time(item.requestedEnd) }}</dd>
        </template>
        <template v-if="item.completedWork">
          <dt>已完成</dt>
          <dd>{{ item.completedWork }}</dd>
        </template>
        <template v-if="item.remainingWork">
          <dt>剩余工作</dt>
          <dd>{{ item.remainingWork }}</dd>
        </template>
        <template v-if="item.contactPhone">
          <dt>联系电话</dt>
          <dd>{{ item.contactPhone }}</dd>
        </template>
      </dl>
      <div class="issue-actions">
        <el-button v-if="allows(item, 'CONTACT')" size="small" @click="act('CONTACT', item)">记录联系</el-button>
        <el-button v-if="allows(item, 'REPLY')" size="small" @click="act('REPLY', item)">回复／补充说明</el-button>
        <el-button v-if="allows(item, 'WITHDRAW')" size="small" link type="info" @click="withdraw(item)">撤回申请</el-button>
        <el-button
          v-if="decisionActions(item).length"
          size="small"
          type="primary"
          @click="act('DECISION', item)"
        >核实与处置</el-button>
        <el-button
          v-if="allows(item, 'TERMINATE')"
          size="small"
          plain
          type="danger"
          @click="act('DECISION', item, 'TERMINATE')"
        >取消工单</el-button>
        <el-button v-if="allows(item, 'HANDOVER')" size="small" @click="act('HANDOVER', item)">补充交接说明</el-button>
      </div>
      <div v-if="allows(item, 'HANDOVER')" style="margin-top: 16px">
        <FilePicker
          :order-id="task.orderId"
          purpose="HANDOFF"
          :node-code="item.nodeCode"
          label="补交交接材料"
          @uploaded="refresh"
        />
      </div>
      <el-collapse v-if="item.events?.length" class="contact-history">
        <el-collapse-item :title="`联系及办理记录（${item.events.length}）`" :name="item.issueId">
          <ol>
            <li v-for="(event, index) in item.events" :key="index">
              <div>
                <strong>{{ eventLabel(event.eventType) }}</strong>
                <time>{{ time(event.eventTime) }}</time>
                <span>{{ event.operatorName || '系统' }}</span>
              </div>
              <p>{{ event.note }}</p>
              <small v-if="event.channel">联系渠道：{{ channelLabel(event.channel) }}</small>
              <small v-if="event.replyDeadline">约定回复：{{ time(event.replyDeadline) }}</small>
            </li>
          </ol>
        </el-collapse-item>
      </el-collapse>
    </article>
    <el-table v-if="handoverFiles.length" :data="handoverFiles">
      <el-table-column prop="fileName" label="交接材料" />
      <el-table-column prop="uploadedBy" label="提交人" />
      <el-table-column label="操作">
        <template #default="{row}">
          <el-button link type="primary" @click="downloadDocument(task.orderId, row.fileId, row.fileName)">下载材料</el-button>
        </template>
      </el-table-column>
    </el-table>
    <CoordinationPanel
      v-if="!error && details.cases && !task.settlementOnly"
      :task="task"
      :target="target"
      :details="details"
      @refresh="refresh"
    />
    <el-dialog
      v-model="visible"
      :title="dialogTitle"
      width="min(600px, 94vw)"
      append-to-body
      :close-on-click-modal="!saving"
    >
      <el-form label-position="top" @submit.prevent>
        <template v-if="mode === 'DELAY' || mode === 'WITHDRAWAL'">
          <el-alert
            v-if="mode === 'WITHDRAWAL'"
            title="此申请涉及你在本工单的全部未完成工作，由经办核实后安排交接。"
            type="info"
            :closable="false"
          />
          <el-form-item v-if="mode === 'DELAY'" label="涉及节点" required>
            <el-select v-model="form.nodeCode" aria-label="涉及节点">
              <el-option
                v-for="node in ownOpenNodes"
                :key="node.nodeCode"
                :label="node.nodeName"
                :value="node.nodeCode"
              />
            </el-select>
          </el-form-item>
          <p v-if="mode === 'DELAY' && originalDeadline">原节点截止时间　{{ displayTime(originalDeadline) }}</p>
          <el-form-item label="申请原因" required>
            <el-input
              v-model="form.reason"
              aria-label="申请原因"
              type="textarea"
              :rows="3"
              maxlength="1000"
              show-word-limit
            />
          </el-form-item>
          <el-form-item v-if="mode === 'DELAY'" label="预计完成时间" :error="delayError" required>
            <el-date-picker
              v-model="form.requestedEnd"
              aria-label="预计完成时间"
              type="datetime"
              format="YYYY-MM-DD HH:mm:ss"
              value-format="YYYY-MM-DDTHH:mm:ss"
            />
          </el-form-item>
          <template v-if="mode === 'WITHDRAWAL'">
            <el-form-item label="已完成工作及材料" required>
              <el-input
                v-model="form.completedWork"
                aria-label="已完成工作及材料"
                type="textarea"
                :rows="2"
                maxlength="1000"
              />
            </el-form-item>
            <el-form-item label="剩余事项及交接说明" required>
              <el-input
                v-model="form.remainingWork"
                aria-label="剩余事项及交接说明"
                type="textarea"
                :rows="2"
                maxlength="1000"
              />
            </el-form-item>
          </template>
        </template>
        <template v-else-if="mode === 'CONTACT'">
          <el-form-item label="联系渠道" required>
            <el-select v-model="form.channel" aria-label="联系渠道">
              <el-option v-for="(label, key) in channels" :key="key" :label="label" :value="key" />
            </el-select>
          </el-form-item>
          <el-form-item label="联系时间" required>
            <el-date-picker
              v-model="form.contactedAt"
              aria-label="联系时间"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
            />
          </el-form-item>
          <el-form-item label="联系结果及已核实事实" required>
            <el-input
              v-model="form.result"
              aria-label="联系结果及已核实事实"
              type="textarea"
              :rows="4"
              maxlength="1000"
            />
          </el-form-item>
          <el-form-item label="需要专家回复">
            <el-switch v-model="form.requiresReply" />
          </el-form-item>
          <el-form-item v-if="form.requiresReply" label="待回复事项" required>
            <el-input v-model="form.awaitedItem" maxlength="500" />
          </el-form-item>
          <el-form-item v-if="form.requiresReply" label="约定回复期限" required>
            <el-date-picker
              v-model="form.replyDeadline"
              aria-label="约定回复期限"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
            />
          </el-form-item>
        </template>
        <template v-else-if="mode === 'REPLY' || mode === 'HANDOVER'">
          <el-form-item :label="mode === 'HANDOVER' ? '交接说明' : '回复或补充说明'" required>
            <el-input v-model="form.note" aria-label="回复或补充说明" type="textarea" :rows="4" maxlength="1000" />
          </el-form-item>
        </template>
        <template v-else-if="mode === 'DECISION'">
          <el-form-item label="处理决定" required>
            <el-select v-model="form.action" aria-label="处理决定">
              <el-option
                v-for="action in decisionActions(selected)"
                :key="action"
                :label="actions[action]"
                :value="action"
              />
            </el-select>
          </el-form-item>
          <el-alert
            v-if="form.action === 'TERMINATE'"
            type="warning"
            title="终止会停止整张工单的服务执行，已发生费用仍需核定和结清。"
            :closable="false"
          />
          <el-alert
            v-else-if="form.action === 'REPLACE'"
            type="info"
            title="提交重新安排请求后，收到正式方案并完成确认交接，才更新工单责任人。"
            :closable="false"
          />
          <el-form-item label="核实结论与决定理由" required>
            <el-input
              v-model="form.note"
              aria-label="核实结论与决定理由"
              type="textarea"
              :rows="3"
              maxlength="1000"
            />
          </el-form-item>
          <el-form-item v-if="form.action === 'ADJUST'" label="涉及正式占用或分工变更">
            <el-switch v-model="form.formalChange" />
          </el-form-item>
          <el-form-item v-if="form.action === 'ADJUST'" label="调整后的完成期限" required>
            <el-date-picker
              v-model="form.plannedEnd"
              aria-label="调整后的完成期限"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
            />
          </el-form-item>
          <template v-if="['REPLACE', 'TERMINATE'].includes(form.action)">
            <el-form-item label="已完成工作及服务事实" required>
              <el-input
                v-model="form.completedWork"
                aria-label="已完成工作及服务事实"
                type="textarea"
                maxlength="1000"
              />
            </el-form-item>
            <el-form-item label="剩余事项" required>
              <el-input v-model="form.remainingWork" aria-label="剩余事项" type="textarea" maxlength="1000" />
            </el-form-item>
            <el-form-item label="材料去向与交接安排" required>
              <el-input
                v-model="form.materialDisposition"
                aria-label="材料去向与交接安排"
                type="textarea"
                maxlength="1000"
              />
            </el-form-item>
          </template>
        </template>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="visible = false">取消</el-button>
        <el-button
          :type="form.action === 'TERMINATE' ? 'danger' : 'primary'"
          :loading="saving"
          :disabled="!valid"
          @click="save"
        >{{ mode === 'DELAY' || mode === 'WITHDRAWAL' ? '提交申请' : mode === 'DECISION' ? '确认决定' : '保存记录' }}</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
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
import CoordinationPanel from './CoordinationPanel.vue'
import FilePicker from './FilePicker.vue'
import {
  listDocuments,
  downloadDocument
} from '@/api/expert/serviceTask'
import {
  getCoordination
} from '@/api/expert/serviceCoordination'
import {
  submitIssue,
  contactIssue,
  replyToIssue,
  withdrawIssue,
  decideIssue,
  recordHandover
} from '@/api/expert/serviceWorkflow'
import {
  issueKind,
  issueStatus,
  issueClosed
} from './workflowLabels'
import {
  beijingNow,
  displayTime,
  preciseTime
} from './scheduleTime'
import {
  pauseBackgroundSync,
  sameSnapshot
} from './backgroundSync'
const props = defineProps({
  task: {
    type: Object,
    required: true
  },
  target: Object
})
const emit = defineEmits(['refresh'])
const details = ref({
    issues: [],
    canApply: false,
    canManage: false
  }),
  loading = ref(false),
  error = ref(false)
const visible = ref(false),
  saving = ref(false),
  mode = ref(''),
  form = ref({}),
  selected = ref(null)
const handoverFiles = ref([])
const actions = {
  CONTINUE: '维持原安排／不批准申请',
  ADJUST: '批准延期／调整计划',
  PAUSE: '暂停等待',
  RESUME: '恢复执行',
  REPLACE: '批准退出／启动重排',
  TERMINATE: '取消工单（终止整单服务）'
}
const channels = {
  PHONE: '电话',
  MESSAGE: '消息',
  EMAIL: '邮件',
  MEETING: '当面沟通',
  OTHER: '其他方式'
}
const channelLabel = key => channels[key] || key
const time = value => value ? String(value).replace('T', ' ').slice(0, 16) : '—'
const localTime = (date = new Date()) => new Date(date.getTime() - date.getTimezoneOffset() * 60000)
  .toISOString().slice(0, 19)
const nodeName = code => props.task.nodes?.find(n => n.nodeCode === code)?.nodeName || code
const ownOpenNodes = computed(() => (props.task.nodes || []).filter(n => String(n.responsibleUserId) === String(
  props.task.currentUserId) && n.nodeStatus !== 'COMPLETED'))
const originalDeadline = computed(() => ownOpenNodes.value.find(n => n.nodeCode === form.value.nodeCode)
  ?.plannedEnd)
const delayError = computed(() => {
  const end = preciseTime(form.value.requestedEnd)
  if (!end) return ''
  if (end <= preciseTime(originalDeadline.value)) return '预计完成时间须晚于原节点截止时间'
  return end <= beijingNow() ? '预计完成时间须晚于当前时间' : ''
})
const allows = (item, action) => item?.allowedActions?.includes(action)
const decisionActions = item => Object.keys(actions).filter(action => allows(item, action))
const dialogTitle = computed(() => ({
  DELAY: '申请延期',
  WITHDRAWAL: '申请退出本工单',
  CONTACT: '记录联系与核实',
  REPLY: '回复／补充说明',
  HANDOVER: '补充交接说明',
  DECISION: '核实与处置'
})[mode.value])

function outcome(item) {
  if (item.kind !== 'WITHDRAWAL') return issueStatus(item.status)
  if (item.status === 'REPLACING') return '已批准退出 · 待交接'
  if (item.status === 'HANDED_OVER') return '已退出 · 交接生效'
  if (item.status === 'RESOLVED' && item.events.some(e => e.eventType === 'CONTINUE'))
    return item.events.some(e => e.eventType === 'REPLACE') ? '已恢复原安排' : '未批准退出 · 继续执行'
  return issueStatus(item.status)
}

const eventLabel = code => ({
  LINKED_ALERT: '关联提醒',
  MERGED: '提醒已合并',
  DEADLINE_CHANGED: '节点期限已调整',
  APPLIED: '提出申请',
  SUBMITTED: '提出申请',
  CONTACT: '联系核实',
  CONTACTED: '联系核实',
  REPLIED: '回复说明',
  REPLY: '回复说明',
  WITHDRAWN: '撤回申请',
  ARRANGEMENT_EFFECTIVE: '安排已生效',
  ARRANGEMENT_REJECTED: '安排调整未通过',
  HANDOVER: '补充交接',
  WORK_COMPLETED: '已完成工作',
  WORK_REMAINING: '剩余工作',
  MATERIAL_DISPOSITION: '材料交接安排',
  ...actions
})[code] || issueStatus(code)
const text = value => !!value?.trim()
const valid = computed(() => {
  const f = form.value
  if (mode.value === 'DELAY') return f.nodeCode && text(f.reason) && !!f.requestedEnd && !delayError.value
  if (mode.value === 'WITHDRAWAL') return text(f.reason) && text(f.completedWork) && text(f.remainingWork)
  if (mode.value === 'CONTACT') return f.channel && f.contactedAt && text(f.result) && (!f.requiresReply ||
    (text(f.awaitedItem) && f.replyDeadline))
  if (mode.value === 'REPLY' || mode.value === 'HANDOVER') return text(f.note)
  if (mode.value === 'DECISION') return f.action && text(f.note) && (f.action !== 'ADJUST' || !!f.plannedEnd) && (!['REPLACE', 'TERMINATE'].includes(f.action) || [f.completedWork, f
    .remainingWork, f.materialDisposition
  ].every(text))
  return false
})
const panel = ref(null)
let openedTarget

async function followTarget() {
  const target = props.target
  if (!target || openedTarget === target || !target.recordId || target.stage === 'HANDOFF') return
  const item = details.value.issues.find(i => i.issueId === target.recordId)
  if (!item) return
  openedTarget = target
  await nextTick()
  panel.value?.querySelector('[data-issue-id="' + CSS.escape(item.issueId) + '"]')?.scrollIntoView({
    block: 'center'
  })
  if (target.stage === 'ISSUE_REPLY' && allows(item, 'REPLY')) act('REPLY', item)
  else if (target.stage === 'ISSUE_DECISION' && allows(item, 'CONTACT') && !decisionActions(item).length) act(
    'CONTACT', item)
  else if (target.stage === 'ISSUE_DECISION' && decisionActions(item).length) act('DECISION', item)
}

watch(() => props.target, () => {
  openedTarget = null;
  followTarget()
})
let sequence = 0

async function load(quiet = false) {
  const current = ++sequence
  const silent = quiet === true
  const apply = () => current === sequence && (!silent || !pauseBackgroundSync())
  loading.value = !silent
  try {
    const {
      data
    } = await getCoordination(props.task.orderId)
    if (!apply()) return
    const next = {
      issues: [],
      ...data
    }
    if (!silent || !sameSnapshot(details.value, next)) details.value = next
    error.value = false
    if (['TERMINATED', 'TERMINATED_ARCHIVED'].includes(props.task.executionStatus)) {
      const docs = await listDocuments(props.task.orderId)
      if (apply()) handoverFiles.value = docs.data.filter(f => f.purpose === 'HANDOFF')
    }
    if (apply()) await followTarget()
  } catch {
    if (apply() && (!silent || !details.value.cases)) error.value = true
  } finally {
    if (current === sequence) loading.value = false
  }
}

defineExpose({
  poll: () => load(true)
})
watch(() => props.task, (next, old) => {
  const sameOrder = next.orderId === old?.orderId && next.currentUserId === old?.currentUserId
  if (!sameOrder) {
    visible.value = false;
    details.value = {
      issues: []
    };
    handoverFiles.value = []
  }
  load(sameOrder && !!details.value.cases)
}, {
  immediate: true
})

function start(kind) {
  mode.value = kind;
  selected.value = null;
  form.value = {
    kind,
    nodeCode: kind === 'DELAY' ? ownOpenNodes.value[0]?.nodeCode : null,
    reason: '',
    requestedEnd: null,
    completedWork: '',
    remainingWork: '',
    requestId: crypto.randomUUID()
  };
  visible.value = true
}

function act(action, item, decision = '') {
  mode.value = action;
  selected.value = item;
  form.value = {
    note: '',
    channel: 'PHONE',
    requiresReply: false,
    formalChange: false,
    awaitedItem: '',
    contactedAt: localTime(),
    replyDeadline: localTime(new Date(Date.now() + 86400000)),
    result: '',
    action: decision,
    plannedEnd: decision === 'RESUME' ? null : item.requestedEnd || null,
    completedWork: item.completedWork || '',
    remainingWork: item.remainingWork || '',
    materialDisposition: ''
  };
  visible.value = true
}

async function refresh() {
  await load();
  emit('refresh');
  window.dispatchEvent(new Event('service-todos-changed'))
}

async function save() {
  if (!valid.value || saving.value) return
  if (mode.value === 'DECISION' && form.value.action === 'TERMINATE') {
    try {
      await ElMessageBox.confirm('确认终止整张工单？服务执行将停止，已有材料和费用记录会保留。', '取消工单', {
        type: 'warning',
        confirmButtonText: '确认终止',
        cancelButtonText: '返回核对'
      })
    } catch {
      return
    }
  }
  const order = props.task.orderId,
    id = selected.value?.issueId,
    data = {
      ...form.value
    }
  saving.value = true
  try {
    if (['DELAY', 'WITHDRAWAL'].includes(mode.value)) await submitIssue(order, data)
    else if (mode.value === 'CONTACT') await contactIssue(order, id, data)
    else if (mode.value === 'REPLY') await replyToIssue(order, id, {
      note: data.note
    })
    else if (mode.value === 'HANDOVER') await recordHandover(order, id, {
      note: data.note
    })
    else await decideIssue(order, id, data)
    if (order !== props.task.orderId) return
    visible.value = false;
    ElMessage.success('已保存');
    await refresh()
  } finally {
    saving.value = false
  }
}

async function withdraw(item) {
  try {
    await ElMessageBox.confirm('撤回后保留申请和联系记录，工单继续按现有安排执行。', '撤回申请', {
      confirmButtonText: '确认撤回',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  await withdrawIssue(props.task.orderId, item.issueId);
  ElMessage.success('申请已撤回');
  await refresh()
}
</script>

<style scoped>
.exception-header {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  align-items: center;
  margin-bottom: 20px;
}

.exception-header h3 {
  font-size: 17px;
  margin: 4px 0 8px;
}

.exception-header p {
  color: var(--el-text-color-secondary);
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
}

.exception-actions, .issue-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  flex-shrink: 0;
}

.exception-actions .el-button, .issue-actions .el-button {
  margin: 0;
}

.exception-card {
  border: 1px solid var(--el-border-color-light);
  border-left: 3px solid var(--el-color-warning);
  border-radius: 9px;
  margin: 14px 0;
  padding: 18px 20px;
}

.exception-card.closed {
  border-left-color: var(--el-color-success);
}

.exception-card header, .exception-card header > div {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
}

.exception-card header {
  justify-content: space-between;
}

.exception-card time, .applicant {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.issue-reason {
  font-size: 14px;
  line-height: 1.8;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.exception-card dl {
  display: grid;
  grid-template-columns: 86px minmax(0, 1fr);
  gap: 8px;
  font-size: 13px;
  line-height: 1.7;
}

.exception-card dt {
  color: var(--el-text-color-secondary);
}

.exception-card dd {
  margin: 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.issue-actions {
  margin-top: 16px;
}

.contact-history {
  margin-top: 14px;
  border-bottom: 0;
}

.contact-history ol {
  list-style: none;
  margin: 0;
  padding: 0 4px;
}

.contact-history li {
  border-left: 2px solid var(--el-border-color-light);
  padding: 0 0 16px 14px;
}

.contact-history li > div {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
  color: var(--el-text-color-secondary);
}

.contact-history li p {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.contact-history small {
  display: block;
  color: var(--el-text-color-secondary);
}

.exception-panel :deep(.el-date-editor) {
  max-width: 100%;
}

.exception-panel :deep(.el-alert) {
  margin-bottom: 14px;
}

@media(max-width: 760px) {
  .exception-header {
    flex-direction: column;
    align-items: stretch;
  }
  .exception-card {
    padding: 14px;
  }
  .exception-card header {
    align-items: flex-start;
  }
  .exception-card dl {
    grid-template-columns: 70px minmax(0, 1fr);
  }
}
</style>
