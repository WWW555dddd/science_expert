<template>
  <section class="preparations" v-loading="busy">
    <header class="panel-head">
      <h3>{{ orderId ? '原需求与办理人员' : opts.create && !opts.isWorker ? '我的需求' : opts.isWorker ? '服务需求与派单' : '服务需求' }}</h3>
      <div class="tools">
        <RuleVersionForm v-if="!orderId" finance @change="standardPublished" />
        <el-button v-if="!orderId && opts.create" type="primary" @click="openCreate">提交服务需求</el-button>
      </div>
    </header>
    <ServiceSearchFields v-if="!orderId" :statuses="states" @search="applyFilter" />
    <div class="tools selector">
      <el-select
        v-if="!orderId && rows.length"
        v-model="selected"
        filterable
        placeholder="选择服务需求"
        aria-label="选择服务需求"
        @change="show"
      >
        <el-option
          v-for="r in rows"
          :key="r.preparation_id"
          :value="r.preparation_id"
          :label="r.source_ref + ' · ' + statusLabel(r.status)"
        />
      </el-select>
      <el-button :loading="reading" @click="demandConflict ? refreshDemand() : reload()">刷新</el-button>
    </div>
    <pagination v-if="!orderId && matched > filter.pageSize" v-model:page="filter.pageNum" v-model:limit="filter.pageSize" :total="matched" @pagination="reload()" />
    <el-alert v-if="loadError" type="error" title="当前需求无法查看，请从服务工单列表核对本人可见的工单，或刷新重试。" :closable="false" />
    <el-empty
      v-else-if="!reading && !rows.length && !item"
      :description="orderId ? '此工单没有关联站内服务需求' : '暂无待建单的服务需求'"
    />
    <article v-if="item" :key="detailKey" @input="detailEdited = true" @change="detailEdited = true">
      <header class="item-head">
        <strong>{{ item.source_ref }}</strong>
        <el-tag>{{ statusLabel(item.status) }}</el-tag>
      </header>
      <PreparationPeople :record="item" :accounts="staffAccounts" />
      <DemandSummary v-if="item.demand" :demand="item.demand" />
      <div v-if="latestFiles.length">
        <strong>本版需求材料</strong>
        <el-button
          v-for="file in latestFiles"
          :key="file.fileId"
          link
          type="primary"
          @click="api.downloadDemandAttachment(item.preparation_id,item.demandVersion,file)"
        >{{ file.fileName }}</el-button>
      </div>
      <dl v-if="!item.demand && item.audit_fact" class="audit">
        <dt>历史审核依据</dt>
        <dd>{{ item.audit_fact }}</dd>
      </dl>
      <PreparationEstimate
        v-if="item.status === 'INTAKE' && item.initialEstimate"
        title="需求参考初算"
        :estimate="item.initialEstimate"
      />
      <el-collapse v-if="item.demandHistory?.length || item.intakeHistory?.length" class="history">
        <el-collapse-item title="需求版本与受理记录" name="history">
          <article v-for="v in item.demandHistory" :key="v.version" class="record">
            <strong>需求版本 {{ v.version }}</strong>
            <p>{{ v.submitterName }} 提交于 {{ dateText(v.submittedAt) }}</p>
            <template v-if="v.version !== item.demandVersion">
              <DemandSummary v-if="v.demand" :demand="v.demand" />
              <el-button
                v-for="file in v.attachments"
                :key="file.fileId"
                link
                type="primary"
                @click="api.downloadDemandAttachment(item.preparation_id,v.version,file)"
              >{{ file.fileName }}</el-button>
            </template>
            <div
              v-for="r in (item.intakeHistory || []).filter(i => i.version === v.version)"
              :key="r.reviewedAt"
              class="intake-record"
            >
              <strong>{{ decisions[r.decision] }}</strong><template v-if="r.reviewerName"> · {{ r.reviewerName }}</template> · {{ dateText(r.reviewedAt) }}<p v-if="r.note">受理意见　{{ r.note }}</p>
            </div>
          </article>
        </el-collapse-item>
      </el-collapse>
      <div v-for="r in item.demandReturns" :key="r.version" class="record">
        <strong>经办退回需求 · 版本 {{ r.version }}</strong>
        <p>{{ r.returnedByName }}　{{ dateText(r.returned_at) }}　{{ r.reason }}</p>
      </div>
      <div
        v-if="lastDecision && ['RETURN','REJECT'].includes(lastDecision.decision) && ['REVISION','REJECTED'].includes(item.status)"
        class="feedback"
      >
        <strong>{{ decisions[lastDecision.decision] }}</strong>
        <p>{{ lastDecision.note }}</p>
      </div>
      <el-form v-if="item.canIntake" label-position="top" class="intake" @submit.prevent>
        <h4>受理需求 · 版本 {{ item.demandVersion }}</h4>
        <el-alert v-if="demandConflict" type="warning" :title="demandConflict" :closable="false">
          <el-button link type="primary" :loading="reading" @click="refreshDemand">刷新需求并保留受理意见</el-button>
        </el-alert>
        <p>受理后，预算会送至本机构财务共享待办。任一合资格人员即可办理。</p>
        <el-form-item label="受理意见">
          <el-input v-model="intakeNote" type="textarea" maxlength="1000" placeholder="退回或拒绝时请说明原因" />
        </el-form-item>
        <div class="tools">
          <el-button
            :disabled="!!demandConflict"
            type="primary"
            @click="intake('APPROVE')"
          >受理通过</el-button>
          <el-button :disabled="!!demandConflict || !intakeNote.trim()" @click="intake('RETURN')">退回需求修改</el-button>
          <el-button
            :disabled="!!demandConflict || !intakeNote.trim()"
            type="danger"
            plain
            @click="intake('REJECT')"
          >拒绝需求</el-button>
        </div>
      </el-form>
      <div v-if="!item.canIntake && intakeNote" class="record">
        <strong>本页尚未提交的受理意见</strong>
        <p>{{ intakeNote }}</p>
      </div>
      <el-button v-if="item.canResubmit" type="primary" @click="openRevision">修改并重新提交需求</el-button>
      <el-button v-if="item.canReturnDemand" @click="returnDemand">退回需求方变更服务条件</el-button>
      <PreparationStaff
        v-if="item.canStaff"
        :item="item"
        :options="opts"
        :busy="busy"
        @save="data => act('staffing',data)"
      />
      <el-collapse v-if="item.staffHistory?.length" class="history">
        <el-collapse-item title="人员指派记录">
          <div v-for="s in item.staffHistory" :key="s.version" class="record">
            <strong>{{ s.changedByName }} · {{ dateText(s.changed_at) }}</strong>
            <p>{{ s.reason }}</p>
            <PreparationPeople :record="s" :accounts="staffAccounts" history />
          </div>
        </el-collapse-item>
      </el-collapse>
      <PreparationBudget
        v-if="budgetVisible"
        :item="item"
        :busy="busy"
        :experts="opts.experts"
        @act="act"
      />
      <PreparationArrangement
        v-if="item.canSave || item.canArrange"
        ref="arrangementForm"
        :item="item"
        :experts="opts.experts"
        :busy="busy"
        @act="act"
        @refresh-options="refreshOptions"
      />
      <el-collapse v-if="item.invitations?.length" class="history">
        <el-collapse-item title="邀请记录" name="invitations">
          <div v-for="i in [...item.invitations].reverse()" :key="i.invitation_id" class="record">
            <div class="tools">
              <strong>{{ i.expertName }}</strong>
              <el-tag
                size="small"
                :type="!i.cancelled_at && i.reply_status === 'ACCEPTED' ? 'success' : 'info'"
              >{{ inviteStatus(i) }}</el-tag>
              <el-button
                v-if="item.canArrange && !i.cancelled_at"
                link
                type="danger"
                @click="cancelInvite(i)"
              >取消邀请</el-button>
            </div>
            <p>预计工作量　{{ invitationWorkload(i) }} · 邀请于 {{ dateText(i.invited_at) }}<span v-if="i.replied_at"> · 回复于 {{ dateText(i.replied_at) }}</span></p>
            <p v-if="i.reply_note">回复　{{ i.reply_note }}</p>
            <p v-if="i.cancelled_at">取消原因　{{ i.cancel_note }}</p>
          </div>
        </el-collapse-item>
      </el-collapse>
    </article>
    <el-dialog
      v-model="editing"
      :title="revisionId ? '修改并重新提交需求' : '提交服务需求'"
      append-to-body
      width="min(680px,94vw)"
      :show-close="!busy"
      :close-on-click-modal="!busy"
      :close-on-press-escape="!busy"
    >
      <el-form v-if="editing" label-position="top" :disabled="busy" @submit.prevent>
        <el-form-item label="需求编号">
          <strong v-if="source.previewRef">{{ source.previewRef }}</strong>
          <span v-else-if="numberLoading">正在读取编号…</span>
          <el-button v-else link type="primary" @click="loadNumber">重试读取编号</el-button>
        </el-form-item>
        <div class="owners">
          <el-form-item label="需求方">
            <span>{{ userStore.nickName || '当前登录人' }}</span>
          </el-form-item>
          <el-form-item label="经办人员" required>
            <strong v-if="revisionId">{{ item?.businessOperatorName }}</strong>
            <el-select
              v-else
              v-model="source.businessOperatorId"
              placeholder="选择经办人员"
              aria-label="经办人员"
              filterable
            >
              <el-option
                v-for="u in availableWorkers"
                :key="u.user_id"
                :label="accountLabel(u)"
                :value="u.user_id"
              />
            </el-select>
          </el-form-item>
        </div>
        <el-alert
          v-if="revisionId && demandConflict"
          type="warning"
          :title="demandConflict"
          :closable="false"
        >
          <el-button link type="primary" :loading="reading" @click="refreshDemand">读取最新版本并保留本次修改</el-button>
        </el-alert>
        <div v-if="revisionId && source.refreshed" class="record">
          <strong>最新需求 · 版本 {{ item.demandVersion }} · {{ statusLabel(item.status) }}</strong>
          <DemandSummary :demand="item.demand" />
          <p>{{ item.canResubmit ? '请核对下方修改后重新提交。' : '当前版本已进入其他办理环节，本次填写的内容仍可查看。' }}</p>
        </div>
        <DemandFields v-model="source.demand" />
        <el-form-item label="原始需求材料（选填）">
          <div class="materials">
            <div v-for="file in source.retained" :key="file.fileId">{{ file.fileName }}
              <el-button
                link
                :disabled="busy"
                @click="source.retained = source.retained.filter(x => x.fileId !== file.fileId)"
              >从本版移除</el-button>
            </div>
            <el-upload
              v-model:file-list="source.uploads"
              multiple
              :auto-upload="false"
              :disabled="busy"
              :accept="acceptedFiles"
            >
              <el-button :disabled="busy">选择附件</el-button>
              <template #tip>
                <div class="el-upload__tip">随需求提交。支持 PDF、Word、TXT、Markdown、JPG、PNG，每个文件最多 10 MB。</div>
              </template>
            </el-upload>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="busy" @click="editing = false">取消</el-button>
        <el-button
          :loading="busy"
          :disabled="numberLoading || !source.previewRef || (revisionId && (!!demandConflict || !item?.canResubmit))"
          type="primary"
          @click="submitDemand"
        >{{ revisionId ? '重新提交需求' : '提交需求' }}</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
