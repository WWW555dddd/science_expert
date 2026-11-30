<template>
  <el-form label-position="top" class="arrangement" :disabled="busy" @submit.prevent>
    <h4>派单安排</h4>
    <template v-if="missingConditions">
      <p class="hint">请核对历史资料，补充本次派单的服务条件。这些内容只保存在派单安排中。</p>
      <div class="fields">
        <el-form-item v-if="!demand.serviceType?.trim()" label="服务类型" required>
          <el-select v-model="draft.serviceType" aria-label="派单服务类型">
            <el-option v-for="(label,code) in serviceTypes" :key="code" :value="code" :label="label" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!demand.region?.trim()" label="费用地区" required>
          <el-select v-model="draft.region" aria-label="派单费用地区">
            <el-option v-for="(label,code) in regions" :key="code" :value="code" :label="label" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!demand.serviceLocation?.trim()" label="服务地点（选填）">
          <el-input v-model="draft.serviceLocation" maxlength="255" />
        </el-form-item>
      </div>
      <el-form-item v-if="!demand.serviceScope?.trim()" label="服务范围" required>
        <el-input v-model="draft.serviceScope" type="textarea" maxlength="1000" />
      </el-form-item>
    </template>
    <el-alert
      v-if="unsupportedDemand"
      type="warning"
      title="原需求使用的服务类型或地区已不适用于当前测算。请退回需求方更新，再办理受理和预算审批。"
      :closable="false"
    />
    <div class="fields">
      <el-form-item label="工作日期" required class="work-date">
        <el-date-picker
          v-model="workDateRange"
          type="daterange"
          value-format="YYYY-MM-DD"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          range-separator="至"
          :clearable="false"
          unlink-panels
        />
      </el-form-item>
    </div>
    <p v-if="demand.expectedStart && demand.expectedEnd">需求允许的服务日期　{{ displayDate(demand.expectedStart) }} 至 {{ displayDate(demand.expectedEnd) }}</p>
    <p v-else-if="demand.expectedStart">按原需求，服务日期不得早于 {{ displayDate(demand.expectedStart) }}。</p>
    <p v-else-if="demand.expectedEnd">按原需求，服务日期不得晚于 {{ displayDate(demand.expectedEnd) }}。</p>
    <p v-else class="hint">历史需求未记录服务日期，请选择本次工作日期。</p>
    <el-alert
      title="仅选择工作日期；每个选中日期的具体工作时间以参与专家的常规服务时间表为准。"
      type="info"
      :closable="false"
      show-icon
    />
    <el-alert
      v-if="outsideDemand"
      type="warning"
      title="计划时间超出已受理需求，请在需求时段内安排，或退回需求方变更。"
      :closable="false"
    />
    <el-alert v-if="expired" title="服务计划已过期，请调整时间并重新邀请专家。" type="warning" :closable="false" />
    <h4>参与专家</h4>
    <el-alert
      v-if="availabilityLoading"
      title="正在按任务时段查询空闲专家…"
      type="info"
      :closable="false"
    />
    <el-alert
      v-else-if="availabilityError"
      :title="availabilityError"
      type="error"
      :closable="false"
    >
      <el-button link type="primary" @click="loadExperts()">重试</el-button>
    </el-alert>
    <el-alert
      v-else-if="draft.plannedStart && draft.plannedEnd && !availableUserIds.size"
      title="当前任务时段没有符合正常接单、服务时间和任务空闲条件的专家。"
      type="warning"
      :closable="false"
    />
    <el-alert
      v-if="!availabilityLoading && !availabilityError && draft.plannedStart && draft.plannedEnd && selectedUnavailable.length"
      :title="'请重新核对已选专家：' + selectedUnavailable.join('、')"
      type="warning"
      :closable="false"
    />
    <p v-if="draft.experts.length > 1" class="hint">请选择一位牵头专家，其余专家承担协作职责。</p>
    <el-alert v-if="invalidLead" title="请为这组专家重新指定一位牵头专家。" type="warning" :closable="false" />
    <el-alert
      v-if="reviewerConflict"
      title="已选专家中包含当前生效预算的审批人。请替换或移除该专家后再发送邀请或确认派单。"
      type="warning"
      :closable="false"
    />
    <div v-for="(e,index) in draft.experts" :key="index" class="expert">
      <el-form-item label="专家" required>
        <el-select
          v-model="e.userId"
          filterable
          placeholder="选择专家"
          aria-label="选择专家"
          @visible-change="open => open && loadExperts()"
        >
          <el-option
            v-for="u in knownExperts"
            :key="u.user_id"
            :value="u.user_id"
            :label="expertOptionLabel(u)"
            :disabled="!availableUserIds.has(Number(u.user_id)) || isBudgetReviewer(u.user_id) || draft.experts.some((other,i) => i !== index && other.userId === u.user_id)"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="职责" required>
        <el-select v-if="draft.experts.length === 1" v-model="e.responsibility" aria-label="专家职责">
          <el-option label="牵头专家" value="LEAD_EXPERT" />
          <el-option label="协作专家" value="COLLABORATOR" />
        </el-select>
        <el-radio
          v-else
          :model-value="leadIndex"
          :value="index"
          name="arrangement-lead"
          @update:model-value="chooseLead"
        >{{ leadIndex === index ? '牵头专家' : '设为牵头' }}</el-radio>
      </el-form-item>
      <el-form-item
        label="本专家工作天数（天）"
        :error="e.workDays != null && !positiveInteger(e.workDays,365) ? '请输入 1 至 365 的整数' : ''"
        required
      >
        <el-input-number
          v-model="e.workDays"
          :controls="false"
          :step="1"
          placeholder="1 至 365"
          aria-label="本专家工作天数（天）"
        />
      </el-form-item>
      <div class="expert-state">
        <el-tag :type="invitationFor(e)?.reply_status === 'ACCEPTED' ? 'success' : 'info'">{{ expertStatus(e) }}</el-tag>
        <el-button link @click="removeExpert(index)">移除专家</el-button>
      </div>
    </div>
    <el-button @click="addExpert">添加专家</el-button>
    <h4>派单费用测算</h4>
    <div aria-live="polite">
      <p>整单已批准预算 <strong>{{ money(item.approved_budget) }}</strong></p>
      <p v-if="!quoteReady" class="hint">请选择服务类型、地区和专家，并为每位专家填写工作天数（1 至 365 天）。</p>
      <p v-else-if="quotePending">正在按当前安排测算…</p>
      <el-alert v-else-if="quoteError" :title="quoteError" type="error" :closable="false">
        <el-button link type="primary" @click="retry++">重试测算</el-button>
      </el-alert>
      <template v-if="quote">
        <PreparationEstimate title="本次派单预估" :estimate="quote.estimate" :experts="experts" />
        <el-alert
          v-if="quote.status === 'OVER'"
          type="warning"
          :closable="false"
          :title="'预算缺口 ' + money(Math.abs(quote.difference)) + '，请调整安排或申请增额。'"
        />
        <p v-else>预算可覆盖本次安排，余额 <strong>{{ money(quote.difference) }}</strong></p>
      </template>
    </div>
    <div v-if="quote?.status === 'OVER' && item.canAdjust" class="adjustment">
      <h4>派单前申请增额</h4>
      <el-form-item label="拟调整后预算总额（元）" required>
        <el-input-number
          v-model="adjustAmount"
          :precision="2"
          :max="999999999999.99"
          :controls="false"
          :placeholder="String(quote.estimate.total)"
          aria-label="拟调整后预算总额"
        />
      </el-form-item>
      <p v-if="validAmount(adjustAmount)">申请增加 {{ money(adjustAmount - quote.approvedBudget) }}</p>
      <el-form-item label="调整原因" required>
        <el-input v-model="adjustReason" type="textarea" maxlength="1000" />
      </el-form-item>
      <el-button type="primary" :disabled="!canRequestAdjustment" @click="adjust">提交增额申请</el-button>
    </div>
    <p v-if="!item.canArrange" class="hint">预算调整待审期间可以保存草稿，审批完成后继续派单。</p>
    <el-alert
      v-if="!effectiveReviewer"
      type="warning"
      title="缺少生效预算的审批人记录。请点击「退回需求方变更服务条件」，由需求方补齐需求并重新办理预算审批，再发送邀请。"
      :closable="false"
    />
    <el-button
      v-if="item.canArrange && pendingInvites.length"
      :disabled="!inviteReady || !canDispatch"
      type="primary"
      @click="save('invitations')"
    >{{ pendingInvites.some(hadInvite) ? '发送更新邀请' : '发送邀请' }}</el-button>
    <p>所有受邀专家接受后，经办可确认建单。执行节点由本单唯一专家或牵头专家在工单中安排。</p>
    <div class="actions">
      <el-button @click="save('arrangement')">保存草稿</el-button>
      <el-button
        v-if="item.canArrange && canPlan"
        :disabled="!canDispatch || !inviteReady || !item.report_id || !item.credit_id"
        type="primary"
        @click="save('confirm')"
      >确认安排并建单</el-button>
    </div>
  </el-form>
