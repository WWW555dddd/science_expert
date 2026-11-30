<template>
  <section v-loading="loading" class="service-feedback">
    <el-alert v-if="failed" title="评价记录读取失败" type="error" :closable="false">
      <el-button link @click="load">重新读取</el-button>
    </el-alert>
    <template v-if="progressView === 'result'">
    <header v-if="customer || hasDuty('BUSINESS')">
      <h3>需求方结果确认</h3>
      <div v-if="hasDuty('BUSINESS') && details.decisions.at(-1)?.decision==='RETURNED'">
        <el-input ref="replyInput" v-model="replyText" placeholder="处理说明或报告修改要求"/>
        <el-button @click="reply('EXPLAINED')">登记说明</el-button>
        <el-button @click="reply('CORRECTION_REQUESTED')">请求更正报告</el-button>
      </div>
      <el-button
        v-if="newWork && customer && reportReady && !confirmed && !['RETURNED','CORRECTION_REQUESTED'].includes(details.decisions.at(-1)?.decision)"
        plain
        size="small"
        @click="open('result')"
      >办理结果确认</el-button>
    </header>
    <el-table v-if="customer || hasDuty('BUSINESS')" :data="details.decisions" empty-text="暂无服务结果确认记录">
      <el-table-column label="需求方决定" width="110">
        <template #default="{ row }">{{ labels[row.decision] }}</template>
      </el-table-column>
      <el-table-column prop="grounds" label="说明" min-width="180" />
      <el-table-column v-if="!customerOnly" prop="actor" label="办理人" width="90" />
      <el-table-column label="办理时间" width="165">
        <template #default="{ row }">{{ time(row.createdTime) }}</template>
      </el-table-column>
    </el-table>
    </template>
    <template v-if="progressView === 'evaluation'">
    <header>
      <h3>{{ customerOnly ? '我的服务评价' : '多方评价与信用' }}</h3>
      <RuleVersionForm v-if="hasDuty('CREDIT_MANAGER')" @change="load"/>
      <el-button
        v-if="newWork && reportReady && ratingEnabled && availableForms.length"
        type="primary"
        plain
        size="small"
        @click="open('rate')"
      >提交评价</el-button>
    </header>
    <p v-for="item in details.timings" :key="item.expertId + String(item.joinedAt)" class="hint">
      {{ item.expertId }} · {{ item.startMinutes == null ? '尚无启动时长记录' : '接单至启动 ' + item.startMinutes + ' 分钟' }} · 已记录超期节点 {{ item.overdueNodes }} 个
    </p>
    <div v-for="row in details.noService" :key="row.memberId" :id="'no-service-'+row.memberId">
      <span>{{row.expertId}} · 本次任职履约情况</span>
      <span v-if="row.reason"> · {{row.reason}}</span>
      <template v-else-if="newWork && reportReady">
        <el-input v-model="reasons[row.memberId]" placeholder="如核实未提供服务，填写事实依据"/>
        <el-button @click="skip(row)">确认本次未履约</el-button>
      </template>
    </div>
    <p v-if="terminated" class="hint">工单执行已终止。已有评价审核和申诉继续按原流程办理。</p>
    <p v-else-if="!reportReady" class="hint">正式报告通过后开放评价。</p>
    <p v-else-if="!customerOnly && !details.rule && !loading && !failed" class="hint">尚未启用信用规则。</p>
    <p v-if="details.rule" class="hint">
      {{ details.rule.version }} · 新评价的两项星级各占一半。审核通过后，均分低于 {{ details.rule.lowThreshold }} 星触发预警；
      信用积分变化为均分四舍五入后减 {{ details.rule.neutralScore }}。
    </p>
    <div v-if="details.credits.length" class="credits">
      <span v-for="c in details.credits" :key="c.expertId">
        {{ c.expertId }} · 本单积分 {{ signed(c.delta) }} · 有效评价 {{ c.reviewedRatings }} · 低分预警 {{ c.warnings }}
      </span>
    </div>
    <el-table :data="details.ratings" empty-text="暂无可查看的服务评价" row-key="id">
      <el-table-column type="expand" width="42">
        <template #default="{ row }">
          <div class="evidence">
            <p><strong>评价依据</strong> {{ row.grounds }}</p>
            <p>{{ row.firstDimension }} {{ row.firstScore }} 分 · {{ row.secondDimension }} {{ row.secondScore }} 分<template v-if="!customerOnly"> · 规则 {{ row.ruleVersion }}</template></p>
            <p v-if="!customerOnly">积分基准 {{ row.neutralScore }} 分。{{ row.firstDimensionCode ? '两项均分低于' : '两项均分四舍五入后不超过' }} {{ row.lowThreshold }} 星时预警。</p>
            <el-table v-if="!customerOnly" :data="eventsOf(row)" size="small">
              <el-table-column label="记录" min-width="135">
                <template #default="{ row: e }">{{ labels[e.kind] || e.kind }}</template>
              </el-table-column>
              <el-table-column prop="note" label="依据或回执" min-width="170" />
              <el-table-column label="积分" width="60">
                <template #default="{ row: e }">{{ signed(e.delta) }}</template>
              </el-table-column>
              <el-table-column label="预警" width="80">
                <template #default="{ row: e }">{{ e.warning === 'LOW_SCORE' ? '低分预警' : '—' }}</template>
              </el-table-column>
              <el-table-column prop="actor" label="办理人" width="85" />
              <el-table-column label="时间" min-width="160">
                <template #default="{ row: e }">{{ time(e.createdTime) }}</template>
              </el-table-column>
            </el-table>
          </div>
        </template>
      </el-table-column>
      <el-table-column prop="expertId" label="被评价专家" min-width="135" />
      <el-table-column v-if="!customerOnly" label="评价人" min-width="150">
        <template #default="{ row }">{{ duties[row.duty] }} · {{ row.evaluator }}</template>
      </el-table-column>
      <el-table-column label="综合星级" width="85">
        <template #default="{ row }">{{ row.overallStars }} 星</template>
      </el-table-column>
      <el-table-column label="状态" min-width="110">
        <template #default="{ row }">{{ ratingLabels[row.status] }}</template>
      </el-table-column>
      <el-table-column v-if="writable && !customerOnly" label="办理" min-width="140">
        <template #default="{ row }">
          <el-button
            v-if="canManage(row) && row.status === 'PENDING'"
            type="primary"
            link
            @click="open('review', row)"
          >审核评价</el-button>
          <el-button
            v-if="isMine(row.targetUser) && row.status === 'APPROVED'"
            link
            type="primary"
            @click="open('appeal', row)"
          >提出申诉</el-button>
          <el-button
            v-if="canManage(row) && row.status === 'APPEALED'"
            type="primary"
            link
            @click="open('resolve', row)"
          >处理申诉</el-button>
        </template>
      </el-table-column>
    </el-table>
    </template>
    <el-dialog v-model="visible" :title="titles[mode]" width="min(530px, 94vw)" append-to-body>
      <el-form label-position="top" @submit.prevent>
        <template v-if="mode === 'rate'">
          <el-form-item label="被评价专家" required>
            <el-select v-model="form.memberId">
              <el-option
                v-for="m in eligibleTargets"
                :key="m.memberId"
                :label="targetName(m)"
                :value="m.memberId"
              />
            </el-select>
          </el-form-item>
          <el-form-item v-if="availableForms.length > 1" label="本人任务职责" required>
            <el-select v-model="form.duty">
              <el-option
                v-for="f in availableForms"
                :key="f.duty"
                :label="duties[f.duty]"
                :value="f.duty"
              />
            </el-select>
          </el-form-item>
          <el-form-item :label="dimensions?.first" required>
            <el-rate v-model="form.firstScore" />
          </el-form-item>
          <el-form-item :label="dimensions?.second" required>
            <el-rate v-model="form.secondScore" />
          </el-form-item>
        </template>
        <el-form-item v-if="choices.length" label="决定" required>
          <el-select v-model="form.decision">
            <el-option v-for="c in choices" :key="c" :value="c" :label="labels[c]" />
          </el-select>
        </el-form-item>
        <el-form-item :label="mode === 'result' ? '结果确认说明' : '事实与依据'" :required="groundsRequired">
          <p v-if="mode === 'rate'" class="hint rating-hint">{{ dimensions?.hint }}</p>
          <el-input v-model="form.grounds" type="textarea" :rows="3" maxlength="1000" show-word-limit
            :placeholder="mode === 'rate' ? dimensions?.example : undefined" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button :disabled="!ready" :loading="saving" type="primary" @click="save">{{ titles[mode] }}</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