import { acceptedFiles, uploadError } from './serviceUpload'
import {
  computed,
  onMounted,
  onBeforeUnmount,
  ref,
  watch
} from 'vue'
import {
  ElMessage,
  ElMessageBox
} from 'element-plus'
import useUserStore from '@/store/modules/user'
import * as api from '@/api/expert/servicePreparation'
import DemandFields from './DemandFields.vue'
import DemandSummary from './DemandSummary.vue'
import PreparationBudget from './PreparationBudget.vue'
import ServiceSearchFields from './ServiceSearchFields.vue'
import PreparationStaff from './PreparationStaff.vue'
import PreparationPeople from './PreparationPeople.vue'
import PreparationEstimate from './PreparationEstimate.vue'
import {
  pauseBackgroundSync,
  sameSnapshot
} from './backgroundSync'
import PreparationArrangement from './PreparationArrangement.vue'
import RuleVersionForm from './RuleVersionForm.vue'
import {
  accountLabel,
  dateText,
  decisions,
  demandError,
  demandSubmission,
  editableDemand,
  formatExpertWorkload,
  states
} from './preparationLabels'

const filter = ref({pageNum:1,pageSize:20}), matched = ref(0)
function applyFilter(values) {
  filter.value = {...values,pageNum:1,pageSize:filter.value.pageSize}
  reload()
}
const props = defineProps({
  preparationId: String,
  orderId: String
})
const emit = defineEmits(['open-order', 'staff-changed'])
const userStore = useUserStore()
const opts = ref({}),
  rows = ref([]),
  selected = ref(),
  item = ref(),
  busy = ref(false)
