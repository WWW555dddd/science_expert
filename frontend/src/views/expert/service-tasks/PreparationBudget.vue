<template>
  <section>
    <h4>整单预算</h4>
    <p v-if="current">{{ item.customerView ? '本人最近申报总额' : '最近申报总额' }}　{{ money(current.amount) }}（第 {{ current.budget_round }} 轮，{{ decisionLabel(current.decision) }}）</p>
    <p v-if="effectiveBudget != null"><strong>当前生效的整单预算　{{ money(effectiveBudget) }}</strong>（含所有专家的服务费、差旅费等）</p>
    <p v-else>整单预算尚待批准。</p>
    <p v-if="effectiveBudget != null" class="muted">每位专家按本人实际发生费用和凭证申报。多人费用合计超出额度时，经办可申请追加预算，财务依据凭证和生效额度核定。</p>
    <PreparationEstimate v-if="item.initialEstimate" title="需求初算" :estimate="item.initialEstimate" />
    <p v-else-if="!item.customerView" class="muted">{{ item.initialEstimateError || (item.demand ? '暂无需求初算' : '历史需求初算未记录') }}</p>
    <p v-if="item.initialEstimate && item.demand?.requestedBudget != null">需求提交时预计总支出 {{ money(item.demand.requestedBudget) }}，与初算差额 {{ signedMoney(item.demand.requestedBudget - item.initialEstimate.total) }}</p>
    <template v-for="group in groups" :key="group.kind">
      <h4 v-if="group.kind === 'REVISION' && group.rows.length">需求方修订整单预算</h4>
      <h4 v-if="group.kind === 'ADJUSTMENT' && group.rows.length">派单前预算调整</h4>
      <el-table
        v-if="group.rows.length"
        :data="group.rows"
        row-key="budget_round"
        border
        size="small"
        :aria-label="group.kind === 'ADJUSTMENT' ? '预算调整审批记录' : '预算审批记录'"
      >
        <el-table-column type="expand" :width="compact ? 24 : 42">
          <template #default="{ row: b }">
            <dl class="budget-facts">
              <template v-if="b.reason">
                <dt>{{ b.kind === 'REVISION' ? '变更原因' : '申报依据' }}</dt>
                <dd>{{ b.reason }}</dd>
              </template>
              <template v-if="b.applicantName">
                <dt>申报人</dt>
                <dd>{{ b.applicantName }}<template v-if="b.sourceRole">（{{ b.sourceRole === 'CUSTOMER' ? '需求方' : '经办' }}）</template></dd>
              </template>
              <dt>提交时间</dt>
              <dd>{{ dateText(b.submitted_at || b.created_at) }}</dd>
              <template v-if="b.reviewerName">
                <dt>审核人</dt>
                <dd>{{ b.reviewerName }}</dd>
              </template>
              <template v-if="b.reviewed_at">
                <dt>审核时间</dt>
                <dd>{{ dateText(b.reviewed_at) }}</dd>
              </template>
              <template v-if="b.review_note && b.decision !== 'RETURNED'">
                <dt>审核意见</dt>
                <dd>{{ b.review_note }}</dd>
              </template>
              <template v-if="b.previousApproved != null">
                <dt>原批准额度</dt>
                <dd>{{ money(b.previousApproved) }}</dd>
              </template>
              <template v-if="b.referenceEstimate">
                <dt>申请与测算差额</dt>
                <dd>{{ signedMoney(b.amount - b.referenceEstimate.total) }}</dd>
              </template>
              <template v-if="b.approvedAmount != null">
                <dt>批准与申请差额</dt>
                <dd>{{ signedMoney(b.approvedAmount - b.amount) }}</dd>
              </template>
            </dl>
            <PreparationEstimate
              v-if="b.referenceEstimate && (group.kind === 'ADJUSTMENT' || item.initialEstimate?.estimateId !== b.referenceEstimate.estimateId)"
              :title="group.kind === 'ADJUSTMENT' ? '申请时派单测算' : '申请时需求初算'"
              :estimate="b.referenceEstimate"
              :experts="experts"
            />
          </template>
        </el-table-column>
        <el-table-column prop="budget_round" label="轮次" :width="compact ? 38 : 55" />
        <el-table-column
          :label="compact ? '申请总额' : group.kind === 'ADJUSTMENT' ? '申请调整后总额' : '本轮申请总额'"
          :min-width="compact ? 76 : 100"
          align="right"
        >
          <template #default="{row}">{{ money(row.amount) }}</template>
        </el-table-column>
        <el-table-column :label="compact ? '批准总额' : '本轮批准总额'" :min-width="compact ? 76 : 110" align="right">
          <template #default="{row}">{{ money(row.approvedAmount) }}</template>
        </el-table-column>
        <el-table-column :label="compact ? '状态' : '审批状态'" :min-width="compact ? 62 : 106">
          <template #default="{row}">
            <el-tag
              size="small"
              :type="row.decision === 'APPROVED' ? 'success' : row.decision === 'RETURNED' ? 'warning' : 'info'"
            >{{ decisionLabel(row.decision) }}</el-tag>
            <p v-if="row.supersededDemand">对应需求已退回</p>
            <p v-if="row.decision === 'RETURNED' && row.review_note">{{ row.review_note }}</p>
          </template>
        </el-table-column>
      </el-table>
    </template>
    <details v-if="item.canReviseBudget" class="revision-form">
      <summary>{{ item.demand?.requestedBudget == null && !current ? '填写本次服务预计总支出' : '修改本次服务预计总支出' }}</summary>
      <el-form label-position="top" :disabled="busy" @submit.prevent="revise">
        <el-form-item label="本次服务预计总支出（元）" required>
          <!-- 数字输入框在挂载时设置 aria-disabled，保存结束后同步其无障碍状态。 -->
          <el-input-number
            :key="busy"
            v-model="amount"
            :controls="false"
            :precision="2"
            :max="999999999999.99"
            aria-label="修订预算总额"
          />
        </el-form-item>
        <el-form-item v-if="effectiveBudget != null" label="变更已批预算的原因" required>
          <el-input v-model="changeReason" type="textarea" maxlength="1000" />
        </el-form-item>
        <p v-if="item.status === 'INTAKE'">保存后，经办将受理更新后的需求版本。</p>
        <p v-else-if="effectiveBudget != null">新总额须重新审批。办理期间暂停建单，已有邀请将取消，审批结束后经办重新确认安排。</p>
        <p v-else-if="item.status === 'REVIEW'">提交后，本轮待审申请由新一轮预算申请接替。</p>
        <el-button type="primary" native-type="submit" :disabled="!canRevise">{{ item.status === 'INTAKE' ? '保存预算修改' : '提交预算审批' }}</el-button>
      </el-form>
    </details>
    <el-form v-if="item.canSubmit" label-position="top" :disabled="busy" @submit.prevent="submit">
      <h4>{{ item.status === 'RETURNED' ? '重新申报首次预算' : '申报首次预算' }}</h4>
      <el-form-item label="首次预算申请金额（元）" required>
        <el-input-number
          v-model="amount"
          :controls="false"
          :precision="2"
          :max="999999999999.99"
          aria-label="首次预算申请金额"
        />
      </el-form-item>
      <el-form-item label="申报依据" required>
        <el-input v-model="reason" type="textarea" maxlength="1000" />
      </el-form-item>
      <el-button type="primary" native-type="submit" :disabled="!validAmount(amount) || !reason.trim()">提交首次预算</el-button>
    </el-form>
    <el-form v-if="item.canReview" label-position="top" :disabled="busy" @submit.prevent>
      <h4>{{ current?.kind === 'REVISION' ? '审核需求方修订预算' : current?.kind === 'ADJUSTMENT' ? '审核派单前预算调整' : '审核首次预算' }}</h4>
      <p>本轮申请 {{ money(current?.amount) }}<span v-if="reference"> · {{ current?.kind === 'ADJUSTMENT' ? '本次派单测算' : '需求初算' }} {{ money(reference.total) }}</span></p>
      <p v-if="isAdjustment" class="muted">{{ current.previousApproved == null ? '本轮缺少原批准额度，请刷新核对。' : '增额批复后的总额须高于原批准额度 ' + money(current.previousApproved) + '。' }}</p>
      <el-form-item label="批准预算额度（元）" :error="increaseError">
        <el-input-number
          v-model="approvedAmount"
          :controls="false"
          :precision="2"
          :max="999999999999.99"
          placeholder="填写批准预算额度"
          aria-label="本轮批准总额"
        />
      </el-form-item>
      <p v-if="validAmount(approvedAmount)">批准额度与申请差额 {{ signedMoney(approvedAmount - current.amount) }}<span v-if="reference"> · 批复与测算差额 {{ signedMoney(approvedAmount - reference.total) }}</span></p>
      <el-alert
        v-if="remainingShortage > 0"
        type="warning"
        :closable="false"
        :title="'部分增额后仍有缺口 ' + money(remainingShortage) + '。经办须将安排费用控制在批准额度内，才能发送邀请或确认派单。'"
      />
      <el-form-item label="审核意见" :required="amountChanged">
        <el-input v-model="reviewNote" type="textarea" maxlength="1000" placeholder="退回或调整申报金额时请说明原因" />
      </el-form-item>
      <el-button
        type="primary"
        :disabled="!canApproveAmount || (amountChanged && !reviewNote.trim())"
        @click="review(true)"
      >批准预算</el-button>
      <el-button :disabled="!reviewNote.trim()" @click="review(false)">退回预算</el-button>
    </el-form>
  </section>