</template>

<script setup>
import {
  computed,
  ref,
  watch
} from 'vue'
import {
  ElMessage
} from 'element-plus'
import {
  estimateArrangement,
  availableExperts as listAvailableExperts
} from '@/api/expert/servicePreparation'
import {
  money,
  positiveInteger,
  validAmount
} from './preparationLabels'
import {
  calendarDate,
  dateRangeError,
  dateRangeExpired,
  displayDate,
  outsideDateRange
} from './scheduleTime'
import PreparationEstimate from './PreparationEstimate.vue'

const { service_service_type, service_region } = useDict('service_service_type','service_region')
const serviceTypes = computed(() => Object.fromEntries(service_service_type.value.map(o => [o.value,o.label])))
const regions = computed(() => Object.fromEntries(service_region.value.map(o => [o.value,o.label])))
const props = defineProps({
  item: {
    type: Object,
    required: true
  },
  experts: {
    type: Array,
    default: () => []
  },
  busy: Boolean
})
const emit = defineEmits(['act', 'refresh-options'])
const demand = props.item.demand || {}
const saved = typeof props.item.arrangement === 'string' ? JSON.parse(props.item.arrangement) : props.item
  .arrangement
const conditionKeys = ['serviceType', 'region', 'serviceScope', 'serviceLocation']
const missingConditions = conditionKeys.some(key => !demand[key]?.trim())
const unsupportedDemand = computed(() => (service_service_type.value.length && demand.serviceType && !serviceTypes.value[demand.serviceType]) ||
  (service_region.value.length && demand.region && !regions.value[demand.region]))