const reading = ref(true),
  loadError = ref(false),
  detailKey = ref(0),
  arrangementForm = ref()
const detailEdited = ref(false)
const editing = ref(false),
  revisionId = ref(),
  source = ref({}),
  intakeNote = ref(''),
  numberLoading = ref(false)
const demandConflict = ref('')
const latestFiles = computed(() => item.value?.demandHistory?.[0]?.attachments || [])
const staffAccounts = computed(() => ['workers', 'finance', 'reports', 'credits'].flatMap(key => opts.value[
  key] || []))
const availableWorkers = computed(() => (opts.value.workers || []).filter(u => u.user_id !== opts.value.me))
const lastDecision = computed(() => item.value?.intakeHistory?.find(r => r.version === item.value
  .demandVersion))
const budgetVisible = computed(() => item.value && (item.value.canReviseBudget || item.value.canSubmit || item
  .value.budgets?.length ||
  (!item.value.customerView && !['INTAKE', 'REVISION', 'REJECTED'].includes(item.value.status))))
const statusLabel = value => states[value] || value
const inviteStatus = i => i.cancelled_at ? '已取消' : ({
  PENDING: '待回复',
  ACCEPTED: '已接受',
  DECLINED: '已拒绝'
})[i.reply_status]

function invitationWorkload(i) {
  const s = typeof i.snapshot === 'string' ? JSON.parse(i.snapshot) : i.snapshot
  return formatExpertWorkload(s)
}