import RuleVersionForm from "./RuleVersionForm.vue"
import {
  markNoService,
  resultReply
} from "@/api/expert/serviceTask"
import {
  nextTick,
  computed,
  ref,
  watch
} from 'vue'
import {
  ElMessage
} from 'element-plus'
import {
  getFeedback,
  recordResult,
  resolveAppeal,
  reviewRating,
  submitAppeal,
  submitRating
} from '@/api/expert/serviceFeedback'

const props = defineProps({
  target: Object,
  progressView: String,
  task: {
    type: Object,
    required: true
  }
})
const emit = defineEmits(['refresh'])
const labels = {
  CORRECTION_RECEIVED: '已收到修订报告',
  EXPLAINED: '经办已说明',
  CORRECTION_REQUESTED: '已请求更正报告',
  CONFIRMED: '确认结果',
  RETURNED: '退回补充',
  APPROVED: '审核通过',
  REJECTED: '退回评价',
  UPHELD: '维持原评价',
  OVERTURNED: '撤销原评价并冲回积分',
  RATED: '提交评价',
  REVIEW_APPROVED: '审核通过',
  REVIEW_REJECTED: '退回评价',
  APPEAL_OPENED: '提出申诉',
  APPEAL_UPHELD: '维持原评价',
  APPEAL_OVERTURNED: '撤销并冲回积分'
}
const ratingLabels = {
  PENDING: '待审核',
  REJECTED: '已退回',
  APPROVED: '已审核',
  APPEALED: '申诉处理中',
  UPHELD: '维持原评价',
  OVERTURNED: '已撤销'
}
const duties = {
  CUSTOMER: '需求方',
  BUSINESS: '业务经办',
  REPORT_REVIEWER: '报告审核',
  LEAD_EXPERT: '牵头专家',
  COLLABORATOR: '协作专家'
}
const reasons = ref({})