</template>
<script setup>
import {
  computed,
  ref
} from 'vue'
import {
  useMediaQuery
} from '@vueuse/core'
import PreparationEstimate from './PreparationEstimate.vue'
import {
  money,
  signedMoney,
  dateText,
  validAmount
} from './preparationLabels'
const compact = useMediaQuery('(max-width: 620px)')
const props = defineProps({
  item: {
    type: Object,
    required: true
  },
  busy: Boolean,
  experts: Array
})
const emit = defineEmits(['act'])
const effectiveBudget = computed(() => props.item.customerView ? props.item.effectiveBudget : props.item
  .approved_budget)
const current = computed(() => props.item.budgets?.find(b => !b.supersededDemand && (props.item.customerView ||
  b.budget_round === props.item.budget_round)))
const isAdjustment = computed(() => current.value?.kind === 'ADJUSTMENT')
const reference = computed(() => current.value?.referenceEstimate || (isAdjustment.value ? null : props.item
  .initialEstimate))
const groups = computed(() => ['INITIAL', 'ADJUSTMENT', 'REVISION'].map(kind => ({
  kind,
  rows: (props.item.budgets || []).filter(b => (b.kind || 'INITIAL') === kind)
})))
const amount = ref(current.value?.amount ?? props.item.demand?.requestedBudget ?? props.item.initialEstimate
  ?.total)