let syncingQueue = false
let detailRequest = 0,
  listRequest = 0,
  numberRequest = 0,
  initialized = false

async function standardPublished() {
  arrangementForm.value?.refreshEstimate()
  const current = item.value
  if (!current) return
  const result = await api.detail(current.preparation_id)
  if (current === item.value) {
    current.initialEstimate = result.data.initialEstimate
    current.initialEstimateError = result.data.initialEstimateError
  }
}

async function refreshDemand() {
  if (reading.value || !demandConflict.value) return
  const id = selected.value,
    request = ++detailRequest
  reading.value = true
  try {
    const {
      data
    } = await api.detail(id)
    if (request !== detailRequest || id !== selected.value) return
    if (data.order_id) {
      emit('open-order', data.order_id);
      return
    }
    if (editing.value && revisionId.value === id) {
      const form = source.value
      const latestDemand = editableDemand(data.demand)
      const merged = {...latestDemand}
      for (const key of Object.keys(form.demand)) {
        if (!sameSnapshot(form.demand[key], form.original[key])) merged[key] = form.demand[key]
      }
      const latest = data.demandHistory?.[0]?.attachments || []
      const removed = new Set((item.value?.demandHistory?.[0]?.attachments || []).filter(x => !form.retained
        .some(y => y.fileId === x.fileId)).map(x => x.fileId))
      form.retained = latest.filter(x => !removed.has(x.fileId))
      Object.assign(form, {
        version: data.demandVersion,
        original: editableDemand(data.demand),
        demand: merged,
        refreshed: true
      })
    }
    item.value = data
    const row = rows.value.find(r => r.preparation_id === id)
    if (row) row.status = data.status
    demandConflict.value = ''
  } finally {
    if (request === detailRequest) reading.value = false
  }
}

let optionsRead = null,
  optionsLoadedAt = 0

async function refreshOptions(force = false) {
  if (!force && Date.now() - optionsLoadedAt < 15000) return
  if (!optionsRead) {
    optionsRead = api.options().then(({
      data
    }) => {
      opts.value = data
      optionsLoadedAt = Date.now()
    }).finally(() => {
      optionsRead = null
    })
  }
  return optionsRead
}

function selectDetail(id) {
  selected.value = id
  if (item.value?.preparation_id !== id) item.value = null
  detailEdited.value = false
  intakeNote.value = ''
  demandConflict.value = ''
  if (editing.value) editing.value = false
  loadError.value = false
}

function pauseQueueDetail() {
  return busy.value || editing.value || detailEdited.value || pauseBackgroundSync()
}

async function show(id, background = false) {
  const request = ++detailRequest
  const silent = background === true
  if (!silent || !id) selectDetail(id)
  if (!id) {
    reading.value = false;
    return
  }
  if (!silent) reading.value = true
  try {
    const result = await api.detail(id)
    if (request !== detailRequest || (silent && pauseQueueDetail())) return
    if (silent) selectDetail(id)
    if (result.data.order_id && !props.orderId) {
      emit('open-order', result.data.order_id);
      return
    }
    item.value = result.data
    detailKey.value++
  } catch {
    if (request === detailRequest && !silent) {
      item.value = null;
      loadError.value = true
    }
  } finally {
    if (request === detailRequest) reading.value = false
  }
}