async function skip(row) {
  await markNoService(props.task.orderId, {
    memberId: row.memberId,
    reason: reasons.value[row.memberId]
  });
  await load();
  emit('refresh')
}

const replyInput = ref(null),
  replyText = ref('')

async function reply(decision) {
  await resultReply(props.task.orderId, {
    decision,
    grounds: replyText.value
  });
  replyText.value = '';
  await load();
  emit('refresh')
}

const titles = {
  result: '办理结果确认',
  rate: '提交评价',
  review: '审核评价',
  appeal: '提出申诉',
  resolve: '处理申诉'
}
const empty = () => ({
  decisions: [],
  ratings: [],
  history: [],
  credits: [],
  forms: [],
  noService: [],
  customerTargets: [],
  contributorMembers: [],
  rule: null
})
const details = ref(empty())
const loading = ref(false)
const failed = ref(false)
const saving = ref(false)
const visible = ref(false)
const selected = ref(null)
const form = ref({})
const mode = ref('rate')
let sequence = 0
const time = value => String(value || '').replace('T', ' ').slice(0, 19)
const signed = value => value > 0 ? '+' + value : String(value)
const isMine = id => String(id) === String(props.task.currentUserId)
const active = computed(() => (props.task.members || []).filter(m => m.memberStatus === 'ACTIVE'))
const hasDuty = duty => active.value.some(m => m.responsibility === duty && isMine(m.userId))
const customerOnly = computed(() => !!props.task.customerResultOnly)
const customer = computed(() => customerOnly.value || hasDuty('CUSTOMER'))
const ratingEnabled = computed(() => customerOnly.value ? details.value.ratingEnabled : !!details.value.rule)
const canManage = row => hasDuty('CREDIT_MANAGER') && !isMine(row.targetUser) && !isMine(row.evaluator)
const reportReady = computed(() => props.task.reportReady)
const writable = computed(() => (customerOnly.value ? !details.value.resultReadOnly : !['ARCHIVED',
  'TERMINATED_ARCHIVED'
].includes(props.task.executionStatus)) && !failed.value && !loading.value)
const terminated = computed(() => ['TERMINATED', 'TERMINATED_ARCHIVED'].includes(props.task.executionStatus))
const newWork = computed(() => writable.value && !terminated.value)
const confirmed = computed(() => details.value.decisions.at(-1)?.decision === 'CONFIRMED')