const draft = ref({
  ...Object.fromEntries(conditionKeys.map(key => [key, demand[key]?.trim() ? demand[key] : saved?.[key]])),
  plannedStart: calendarDate(saved?.plannedStart ?? demand.expectedStart),
  plannedEnd: calendarDate(saved?.plannedEnd ?? demand.expectedEnd),
  experts: (saved?.experts || []).filter(Boolean).map(e => ({
    userId: e.userId,
    responsibility: e.responsibility,
    workDays: (e.billingUnit ?? 'DAY') === 'DAY' ? e.workDays : undefined
  })),
  nodes: []
})
const workDateRange = computed({
  get() {
    return draft.value.plannedStart && draft.value.plannedEnd
      ? [draft.value.plannedStart, draft.value.plannedEnd]
      : null
  },
  set(value) {
    draft.value.plannedStart = value?.[0] || null
    draft.value.plannedEnd = value?.[1] || null
  }
})

const expertCandidates = ref([])
const availabilityLoading = ref(false)
const availabilityError = ref('')
let availabilityRequest = 0
let availabilityTimer

const availableUserIds = computed(() =>
  new Set(expertCandidates.value.filter(item => item.available).map(item => Number(item.user_id)))
)
const knownExperts = computed(() => {
  const rows = new Map()
  for (const e of draft.value.experts) {
    if (e.userId) rows.set(Number(e.userId), props.experts.find(u => Number(u.user_id) === Number(e.userId))
      || { user_id: e.userId, real_name: `用户 ${e.userId}` })
  }
  for (const expert of expertCandidates.value) rows.set(Number(expert.user_id), expert)
  return [...rows.values()]
})
const selectedUnavailable = computed(() => draft.value.experts
  .filter(expert => expert.userId && !availableUserIds.value.has(Number(expert.userId)))
  .map(expert => expertOptionLabel(knownExperts.value.find(item => Number(item.user_id) === Number(expert.userId)))))