async function reload(requestedId) {
  const request = ++listRequest
    ++detailRequest
  reading.value = true
  loadError.value = false
  try {
    const [, result] = await Promise.all([refreshOptions(true), props.orderId ? api.orderDetail(props
      .orderId) : api.preparations(filter.value)
    ])
    if (request !== listRequest) return
    if (props.orderId) {
      item.value = result.data
      selected.value = result.data?.preparation_id
      detailKey.value++
      reading.value = false
      return
    }
    matched.value = result.total || 0
    rows.value = result.data
    const preferred = requestedId || selected.value
    await show(rows.value.some(row => row.preparation_id === preferred) ? preferred : rows.value[0]
      ?.preparation_id)
  } catch {
    if (request === listRequest) {
      item.value = null;
      loadError.value = true;
      reading.value = false
    }
  }
}

async function syncQueue() {
  if (props.orderId || reading.value || syncingQueue || pauseQueueDetail()) return
  const request = ++listRequest
  syncingQueue = true
  let result
  try {
    result = await api.preparations(filter.value)
  } finally {
    syncingQueue = false
  }
  if (request !== listRequest || reading.value || pauseQueueDetail()) return
  matched.value = result.total || 0
  const current = result.data.find(row => row.preparation_id === selected.value)
  if (!sameSnapshot(rows.value, result.data)) rows.value = result.data
  if (!current && (selected.value || rows.value.length)) await show(rows.value[0]?.preparation_id, true)
  else if (current && current.status !== item.value?.status) await show(current.preparation_id, true)
}

defineExpose({
  syncQueue
})
watch(() => [props.orderId, props.preparationId], () => {
  if (initialized) {
    item.value = null;
    reload(props.preparationId)
  }
})
onMounted(() => {
  initialized = true;
  reload(props.preparationId)
})
onBeforeUnmount(() => {
  detailRequest++;
  listRequest++;
  numberRequest++
})

async function loadNumber() {
  const request = ++numberRequest
  numberLoading.value = true
  try {
    const {
      data
    } = await api.nextNumber()
    if (request === numberRequest && editing.value && !revisionId.value) source.value.previewRef = data
  } catch {
    /* 请求层提示错误，表单保留重新读取入口。 */ } finally {
    if (request === numberRequest) numberLoading.value = false
  }
}

function openCreate() {
  revisionId.value = null
  const workers = availableWorkers.value
  source.value = {
    businessOperatorId: workers.length === 1 ? workers[0].user_id : undefined,
    requestId: globalThis.crypto.randomUUID?.() || Array.from(crypto.getRandomValues(new Uint32Array(4)), n =>
      n.toString(16).padStart(8, '0')).join(''),
    demand: editableDemand(),
    retained: [],
    uploads: []
  }
  editing.value = true
  loadNumber()
}

function openRevision() {
  revisionId.value = selected.value
  source.value = {
    previewRef: item.value.source_ref,
    businessOperatorId: item.value.business_operator_id,
    version: item.value.demandVersion,
    original: editableDemand(item.value.demand),
    demand: editableDemand(item.value.demand),
    retained: [...latestFiles.value],
    uploads: []
  }
  editing.value = true
}

function notify() {
  window.dispatchEvent(new Event('service-todos-changed'))
}

async function submitDemand() {
  if (busy.value || !editing.value || !source.value.previewRef || (revisionId.value && (demandConflict
      .value || !item.value?.canResubmit))) return
  const form = source.value
  const demand = demandSubmission(form.demand)
  const problem = !revisionId.value && !form.businessOperatorId ? '请选择经办人员' : demandError(demand)
  if (problem) {
    ElMessage.warning(problem);
    return
  }
  const id = revisionId.value
  busy.value = true
  try {
    const files = form.uploads.map(f => f.raw)
    for (const file of files) {
      const reason = uploadError(file)
      if (reason) {
        ElMessage.warning((file?.name || '附件') + '：' + reason)
        return
      }
    }
    const payload = id ? {
      version: form.version,
      demand,
      retainedFileIds: form.retained.map(f => f.fileId)
    } : {
      businessOperatorId: form.businessOperatorId,
      previewRef: form.previewRef,
      requestId: form.requestId,
      demand
    }
    const result = files.length ? await api.submitDemandWithFiles(id, payload, files) :
      id ? await api.act(id, 'resubmit', payload) : await api.create(payload)
    if (result.code === 409) {
      if (id) {
        demandConflict.value = result.msg || '需求版本已变化，请刷新核对。';
        return
      }
      if (result.data?.nextNumber) form.previewRef = result.data.nextNumber
      ElMessage.warning(result.msg || '编号已更新，请核对后重试。')
      return
    }
    editing.value = false
    selected.value = id || result.data
    notify()
    ElMessage.success('已提交需求，等待经办受理')
    await reload()
  } finally {
    busy.value = false
  }
}