function targetName(member) {
  const name = member.name || member.displayName || member.expertId
  const status = member.memberStatus === 'INACTIVE' ? '（已退出本工单）' : ''
  return `${name}${status} · 任职 ${member.memberId}`
}

function targetsFor(duty) {
  const ratings = details.value.ratings.filter(r => r.duty === duty && (customerOnly.value || isMine(r.evaluator))
    && !['REJECTED','OVERTURNED'].includes(r.status))
  const exempt = new Set(details.value.noService.filter(x => x.reason).map(x => x.memberId))
  const experts = duty === 'CUSTOMER' ? details.value.customerTargets : (props.task.members || []).filter(m =>
    ['LEAD_EXPERT','COLLABORATOR'].includes(m.responsibility) && !isMine(m.userId))
  return (experts || []).filter(m => !ratings.some(r => duty === 'REPORT_REVIEWER' ?
    r.expertId === m.expertId : r.memberId === m.memberId) && (duty !== 'BUSINESS' || !exempt.has(m.memberId)) &&
    (duty !== 'REPORT_REVIEWER' || details.value.contributorMembers.includes(m.memberId)))
}

const availableForms = computed(() => details.value.forms.filter(f => targetsFor(f.duty).length))
const eligibleTargets = computed(() => targetsFor(form.value.duty))
watch(eligibleTargets, options => {
  if (!options.some(m => m.memberId === form.value.memberId)) form.value.memberId = options[0]?.memberId
})
const eventsOf = row => details.value.history.filter(e => e.ratingId === row.id)
const dimensions = computed(() => details.value.forms.find(f => f.duty === form.value.duty))
const choices = computed(() => ({
  result: details.value.decisions.at(-1)?.decision === 'RETURNED' ? ['CONFIRMED'] : ['CONFIRMED',
    'RETURNED'
  ],
  review: ['APPROVED', 'REJECTED'],
  resolve: ['UPHELD', 'OVERTURNED']
})[mode.value] || [])
const groundsRequired = computed(() => mode.value !== 'result' || form.value.decision === 'RETURNED')
const ready = computed(() => {
  if (groundsRequired.value && !form.value.grounds?.trim()) return false
  if (mode.value === 'rate') return form.value.duty && form.value.memberId && form.value.firstScore > 0 &&
    form.value.secondScore > 0
  return !choices.value.length || choices.value.includes(form.value.decision)
})

let usedTarget = ''