async function loadExperts() {
  clearTimeout(availabilityTimer)
  const request = ++availabilityRequest
  if (!draft.value.plannedStart || !draft.value.plannedEnd) {
    expertCandidates.value = []
    availabilityError.value = ''
    availabilityLoading.value = false
    return
  }
  availabilityLoading.value = true
  availabilityError.value = ''
  try {
    const result = await listAvailableExperts(
      draft.value.plannedStart,
      draft.value.plannedEnd,
      props.item.preparation_id, true
    )
    if (request === availabilityRequest) expertCandidates.value = result.data || []
  } catch (error) {
    if (request === availabilityRequest) {
      expertCandidates.value = []
      availabilityError.value = error?.message || '可接单专家查询失败'
    }
  } finally {
    if (request === availabilityRequest) availabilityLoading.value = false
  }
}

watch(() => [draft.value.plannedStart, draft.value.plannedEnd], () => {
  clearTimeout(availabilityTimer)
  availabilityRequest++
  expertCandidates.value = []
  availabilityLoading.value = !!(draft.value.plannedStart && draft.value.plannedEnd)
  availabilityError.value = ''
  availabilityTimer = setTimeout(() => loadExperts(), 220)
}, { immediate: true })
function refreshEstimate() {
  retry.value++
}

defineExpose({
  refreshEstimate
})

const activeInvitations = computed(() => (props.item.invitations || []).filter(i => !i.cancelled_at).map(i => ({
  ...i,
  service: typeof i.snapshot === 'string' ? JSON.parse(i.snapshot) : i.snapshot
})))

function invitationFor(expert) {
  const a = draft.value
  return activeInvitations.value.find(i => {
    const s = i.service
    return i.user_id === expert.userId && i.responsibility === expert.responsibility &&
      s && (s.billingUnit ?? 'DAY') === 'DAY' && s.workDays === expert.workDays && (s.region || '') === (a.region || '') &&
      s.serviceType === a.serviceType && s.serviceScope === a.serviceScope &&
      (s.serviceLocation || '') === (a.serviceLocation || '') &&
      calendarDate(s.plannedStart) === calendarDate(a.plannedStart) && calendarDate(s.plannedEnd) ===
      calendarDate(a.plannedEnd)
  })
}

const hadInvite = e => props.item.invitations?.some(i => i.user_id === e.userId)
const leadIndex = computed(() => {
  const experts = draft.value.experts
  if (experts.some(e => !['LEAD_EXPERT', 'COLLABORATOR'].includes(e.responsibility))) return -1
  return experts.filter(e => e.responsibility === 'LEAD_EXPERT').length === 1 ? experts.findIndex(e => e
    .responsibility === 'LEAD_EXPERT') : -1
})
const invalidLead = computed(() => {
  const experts = draft.value.experts
  return experts.length > 1 && (leadIndex.value < 0 || (!experts[leadIndex.value].userId && experts.filter(
    e => e.userId).length > 1))
})

function chooseLead(index) {
  draft.value.experts.forEach((expert, i) => {
    expert.responsibility = i === index ? 'LEAD_EXPERT' : 'COLLABORATOR'
  })
}

function addExpert() {
  const experts = draft.value.experts
  const needsLead = !experts.length || (experts.length === 1 && experts[0].responsibility !== 'LEAD_EXPERT')
  experts.push({
    responsibility: needsLead ? 'LEAD_EXPERT' : 'COLLABORATOR'
  })
}

function removeExpert(index) {
  const removedLead = leadIndex.value === index
  draft.value.experts.splice(index, 1)
  if (removedLead && draft.value.experts.length > 1) chooseLead(0)
}