const reason = ref(current.value?.reason || props.item.demand?.budgetReason || '')
const changeReason = ref('')
const canRevise = computed(() => validAmount(amount.value) && (effectiveBudget.value == null || !!changeReason.value.trim()))
const approvedAmount = ref(),
  reviewNote = ref('')
const amountChanged = computed(() => approvedAmount.value != null && approvedAmount.value !== Number(current
  .value?.amount))
const increasesBudget = computed(() => current.value?.previousApproved != null && approvedAmount.value > Number(
  current.value.previousApproved))
const increaseError = computed(() => isAdjustment.value && approvedAmount.value != null && !increasesBudget
  .value ?
  '请输入高于原批准额度的总额' : '')
const canApproveAmount = computed(() => validAmount(approvedAmount.value) &&
  (isAdjustment.value ? increasesBudget.value && !!reference.value : !props.item.demand || !!reference.value))
const remainingShortage = computed(() => isAdjustment.value && canApproveAmount.value ? Math.max(0, reference
  .value.total - approvedAmount.value) : 0)
const decisionLabel = value => ({
  APPROVED: '已批准',
  RETURNED: '已退回',
  PENDING: '待审核',
  WITHDRAWN: '需求已退回',
  REPLACED: '已重新申报'
})[value] || '待审核'

function revise() {
  if (!props.busy && canRevise.value) emit('act', 'budget-revision', {
    amount: amount.value,
    reason: effectiveBudget.value == null ? undefined : changeReason.value.trim(),
    demandVersion: props.item.demandVersion,
    budgetRound: props.item.budgetEditRound,
    state: props.item.status
  })
}

function submit() {
  if (!props.busy && validAmount(amount.value) && reason.value.trim()) emit('act', 'budget', {
    amount: amount.value,
    reason: reason.value.trim()
  })
}

function review(approved) {
  if (props.busy || ((!approved || amountChanged.value) && !reviewNote.value.trim()) || (approved && !
      canApproveAmount.value)) return
  emit('act', 'review', {
    round: props.item.budget_round,
    approved,
    note: reviewNote.value.trim(),
    amount: approved ? approvedAmount.value : null
  })
}
</script>
<style scoped>
@media (max-width:620px) {
  .el-table :deep(.cell) {
    padding: 0 3px;
  }
}

summary {
  cursor: pointer;
  font-weight: 600;
  padding: 10px 0;
}

section {
  border-top: 1px solid var(--el-border-color-light);
  margin: 20px 0;
  min-width: 0;
}

.budget-facts {
  display: grid;
  grid-template-columns: max-content 1fr;
  gap: 8px 16px;
  margin: 6px 16px;
}

.budget-facts dt, .muted {
  color: var(--el-text-color-secondary);
}

.budget-facts dd {
  margin: 0;
  overflow-wrap: anywhere;
}

p {
  font-size: 14px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.el-form {
  max-width: 640px;
  margin: 16px 0;
}
</style>