function applyTarget() {
  const t = props.target
  if (!t || failed.value || loading.value) return
  const key = JSON.stringify(t)
  if (key === usedTarget) return
  if (t.stage === 'EVALUATION_APPLICABILITY') nextTick(() => {
    const row = document.getElementById('no-service-' + t.recordId)
    row?.scrollIntoView({
      block: 'center'
    });
    row?.querySelector('input')?.focus()
  })
  if (t.stage === 'RESULT_VERIFY' && details.value.decisions.at(-1)?.decision === 'RETURNED') replyInput.value
    ?.focus()
  if (t.stage === 'RESULT_CONFIRM' && customer.value && reportReady.value && !confirmed.value && !['RETURNED',
      'CORRECTION_REQUESTED'
    ].includes(details.value.decisions.at(-1)?.decision)) open('result')
  if (t.stage === 'EVALUATE' && ratingEnabled.value && newWork.value && reportReady.value && details.value.forms
    .length) {
    open('rate')
    const m = (props.task.members || []).find(x => String(x.memberId) === String(t.recordId))
    if (m) {
      const candidates = details.value.forms.filter(f => ['BUSINESS', 'REPORT_REVIEWER'].includes(f.duty) && (f
        .duty !== 'REPORT_REVIEWER' || details.value.contributorMembers?.includes(m.memberId)))
      const duty = candidates.find(f => !details.value.ratings.some(r => r.duty === f.duty && r.memberId === m.memberId && !['REJECTED', 'OVERTURNED'].includes(r.status)))
      if (duty) form.value.duty = duty.duty
      form.value.memberId = m.memberId
    }
  }
  const row = details.value.ratings.find(x => String(x.id) === String(t.recordId))
  if (t.stage === 'RATING_REVIEW' && row && ['PENDING', 'APPEALED'].includes(row.status) && canManage(row))
    open(row.status === 'APPEALED' ? 'resolve' : 'review', row)
  usedTarget = key
}

watch(() => props.target, applyTarget, {
  deep: true
})

async function load() {
  const order = props.task.orderId
  const turn = ++sequence
  if (!order) return
  loading.value = true
  failed.value = false
  try {
    const response = await getFeedback(order)
    if (turn === sequence) details.value = {
      ...empty(),
      ...response.data
    }
  } catch {
    if (turn === sequence) failed.value = true
  } finally {
    if (turn === sequence) {
      loading.value = false;
      if (!failed.value) applyTarget()
    }
  }
}

watch([() => props.task.orderId, () => props.task.currentUserId, () => props.task.version], (next, old) => {
  if (!old || next[0] !== old[0] || next[1] !== old[1]) {
    usedTarget = "";
    details.value = empty()
    visible.value = false
  }
  load()
}, {
  immediate: true
})

function open(action, row) {
  mode.value = action
  selected.value = row
  form.value = {
    duty: availableForms.value[0]?.duty,
    memberId: targetsFor(availableForms.value[0]?.duty)[0]?.memberId,
    decision: choices.value[0],
    firstScore: 0,
    secondScore: 0,
    grounds: ''
  }
  visible.value = true
}

async function save() {
  if (!ready.value || saving.value) return
  const order = props.task.orderId
  const id = selected.value?.id
  const f = form.value
  const decision = {
    decision: f.decision,
    grounds: f.grounds
  }
  saving.value = true
  try {
    switch (mode.value) {
      case 'result':
        await recordResult(order, decision);
        break
      case 'rate':
        await submitRating(order, {
          duty: f.duty,
          expertId: eligibleTargets.value.find(m => m.memberId === f.memberId)?.expertId,
          memberId: f.memberId,
          firstScore: f.firstScore,
          secondScore: f.secondScore,
          grounds: f.grounds
        });
        break
      case 'review':
        await reviewRating(order, id, decision);
        break
      case 'appeal':
        await submitAppeal(order, id, {
          grounds: f.grounds
        });
        break
      case 'resolve':
        await resolveAppeal(order, id, decision);
        break
    }
    if (props.task.orderId !== order) return
    visible.value = false
    ElMessage.success('已保存')
    await load()
    emit('refresh')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.service-feedback header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 20px 0 10px;
}

.service-feedback h3 {
  margin: 0;
  font-size: 16px;
}

.hint, .credits {
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.credits {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  margin: 10px 0;
}

.rating-hint {
  margin: 0 0 4px;
}

.evidence {
  padding: 4px 16px 12px;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