const expertStatus = e => ({
  PENDING: '待回复',
  ACCEPTED: '已接受',
  DECLINED: '已拒绝'
})[invitationFor(e)?.reply_status] || (hadInvite(e) ? '待重新邀请' : '尚未邀请')
const pendingInvites = computed(() => draft.value.experts.filter(e => e.userId && !invitationFor(e)))
const selectedExperts = computed(() => knownExperts.value.filter(u => draft.value.experts.some(e => e.userId === u
  .user_id)))
const expertOptionLabel = expert => {
  const suffix = []
  if (expert.service_status === 'AVAILABLE' && expert.review_status === 'APPROVED') suffix.push('正常接单')
  if (expert.availabilityReason) suffix.push(expert.availabilityReason)
  if (expert.available === undefined) suffix.push(availabilityLoading.value ? '查询中' : '当前未列入可选专家')
  if (isBudgetReviewer(expert.user_id)) suffix.push('当前预算审批人')
  return suffix.length ? `${expert.real_name}（${suffix.join('、')}）` : expert.real_name
}
const canPlan = computed(() => props.item.allAccepted && activeInvitations.value.length === draft.value.experts
  .length &&
  draft.value.experts.length > 0 && draft.value.experts.every(e => invitationFor(e)?.reply_status ===
    'ACCEPTED'))
const expired = computed(() => dateRangeExpired(draft.value.plannedEnd))
const quoteReady = computed(() => {
  const a = draft.value
  return !!a.serviceType && !!a.region && a.experts.length > 0 && a.experts.length <=
    100 &&
    a.experts.every(e => e.userId && positiveInteger(e.workDays, 365)) && new Set(a.experts.map(e => e
      .userId)).size === a.experts.length
})
const outsideDemand = computed(() => outsideDateRange(draft.value.plannedStart, draft.value.plannedEnd,
  demand.expectedStart, demand.expectedEnd))
const arrangementComplete = computed(() => quoteReady.value && !dateRangeError(draft.value.plannedStart, draft
    .value.plannedEnd, true) &&
  !!draft.value.serviceScope?.trim() && draft.value.experts.every(e => selectedExperts.value.some(u => u
    .user_id === e.userId) && availableUserIds.value.has(Number(e.userId))) &&
  !outsideDemand.value && !invalidLead.value && draft.value.experts.every(e => ['LEAD_EXPERT', 'COLLABORATOR']
    .includes(e.responsibility)))
const inviteReady = computed(() => arrangementComplete.value && !expired.value)

function arrangement() {
  const plannedStart = calendarDate(draft.value.plannedStart)
  const plannedEnd = calendarDate(draft.value.plannedEnd)
  return {
    ...draft.value,
    plannedStart: plannedStart ? `${plannedStart}T00:00:00` : null,
    plannedEnd: plannedEnd ? `${plannedEnd}T23:59:59` : null,
    experts: draft.value.experts.map(e => ({
      userId: e.userId,
      responsibility: e.responsibility,
      billingUnit: 'DAY',
      workDays: e.workDays
    })),
    nodes: []
  }
}

const quote = ref(null),
  quotePending = ref(false),
  quoteError = ref(''),
  retry = ref(0)
const quoteBasis = computed(() => JSON.stringify([draft.value.serviceType, draft.value.region, draft.value
  .plannedStart, draft.value.plannedEnd, draft.value.experts.map(e => [e.userId, e.workDays])
]))
const effectiveReviewer = computed(() => props.item.effectiveBudgetReviewerId)
const isBudgetReviewer = id => effectiveReviewer.value != null && String(id) === String(effectiveReviewer.value)
const reviewerConflict = computed(() => draft.value.experts.some(e => isBudgetReviewer(e.userId)))
const canDispatch = computed(() => quote.value?.status === 'WITHIN' && !!effectiveReviewer.value && !
  reviewerConflict.value)
const adjustAmount = ref(),
  adjustReason = ref('')
const canRequestAdjustment = computed(() => quote.value?.status === 'OVER' && props.item.canAdjust &&
  arrangementComplete.value && validAmount(adjustAmount.value) &&
  adjustAmount.value >= quote.value.estimate.total && !!adjustReason.value.trim())