function intake(decision) {
  if (!demandConflict.value && (decision === 'APPROVE' || intakeNote.value.trim()))
  return act('intake', {
      version: item.value.demandVersion,
      decision,
      note: intakeNote.value.trim()
    })
}

async function write(id, action, name) {
  if (busy.value || selected.value !== id) return
  busy.value = true
  try {
    const result = await action()
    if (result.code === 409) {
      if (name === 'intake' && selected.value === id) {
        demandConflict.value = result.msg || '需求版本已变化，请刷新核对。';
        return
      }
      ElMessage.warning(result.msg || '记录已更新，请刷新后核对。')
      return
    }
    ElMessage.success('已保存')
    notify()
    if (name === 'confirm' && result.data) {
      emit('open-order', result.data);
      return
    }
    await reload()
    if (props.orderId && name === 'staffing') emit('staff-changed')
  } finally {
    busy.value = false
  }
}

function act(action, data) {
  const id = selected.value
  return write(id, () => api.act(id, action, data), action)
}

async function returnDemand() {
  const current = item.value
  let response
  try {
    response = await ElMessageBox.prompt('请说明需要修改的服务条件。当前邀请将取消，需求方修改后须重新受理和审批预算。', '退回需求方', {
      inputValidator: value => !!value?.trim() && value.trim().length <= 1000 || '请输入 1 至 1000 字的变更原因'
    })
  } catch {
    return
  }
  if (item.value === current) return act('return-demand', {
    version: current.demandVersion,
    budgetRound: current.budget_round,
    revision: current.revision,
    reason: response.value.trim()
  })
}

async function cancelInvite(i) {
  const id = selected.value
  let answer
  try {
    answer = await ElMessageBox.prompt('请填写取消原因', '取消邀请', {
      inputValidator: s => !!s?.trim() || '请填写原因'
    })
  } catch {
    return
  }
  return write(id, () => api.cancelInvitation(id, i.invitation_id, {
    version: i.invitation_version,
    note: answer.value
  }))
}
</script>

<style scoped>
.audit {
  display: grid;
  grid-template-columns: minmax(100px, 24%) 1fr;
  padding: 8px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.audit dt {
  color: var(--el-text-color-secondary);
}

.audit dd {
  margin: 0;
  overflow-wrap: anywhere;
}

.preparations {
  min-width: 0
}

.panel-head,.item-head,.tools {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 12px
}

.panel-head {
  justify-content: space-between;
  margin-bottom: 16px
}

.panel-head h3 {
  margin: 0
}

.tools :deep(.el-button + .el-button) {
  margin-left: 0
}

.selector {
  margin: 12px 0 20px
}

.selector :deep(.el-select) {
  width: min(360px,100%)
}

.item-head {
  font-size: 16px
}

.item-head strong {
  overflow-wrap: anywhere
}

.history {
  margin: 16px 0
}

.owners {
  display: grid;
  grid-template-columns: repeat(2,minmax(0,1fr));
  gap: 0 16px
}

.record,.feedback {
  padding: 12px 16px;
  margin: 8px 0;
  background: var(--el-fill-color-light);
  border-radius: 6px
}

.record p,.feedback p {
  overflow-wrap: anywhere;
  white-space: pre-wrap;
  line-height: 1.6;
  margin: 6px 0
}

.intake,.intake-record {
  border-top: 1px solid var(--el-border-color-light);
  margin-top: 14px;
  padding-top: 12px
}

.intake {
  max-width: 700px
}

@media(max-width:620px) {
  .owners {
    grid-template-columns: 1fr
  }
  .selector :deep(.el-select) {
    flex: 1;
    min-width: 150px
  }
  .panel-head {
    align-items: flex-start
  }
}
</style>