watch([quoteBasis, retry], (_values, _old, onCleanup) => {
  let active = true,
    timer
  onCleanup(() => {
    active = false;
    clearTimeout(timer)
  })
  quote.value = null
  quoteError.value = ''
  quotePending.value = quoteReady.value
  if (!quoteReady.value) return
  timer = setTimeout(async () => {
    try {
      const result = await estimateArrangement(props.item.preparation_id, arrangement())
      if (active) {
        quote.value = result.data
        if (result.data.status === 'OVER' && (adjustAmount.value == null || adjustAmount.value <
            result.data.estimate.total)) adjustAmount.value = result.data.estimate.total
      }
    } catch (error) {
      if (active) quoteError.value = error?.message || '测算未完成，请重试。'
    } finally {
      if (active) quotePending.value = false
    }
  }, 260)
}, {
  immediate: true,
  flush: 'sync'
})

function adjust() {
  if (!props.busy && canRequestAdjustment.value) emit('act', 'budget', {
    amount: adjustAmount.value,
    reason: adjustReason.value.trim(),
    revision: props.item.revision,
    arrangement: arrangement()
  })
}

function save(action) {
  if (props.busy || (action !== 'arrangement' && (!props.item.canArrange || !canDispatch.value))) return
  const a = arrangement()
  let error = a.experts.some(e => e.workDays != null && !positiveInteger(e.workDays, 365)) ?
    '已填写的专家工作天数须为 1 至 365 的整数' :
    dateRangeError(draft.value.plannedStart, draft.value.plannedEnd, action !== 'arrangement')
  if (outsideDemand.value) error = '工作日期须在需求允许的日期范围内'
  if (invalidLead.value) error = '多专家服务须指定一位牵头专家'
  if (action !== 'arrangement' && expired.value) error = '服务计划已过期，请调整时间并重新邀请专家'
  if (error) {
    ElMessage.error(error);
    return
  }
  emit('act', action, {
    revision: props.item.revision,
    arrangement: a
  })
}
</script>
<style scoped>
.arrangement {
  margin: 20px 0;
  border-top: 1px solid var(--el-border-color-light)
}

h4 {
  margin: 18px 0 12px
}

.fields,.expert {
  display: grid;
  grid-template-columns: repeat(auto-fit,minmax(min(180px,100%),1fr));
  gap: 4px 14px
}
.work-date {
  grid-column: 1 / -1
}
.work-date :deep(.el-date-editor) {
  width: 100%
}

.expert {
  padding: 12px 16px;
  margin: 10px 0;
  background: var(--el-fill-color-light);
  border-radius: 8px;
  align-items: center
}

.expert :deep(.el-form-item) {
  margin-bottom: 10px
}

.expert :deep(.el-form-item.is-error) {
  margin-bottom: 18px
}

.expert-state,.actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px
}

.actions {
  margin-top: 16px
}

.node {
  container-type: inline-size;
  min-width: 0;
  margin: 10px 0;
  padding: 12px 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px
}

.node-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px
}

.node-fields {
  display: grid;
  grid-template-columns: minmax(0,1.3fr) minmax(0,1fr) minmax(0,1.4fr);
  align-items: start;
  gap: 12px
}

.node-fields :deep(.el-form-item) {
  min-width: 0;
  margin: 0
}

.node-fields :deep(.el-form-item__content),.node-fields :deep(.node-deadline-picker) {
  width: 100%;
  min-width: 0
}

@container (max-width:650px) {
  .node-fields {
    grid-template-columns: minmax(0,1fr) minmax(0,1fr)
  }
  .node-fields :deep(.el-form-item:last-child) {
    grid-column: 1/-1
  }
}

@container (max-width:420px) {
  .node-fields {
    grid-template-columns: minmax(0,1fr)
  }
}

.hint,.adjustment {
  margin: 14px 0
}

.hint {
  color: var(--el-text-color-secondary);
  font-size: 14px
}

.adjustment {
  max-width: 700px
}

.fields :deep(.el-date-editor),.expert :deep(.el-input-number) {
  width: 100%
}

@media(max-width:620px) {
  .expert,.fields {
    grid-template-columns: minmax(0,1fr)
  }
  .actions :deep(.el-button) {
    margin-left: 0
  }
}
</style>
