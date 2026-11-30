<template>
  <section class="finance-panel" v-loading="loading">
    <div v-if="task?.orderId" class="section-head">
      <h3>{{ budgetView ? '服务预算' : '费用结算' }}</h3>
      <div class="actions">
        <RuleVersionForm v-if="budgetView" finance @change="load"/>
        <el-button v-if="budgetView && mayRequest" @click="openBudget">申请调整预算</el-button>
        <el-button v-if="!budgetView && mayClaim" type="primary" @click="openClaim()">{{ delegateOnly ? '代专家申报费用' : '申报本人费用' }}</el-button>
      </div>
    </div>
    <el-alert v-if="error" type="error" :closable="false" title="费用记录加载失败">
      <el-button link @click="load">重新加载</el-button>
    </el-alert>
    <template v-if="task?.orderId && details">
      <template v-if="!budgetView && hasRole('BUSINESS','FINANCE_REVIEWER')">
        <p>累计核定 {{ money(details.claims.reduce((sum,c)=>sum+Number(c.approved||0),0)) }}，累计净到账 {{ money(details.claims.reduce((sum,c)=>sum+Number(c.receiptAmount||0),0)) }}</p>
        <el-button @click="exportLedger">导出对账清单</el-button>
      </template>
      <section v-if="budgetView && details.approvedBudget != null" class="budget-summary" aria-label="工单预算">
        <dl>
          <div>
            <dt>需求申报预算</dt>
            <dd>{{ money(details.initialRequested) }}</dd>
          </div>
          <div>
            <dt>首次批准额度</dt>
            <dd>{{ money(details.initialApproved) }}</dd>
          </div>
          <div>
            <dt>派单预计费用</dt>
            <dd>{{ money(details.dispatchEstimate?.total) }}</dd>
          </div>
          <div>
            <dt>当前批准额度</dt>
            <dd>{{ money(details.approvedBudget) }}</dd>
          </div>
        </dl>
        <p v-if="details.dispatchEstimate">派单预计费用汇总全体专家的预计人天和差旅。当前批准额度用于控制累计核定金额，每位专家按本次任职的实际工作和票据申报。</p>
        <details v-if="details.initialEstimate">
          <summary>首次审批测算 · {{ money(details.initialEstimate.total) }}</summary>
          <p>费用标准 {{ details.initialEstimate.standardVersion }}</p>
          <p v-for="item in details.initialEstimate.items" :key="item.code">{{ itemName(item.code) }}　{{ estimateBasis(item) }}　{{ money(item.amount) }}</p>
        </details>
        <details v-if="details.dispatchEstimate">
          <summary>查看派单测算明细</summary>
          <p>共 {{ details.dispatchEstimate.expertCount }} 位专家，预计工作天数合计 {{ details.dispatchEstimate.personDays }} 天。费用标准 {{ details.dispatchEstimate.standardVersion }}</p>
          <ul>
            <li v-for="e in details.dispatchEstimate.expertEstimates" :key="e.userId">{{ memberName(e.userId) }} · {{ formatExpertWorkload(e) }} · 服务费 {{ money(e.service) }} · 差旅 {{ money(e.travel) }} · 小计 {{ money(e.total) }}</li>
          </ul>
          <p v-for="item in details.dispatchEstimate.items" :key="item.code">{{ itemName(item.code) }}　{{ estimateBasis(item) }}　{{ money(item.amount) }}</p>
        </details>
        <p v-else>历史派单测算及逐人工作天数未记录。</p>
      </section>
      <el-alert
        v-if="task.settlementOnly"
        type="info"
        :closable="false"
        title="此入口仅用于你本人的费用和凭证办理，原服务工作及交接历史已保留。"
      />
      <template v-if="!budgetView && details.settlements?.length">
        <h4>参与任务与结算批次</h4>
        <div class="settlement-grid">
          <article v-for="batch in details.settlements" :key="batch.settlementId" class="settlement-card">
            <header>
              <strong>{{ batch.beneficiaryName || `专家 ${batch.beneficiary}` }}</strong>
              <el-tag size="small" effect="plain">{{ settlementKind(batch.kind) }}</el-tag>
            </header>
            <p>{{ batch.serviceFacts || '按本次参与任务的服务事实核定费用' }}</p>
            <footer>
              <span>{{ batch.status === 'APPROVED' ? '待对账' : statusName(batch.status) }}</span>
              <el-button
                v-if="batch.canClaim && openOrder"
                size="small"
                type="primary"
                plain
                @click="openClaim(batch)"
              >申报本批费用</el-button>
            </footer>
          </article>
        </div>
      </template>
      <template v-if="budgetView && hasRole('BUSINESS','FINANCE_REVIEWER')">
        <h4>预算调整记录</h4>
        <el-table :data="details.budgets" empty-text="暂无预算调整记录">
          <el-table-column type="expand">
            <template #default="{ row }">
              <div class="expanded">
                <p v-if="row.standardVersion">测算标准 {{ row.standardVersion }}</p>
                <p v-else>历史测算依据未记录</p>
                <p v-for="(item, index) in lines(row.estimateItems)" :key="index">{{ itemName(item.code) }}　{{ estimateBasis(item) }}　{{ money(item.amount) }}</p>
                <p>调整理由　{{ row.reason }}</p>
                <p v-if="row.reviewer">审核人 {{ row.reviewer }}　{{ row.reviewNote }}</p>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="申报人" min-width="118">
            <template #default="{ row }">{{ ({BUSINESS:'经办',CUSTOMER:'需求方',SETTLEMENT:'终止结算申请人'})[row.sourceRole] }} {{ row.applicant }}</template>
          </el-table-column>
          <el-table-column label="测算金额">
            <template #default="{ row }">{{ money(row.estimated) }}</template>
          </el-table-column>
          <el-table-column label="原批准额度">
            <template #default="{ row }">{{ money(row.previousApproved) }}</template>
          </el-table-column>
          <el-table-column label="申请差额">
            <template #default="{ row }">{{ difference(row.requested, row.previousApproved) }}</template>
          </el-table-column>
          <el-table-column label="拟调整后总额">
            <template #default="{ row }">{{ money(row.requested) }}</template>
          </el-table-column>
          <el-table-column label="批准预算额度">
            <template #default="{ row }">{{ money(row.approved) }}</template>
          </el-table-column>
          <el-table-column label="状态">
            <template #default="{ row }">{{ statusName(row.status) }}</template>
          </el-table-column>
          <el-table-column v-if="reviewer && details.canReviewBudget" label="办理">
            <template #default="{ row }">
              <el-button
                v-if="row.status === 'PENDING' && !me(row.applicant)"
                link
                type="primary"
                @click="openDecision('budget', row)"
              >审核</el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>
      <template v-if="!budgetView">
      <h4>专家费用申报</h4>
      <p class="form-hint">按受益专家以人民币对账。服务费及报销给该专家的核准差旅可分笔到账，实际金额以财务系统回执为准。</p>
      <p v-if="details.awaitingReviewer?.length" class="staff-note">有 {{ details.awaitingReviewer.length }} 笔申报等待独立复核。本单经办可在「原始需求与派单」的办理人员中增补高级财务复审人。</p>
      <p
        v-if="details.approvedBudget != null && !ready && !task.settlementOnly && task.executionStatus !== 'TERMINATED'"
      >正常履约费用在履约完成且正式报告通过后申报。退出或终止费用按已确认的服务事实核定。</p>
      <el-input
        v-if="details.receipts?.length"
        v-model="receiptQuery"
        class="receipt-search"
        clearable
        placeholder="按银行或财务系统回执编号查找"
        aria-label="按回执编号查找"
      />
      <el-table
        :data="visibleClaims"
        :empty-text="receiptQuery ? '未找到该回执编号' : '暂无可查看的费用申报'"
        row-key="claimId"
        :expand-row-keys="receiptQuery.trim() ? visibleClaims.map(c => c.claimId) : undefined"
      >
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="expanded">
              <ExpenseEvidence
                :claim="row"
                :order-id="task.orderId"
                :beneficiary="memberName(row.beneficiary)"
                :show-report="hasRole('BUSINESS','FINANCE_REVIEWER')"
              />
              <p v-for="(item, index) in claimLines(row)" :key="index">{{ itemName(item.code) }}　{{ money(item.amount) }}　{{ item.basis }}</p>
              <p v-for="receipt in details.receipts.filter(r => r.claimId === row.claimId)" :key="receipt.receiptNo">
                {{ displayTime(receipt.occurredAt) }} · {{ receiptKinds[receipt.kind] }} · {{ money(receipt.amount) }}
                · 流水 {{ receipt.receiptNo }}<span v-if="receipt.originalReceiptNo"> · 原流水 {{ receipt.originalReceiptNo }}</span>
                <span v-if="receipt.note"> · {{ receipt.note }}</span>
              </p>
              <p
                v-for="line in details.checkedItems.filter(a=>a.claimId===row.claimId)"
                :key="line.stage+line.index"
              >{{ line.stage==='FIRST'?'初审':'复核' }} · 第 {{ line.index+1 }} 项 · {{ money(line.amount) }} · {{ line.evidence }}</p>
              <p v-for="review in details.reviews.filter(r => r.claimId === row.claimId)" :key="review.stage">
                {{ displayTime(review.reviewedAt) }} · {{ review.stage === 'FINAL' ? '高级财务复审' : '财务初审' }}
                · 办理人 {{ review.reviewer }} · {{ review.decision === 'APPROVE' ? '通过' : '退回' }}
                <span v-if="review.note"> · {{ review.note }}</span>
              </p>
              <p v-if="row.batchNo">最近回执 {{ row.batchNo }}　净到账 {{ money(row.receiptAmount) }}</p>
              <p
                v-for="(event, index) in details.events.filter(e => e.claimId === row.claimId)"
                :key="index"
              >
                {{ displayTime(event.eventTime) }}　{{ statusName(event.eventType) }}　办理人 {{ event.operatorId }}
                <span v-if="event.amount != null">　{{ money(event.amount) }}</span>　{{ event.note }}
              </p>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="受益专家" min-width="120">
          <template #default="{ row }">{{ memberName(row.beneficiary) }}</template>
        </el-table-column>
        <el-table-column label="结算类型" min-width="100">
          <template #default="{ row }">{{ settlementKind(row.settlementKind) }}</template>
        </el-table-column>
        <el-table-column label="申报金额">
          <template #default="{ row }">{{ row.waiver ? '无费用' : money(row.submitted) }}</template>
        </el-table-column>
        <el-table-column label="费用核定金额">
          <template #default="{ row }">{{ money(row.approved) }}</template>
        </el-table-column>
        <el-table-column label="预计支付时间" min-width="155">
          <template #default="{ row }">{{ row.expectedPaymentAt ? displayTime(row.expectedPaymentAt) : '—' }}</template>
        </el-table-column>
        <el-table-column label="实际净到账">
          <template #default="{ row }">{{ money(row.receiptAmount) }}</template>
        </el-table-column>
        <el-table-column label="状态" min-width="120">
          <template #default="{ row }">{{ claimStatus(row) }}</template>
        </el-table-column>
        <el-table-column v-if="reviewer && (details.canPrecheck || details.canFinalReview)" label="办理" min-width="110">
          <template #default="{ row }">
            <template v-if="!row.waiver && !me(row.applicant) && !me(row.beneficiary)">
              <el-button
                v-if="details.canPrecheck && row.status === 'PENDING'"
                link
                type="primary"
                @click="openDecision('precheck', row)"
              >初审</el-button>
              <el-button
                v-if="details.canFinalReview && row.status === 'PRECHECKED' && !me(row.firstReviewer)"
                link
                type="primary"
                @click="openDecision('review', row)"
              >高级复审</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
      </template>
    </template>
    <el-dialog v-model="budgetOpen" title="申请调整预算" width="min(540px, 94vw)" append-to-body>
      <el-form label-position="top">
        <p>原批准额度 <strong>{{ money(details?.approvedBudget) }}</strong></p>
        <el-form-item label="拟调整后的预算总额（元）">
          <el-input-number v-model="budgetForm.requested" :min="0" :precision="2"/>
        </el-form-item>
        <p>申请差额 {{ difference(budgetForm.requested, details?.approvedBudget) }}</p>
        <el-form-item label="调整理由">
          <el-input v-model="budgetForm.reason" type="textarea" maxlength="500"/>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="budgetOpen = false">取消</el-button>
        <el-button
          type="primary"
          :loading="saving"
          :disabled="!budgetForm.reason.trim() || budgetForm.requested == null || Number(budgetForm.requested) === Number(details?.approvedBudget)"
          @click="saveBudget"
        >提交调整申请</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="claimOpen" title="申报专家费用" width="min(620px, 94vw)" append-to-body>
      <el-form label-position="top">
        <p>服务类型　{{ ({SURVEY:'现场查勘',CONSULTATION:'咨询服务'})[task.serviceType] || task.serviceType }} · 费用标准　{{ details?.claimStandardVersion }}</p>
        <el-form-item v-if="details?.settlements" label="结算批次" required>
          <el-select
            v-model="claimForm.settlementId"
            aria-label="结算批次"
            :disabled="uploading || availableSettlements.length===1"
            @change="selectSettlement"
          >
            <el-option
              v-for="batch in availableSettlements"
              :key="batch.settlementId"
              :label="`${batch.beneficiaryName || '专家 ' + batch.beneficiary} · ${settlementKind(batch.kind)} · 参与批次 ${batch.memberId}`"
              :value="batch.settlementId"
            />
          </el-select>
        </el-form-item>
        <el-form-item v-else-if="details?.canDelegate" label="受益专家">
          <el-select v-model="claimForm.beneficiary" @change="claimForm.waiver = false">
            <el-option v-for="user in availableExperts" :key="user" :label="String(user)" :value="user"/>
          </el-select>
        </el-form-item>
        <p v-if="selectedBatch?.plannedDays">本次任职派单预计 {{ selectedBatch.plannedDays }} 天，个人服务费参考 {{ money(selectedBatch.plannedServiceFee) }}。请按实际完成的工作申报。</p>
        <p v-if="details?.canDelegate && !me(claimForm.beneficiary)">本次由你代 {{ memberName(claimForm.beneficiary) }} 申报，费用计入该专家的本次任职。</p>
        <p v-if="selectedBatch?.kind === 'HANDOFF'">交接已生效。可申报本次任职期间实际完成的服务和已发生的差旅，财务按交接记录及凭证核定金额。</p>
        <p v-if="selectedBatch?.status === 'WAIVER_CONFIRMATION'">本次任职有一笔旧版待审的无费用记录。请核对后确认无费用，或填写实际费用重新申报。</p>
        <el-checkbox v-if="me(claimForm.beneficiary)" v-model="claimForm.waiver">本次服务无费用</el-checkbox>
        <p v-if="claimForm.waiver" class="form-hint">确认后，本次任职按 0 元结清，无需财务审核或支付。</p>
        <template v-if="!claimForm.waiver">
          <div v-for="(line, index) in claimForm.items" :key="index" class="expense-line">
            <el-select v-model="line.code" aria-label="费用项目" @change="resetLine(line)">
              <el-option label="服务费" value="SERVICE"/>
              <el-option label="支付给专家的差旅报销" value="TRAVEL"/>
            </el-select>
            <el-input-number v-model="line.amount" :min="0.01" :precision="2" aria-label="申报金额（元）" />
            <el-input
              v-model="line.basis"
              :placeholder="line.code==='SERVICE' ? '实际工作天数、费率或服务内容' : '行程、日期及票据金额'"
              maxlength="200"
            />
            <el-button
              v-if="claimForm.items.length > 1"
              link
              type="danger"
              @click="claimForm.items.splice(index,1)"
            >移除</el-button>
          </div>
          <el-button
            link
            type="primary"
            :disabled="claimForm.items.length >= 30"
            @click="claimForm.items.push(emptyLine())"
          >添加费用项目</el-button>
          <p class="claim-total">本次申报合计　{{ money(submittedTotal) }}</p>
          <el-alert
            v-if="aboveEstimate"
            class="amount-notice"
            type="warning"
            :closable="false"
            :title="`本次服务费超过个人派单参考额 ${money(selectedBatch.plannedServiceFee)}。请核对实际工时，并在项目依据中说明差额。`"
          />
          <el-form-item :label="needsVoucher ? '差旅票据' : '补充服务凭证（选填）'" :required="needsVoucher">
            <p class="form-hint">{{ needsVoucher ? '请上传本次差旅对应的交通、住宿等票据，多张票据可合并为一份文件。' : '系统将随申报保留本次任职的履约或交接记录，并关联已通过的正式成果。' }}</p>
            <FilePicker
              :key="claimUploadKey"
              :order-id="task.orderId"
              :settlement-id="claimForm.settlementId"
              purpose="VOUCHER"
              @uploaded="applyVoucher"
              @busy="value => uploading = value"
            />
          </el-form-item>
        </template>
        <el-form-item label="申报说明（选填）">
          <el-input v-model="claimForm.reason" type="textarea" placeholder="无" maxlength="500"/>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="claimOpen = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="!validClaim" @click="saveClaim">{{ claimForm.waiver ? '确认本次无费用' : '提交申报' }}</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="decisionOpen" :title="decisionTitle" width="min(640px, 94vw)" append-to-body>
      <el-form label-position="top">
        <ExpenseEvidence
          v-if="selection && stage !== 'budget'"
          :claim="selection"
          :order-id="task.orderId"
          :beneficiary="memberName(selection.beneficiary)"
          show-report
        />
          <template v-if="stage === 'budget'">
            <p>申请时批准额度 {{ money(selection?.previousApproved) }} · 拟调整后总额 {{ money(selection?.requested) }}</p>
            <p>申请差额 {{ difference(selection?.requested, selection?.previousApproved) }} · {{ selection?.reason }}</p>
          </template>
          <el-form-item label="审核决定">
            <el-radio-group v-model="decision.approve">
              <el-radio :value="true">通过</el-radio>
              <el-radio :value="false">退回</el-radio>
            </el-radio-group>
          </el-form-item>
          <section v-for="line in decision.itemChecks" :key="line.index" class="review-item">
            <strong>第 {{ line.index + 1 }} 项 · {{ itemName(line.code) }}</strong>
            <p>申报 {{ money(line.submitted) }}　·　{{ line.basis }}</p>
            <p v-if="line.first">初审核定 {{ money(line.first.amount) }}　·　{{ line.first.evidence }}</p>
            <template v-if="decision.approve">
              <el-form-item label="本项核定金额（元）" required>
                <el-input-number v-model="line.amount" :precision="2" :min="0" :max="line.submitted"/>
              </el-form-item>
              <el-form-item label="本项核验依据" required>
                <el-input v-model="line.evidence" placeholder="填写核对的履约记录、成果或票据及核定理由" maxlength="500"/>
              </el-form-item>
            </template>
          </section>
          <p v-if="decision.approve && ['precheck','review'].includes(stage)">逐项核定合计　{{ money(checkedTotal) }}</p>
          <p v-if="stage==='review' && decision.approve">本单尚可核定 {{ money(unreservedBudget) }}</p>
          <el-alert
            v-if="overBudget"
            type="warning"
            :closable="false"
            title="核定合计超过剩余预算。可据实核减、退回，或由经办申请调整预算后再复核。"
          />
          <el-form-item
            v-if="decision.approve && stage === 'budget'"
            label="调整后的批准总额（元）"
          >
            <el-input-number v-model="decision.amount" :min="0" :precision="2"/>
          </el-form-item>
          <el-form-item v-if="stage === 'review' && decision.approve" label="预计支付时间（选填）">
            <el-date-picker v-model="decision.expectedPaymentAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" />
          </el-form-item>
          <el-form-item :label="noteLabel" :required="noteRequired">
            <el-input v-model="decision.note" type="textarea" maxlength="500"/>
          </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="decisionOpen = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="!validDecision" @click="saveDecision">确认提交</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
import RuleVersionForm from "./RuleVersionForm.vue"
import FilePicker from './FilePicker.vue'
import ExpenseEvidence from './ExpenseEvidence.vue'
import {
  estimateBasis,
  formatExpertWorkload
} from './preparationLabels'
import {
  computed,
  reactive,
  ref,
  watch
} from 'vue'
import {
  ElMessage
} from 'element-plus'
import {
  financeDetails,
  requestBudget,
  reviewBudget,
  submitExpense,
  precheckExpense,
  reviewExpense
} from '@/api/expert/serviceFinance'

const props = defineProps({
  target: Object,
  budgetView: Boolean,
  task: {
    type: Object,
    default: null
  }
})
const emit = defineEmits(['refresh'])
const uploading = ref(false),
  claimUploadKey = ref(0)
const details = ref(null),
  loading = ref(false),
  saving = ref(false),
  error = ref(false)
const budgetOpen = ref(false),
  claimOpen = ref(false),
  decisionOpen = ref(false)
const selection = ref(null),
  stage = ref('')
const receiptQuery = ref('')
const visibleClaims = computed(() => {
  const search = receiptQuery.value.trim().toLowerCase()
  if (!search) return details.value?.claims || []
  const ids = new Set(details.value.receipts.filter(a => a.receiptNo.toLowerCase().includes(search)).map(a =>
    a.claimId))
  return details.value.claims.filter(c => ids.has(c.claimId))
})
const budgetForm = reactive({
  requested: undefined,
  reason: ''
})
const claimForm = reactive({
  beneficiary: null,
  settlementId: null,
  waiver: false,
  reason: '',
  items: [],
  fileId: '',
  fileVersion: '',
  contentHash: ''
})
const decision = reactive({
  approve: true,
  amount: undefined,
  itemChecks: [],
  note: '',
  expectedPaymentAt: null
})
const me = id => id != null && String(id) === String(props.task?.currentUserId)
const memberName = id => {
  const batch = details.value?.settlements?.find(s => String(s.beneficiary) === String(id))
  return batch?.beneficiaryName || `专家 ${id}`
}
const active = computed(() => (props.task?.members || []).filter(m => m.memberStatus === 'ACTIVE'))
const hasRole = (...roles) => active.value.some(m => me(m.userId) && roles.includes(m.responsibility))
const expertMembers = computed(() => [...new Set(active.value.filter(m => ['LEAD_EXPERT', 'COLLABORATOR']
  .includes(m.responsibility)).map(m => m.userId))])
const availableExperts = computed(() => expertMembers.value.filter(id =>
  (me(id) || details.value?.canDelegate) && !details.value?.claims.some(c => String(c.beneficiary) ===
    String(id) && c.status !== 'REJECTED')))
const availableSettlements = computed(() => (details.value?.settlements || []).filter(s => s.canClaim))
const selectedBatch = computed(() => availableSettlements.value.find(s => s.settlementId === claimForm
  .settlementId))
const delegateOnly = computed(() => details.value?.canDelegate && !availableSettlements.value.some(s => me(s
  .beneficiary)))
const openOrder = computed(() => !['ARCHIVED', 'TERMINATED_ARCHIVED'].includes(props.task?.executionStatus))
const reviewer = computed(() => openOrder.value && hasRole('FINANCE_REVIEWER'))
const mayRequest = computed(() => openOrder.value && details.value && hasRole('BUSINESS') && !details.value
  .pendingAdjustment)
const ready = computed(() => props.task?.executionStatus === 'COMPLETED' && props.task?.reportReady)
const mayClaim = computed(() => openOrder.value && (details.value?.settlements ? availableSettlements.value
  .length > 0 : ready.value && details.value && availableExperts.value.length > 0))
const needsVoucher = computed(() => claimForm.items.some(i => i.code === 'TRAVEL'))
const submittedTotal = computed(() => claimForm.items.reduce((cents, i) => cents + Math.round(Number(i.amount ||
  0) * 100), 0) / 100)
const aboveEstimate = computed(() => selectedBatch.value?.plannedServiceFee != null &&
  claimForm.items.filter(i => i.code === 'SERVICE').reduce((cents, i) => cents + Math.round(Number(i.amount ||
    0) * 100), 0) > Math.round(selectedBatch.value.plannedServiceFee * 100))
const validClaim = computed(() => !uploading.value && claimForm.beneficiary != null && (claimForm.waiver ||
  ((!needsVoucher.value || claimForm.fileId) && claimForm.items.length && claimForm.items.every(i => i
    .amount > 0 && i.basis.trim()))))
const checkedTotal = computed(() => decision.itemChecks.reduce((total, line) => total + Math.round(Number(line
  .amount || 0) * 100), 0) / 100)
const unreservedBudget = computed(() => {
  const funded = ['APPROVED', 'PAYABLE', 'PART_PAID', 'PAID', 'DISPUTED', 'RECONCILED']
  const cents = (details.value?.claims || []).filter(c => funded.includes(c.status)).reduce((sum, c) =>
    sum + Math.round(c.approved * 100), 0)
  return (Math.round((details.value?.approvedBudget || 0) * 100) - cents) / 100
})
const overBudget = computed(() => stage.value === 'review' && decision.approve && checkedTotal.value >
  unreservedBudget.value)
const changedBudget = computed(() => stage.value === 'budget' && decision.amount != null && Number(decision
  .amount) !== Number(selection.value?.requested))
const noteRequired = computed(() => !decision.approve || changedBudget.value)
const noteLabel = computed(() => !decision.approve ? '退回理由（必填）' :
  changedBudget.value ? '调整批准金额的理由（必填）' : '审核说明（选填）')
const validDecision = computed(() => !overBudget.value && (!noteRequired.value || decision.note.trim()) &&
  (!decision.approve || (stage.value === 'budget' ? decision.amount != null :
    checkedTotal.value > 0 && decision.itemChecks.every(line => line.amount != null &&
      line.amount >= 0 && line.amount <= line.submitted && line.evidence.trim()))))
const receiptKinds = { CREDIT: '到账', FINAL_CREDIT: '最终到账', REVERSAL: '冲正', FAILURE: '支付失败' }
const names = {
  NOT_APPLIED: '尚未申报',
  PENDING: '待审核',
  APPROVED: '已批准',
  REJECTED: '已退回',
  PRECHECKED: '待独立复核',
  WAIVED: '无费用已确认',
  WAIVER_CONFIRMATION: '待专家本人确认',
  SUPERSEDED: '已改报实际费用',
  PAYMENT_FAILED: '支付尝试失败',
  RECEIPT_CREDIT: '财务到账回执',
  RECEIPT_FINAL_CREDIT: '最终到账回执',
  RECEIPT_REVERSAL: '财务冲正回执',
  RECEIPT_FAILURE: '财务失败回执',
  PAYABLE: '待对账',
  PART_PAID: '部分到账',
  PAID: '已支付',
  RECONCILED: '已结清',
  DISPUTED: '差异待处理',
  CANCELLED: '已取消',
  OPEN: '待申报核定',
  CLOSED: '已结清',
  WAITING: '待达到申报条件',
  READY: '可申报',
  PENDING_CLAIM: '待申报',
  SETTLED: '已结清'
}
const decisionTitle = computed(() => ({
  budget: '审核预算调整',
  precheck: '费用初审',
  review: '高级财务复审'
})[stage.value])
const statusName = value => names[value] || value
const claimStatus = row => row.status === 'APPROVED' ? '待对账' : statusName(row.waiver && ['PENDING', 'PRECHECKED'].includes(row.status) ?
  'WAIVER_CONFIRMATION' : row.status)
const settlementKind = value => ({
  NORMAL: '正常履约',
  HANDOFF: '退出交接',
  TERMINATION: '终止结算'
})[value] || value || '正常履约'
const itemName = code => code === 'TRAVEL' ? '交通差旅' : '服务费'
const format = new Intl.NumberFormat('zh-CN', {
  style: 'currency',
  currency: 'CNY'
})
const money = amount => amount == null ? '—' : format.format(amount)

function difference(next, previous) {
  if (next == null || previous == null) return '—'
  const delta = Math.round(Number(next) * 100) - Math.round(Number(previous) * 100)
  return (delta > 0 ? '+' : '') + money(delta / 100)
}

const lines = json => JSON.parse(json || '[]')
const claimLines = claim => {
  const normalized = details.value.expenseLines.filter(line => line.claimId === claim.claimId)
  return normalized.length ? normalized : lines(claim.items)
}
const displayTime = value => String(value || '').replace('T', ' ')
const emptyLine = () => ({
  code: 'SERVICE',
  amount: undefined,
  basis: ''
})
let usedTarget = ''

function applyTarget() {
  const t = props.target
  if (!t || !details.value) return
  const key = JSON.stringify(t)
  if (key === usedTarget) return
  const id = String(t.recordId),
    stage = t.stage
  const budget = details.value.budgets.find(b => String(b.budgetId) === id)
  const claim = details.value.claims.find(c => String(c.claimId) === id)
  const batch = availableSettlements.value.find(b => String(b.memberId) === id ||
    b.status === 'WAIVER_CONFIRMATION' && b.settlementId === claim?.settlementId)
  if (stage === 'BUDGET_REVIEW' && reviewer.value && details.value.canReviewBudget && budget?.status ===
    'PENDING' && !me(budget.applicant)) openDecision('budget', budget)
  else if (stage === 'CLAIM' && batch) openClaim(batch)
  else if (claim && !claim.waiver && reviewer.value && !me(claim.applicant) && !me(claim.beneficiary) &&
    stage === 'EXPENSE_' + claim.status) {
    const action = {
      PENDING: details.value.canPrecheck && 'precheck',
      PRECHECKED: details.value.canFinalReview && 'review'
    } [claim.status]
    if (action && !(action === 'review' && me(claim.firstReviewer))) openDecision(action, claim)
  }
  usedTarget = key
}

watch(() => props.target, applyTarget, {
  deep: true
})
let sequence = 0

async function load() {
  const id = props.task?.orderId
  const current = ++sequence
  if (!id) {
    details.value = null;
    loading.value = false;
    return
  }
  loading.value = true
  error.value = false
  try {
    const result = await financeDetails(id)
    if (sequence === current) {
      details.value = result.data;
      applyTarget()
    }
  } catch {
    if (sequence === current) {
      error.value = true;
      details.value = null
    }
  } finally {
    if (sequence === current) loading.value = false
  }
}

watch([() => props.task?.orderId, () => props.task?.currentUserId], () => {
  usedTarget = "";
  receiptQuery.value = '';
  budgetOpen.value = claimOpen.value = decisionOpen.value = false
  details.value = null
  load()
}, {
  immediate: true
})
watch(() => props.task?.version, load)

function openBudget() {
  Object.assign(budgetForm, {
    requested: undefined,
    reason: ''
  })
  budgetOpen.value = true
}

function openClaim(batch) {
  const own = availableSettlements.value.filter(s => me(s.beneficiary))
  const chosen = batch || (own.length === 1 ? own[0] : availableSettlements.value.length === 1 ?
    availableSettlements.value[0] : null)
  claimUploadKey.value++
  Object.assign(claimForm, {
    beneficiary: chosen?.beneficiary ?? (details.value?.settlements ? null : availableExperts.value[0]),
    settlementId: chosen?.settlementId || null,
    waiver: false,
    reason: '',
    items: [{
      ...emptyLine(),
      amount: chosen?.plannedServiceFee ?? undefined
    }],
    fileId: '',
    fileVersion: '',
    contentHash: ''
  })
  claimOpen.value = true
}

function selectSettlement(id) {
  const batch = availableSettlements.value.find(s => s.settlementId === id)
  claimForm.beneficiary = batch?.beneficiary
  Object.assign(claimForm, {
    fileId: '',
    fileVersion: '',
    contentHash: '',
    reason: '',
    waiver: false,
    items: [{
      ...emptyLine(),
      amount: batch?.plannedServiceFee ?? undefined
    }]
  })
  claimUploadKey.value++
}

function resetLine(line) {
  line.amount = undefined;
  line.basis = ''
}

function applyVoucher(file) {
  if (file.settlementId != null && String(file.settlementId) !== String(claimForm.settlementId)) return
  Object.assign(claimForm, {
    fileId: file.fileId,
    fileVersion: file.fileVersion,
    contentHash: file.contentHash
  })
}

function openDecision(action, row) {
  stage.value = action;
  selection.value = row
  Object.assign(decision, {
    approve: true,
    amount: Number(row.requested ?? row.approved ?? row.submitted),
    itemChecks: [],
    note: '',
    expectedPaymentAt: null
  })
  if (['precheck', 'review'].includes(stage.value) && !row.waiver) {
    const firstChecks = stage.value === 'review' ? details.value.checkedItems.filter(line => line.claimId ===
      row.claimId && line.stage === 'FIRST') : []
    decision.itemChecks = claimLines(row).map((item, index) => {
      const first = firstChecks.find(line => line.index === index)
      return {
        index,
        code: item.code,
        submitted: Number(item.amount),
        amount: Number(first?.amount ?? item.amount),
        first,
        evidence: '',
        basis: item.basis
      }
    })
  }
  decisionOpen.value = true
}

async function save(work, dialog) {
  if (saving.value) return
  saving.value = true
  try {
    await work()
    dialog.value = false
    ElMessage.success('已保存')
    await load()
    emit('refresh')
  } finally {
    saving.value = false
  }
}

function exportLedger() {
  const rows = [
    ['申报编号', '受益人', '申报金额', '核定金额', '状态', '预计支付时间', '净到账', '流水号', '实际发生时间', '本次金额', '回执类型', '冲正原流水']
  ]
  for (const c of details.value.claims) {
    const receipts = details.value.receipts.filter(a => a.claimId === c.claimId)
    for (const r of receipts.length ? receipts : [null]) rows.push([
      c.claimId, c.beneficiary, c.submitted, c.approved, claimStatus(c), c.expectedPaymentAt,
      c.receiptAmount, r?.receiptNo, r?.occurredAt, r?.amount, receiptKinds[r?.kind], r?.originalReceiptNo
    ])
  }
  const quote = v => '"' + String(v ?? '').replace(/^[=+@-]/, "'$&").replaceAll('"', '""') + '"'
  const url = URL.createObjectURL(new Blob(['\uFEFF' + rows.map(r => r.map(quote).join(',')).join('\r\n')], {
    type: 'text/csv;charset=utf-8'
  }))
  const link = document.createElement('a');
  link.href = url;
  link.download = '工单费用对账.csv';
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

function saveBudget() {
  return save(() => requestBudget(props.task.orderId, {
    ...budgetForm
  }), budgetOpen)
}

function saveClaim() {
  const data = {
    ...claimForm
  }
  data.reason = data.reason.trim() || '无'
  if (!data.fileId) Object.assign(data, {
    fileId: null,
    fileVersion: null,
    contentHash: null
  })
  if (data.waiver) Object.assign(data, {
    fileId: null,
    fileVersion: null,
    contentHash: null,
    items: []
  })
  return save(() => submitExpense(props.task.orderId, data), claimOpen)
}

function saveDecision() {
  const action = stage.value,
    row = selection.value,
    id = props.task.orderId
  const evaluation = {
    itemChecks: decision.itemChecks?.map(({
      index,
      amount,
      evidence
    }) => ({
      index,
      amount,
      evidence
    })),
    approve: decision.approve,
    expectedPaymentAt: action === 'review' && decision.approve ? decision.expectedPaymentAt : null,
    amount: action === 'budget' && decision.approve ? decision.amount : null,
    note: decision.note
  }
  if (action === 'budget') return save(() => reviewBudget(id, row.budgetId, evaluation), decisionOpen)
  const review = action === 'precheck' ? precheckExpense : reviewExpense
  return save(() => review(id, row.claimId, evaluation), decisionOpen)
}
</script>

<style scoped>
.finance-panel {
  min-height: 70px;
}

.section-head, .form-row, .actions, .expense-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
}

.section-head {
  justify-content: space-between;
}

.section-head h3 {
  margin: 0;
}

.expanded {
  padding: 0 20px;
  overflow-wrap: anywhere;
}

.budget-summary {
  margin: 16px 0;
}

.budget-summary dl {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(140px, 1fr));
  gap: 12px;
  margin-bottom: 10px;
}

.budget-summary dt {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.budget-summary dd {
  margin: 4px 0 0;
  font-variant-numeric: tabular-nums;
  font-weight: 600;
}

.budget-summary summary {
  cursor: pointer;
  color: var(--el-color-primary);
}

.budget-summary details, .budget-summary > p {
  font-size: 13px;
}

.expense-line {
  margin: 8px 0;
}

.expense-line .el-select {
  width: 120px;
}

.expense-line .el-input {
  flex: 1;
  min-width: 130px;
}

.review-item {
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
  padding: 16px;
  margin: 14px 0;
}

.review-item p {
  overflow-wrap: anywhere;
}

.review-item .el-form-item:last-child {
  margin-bottom: 0;
}

.form-hint {
  width: 100%;
  margin: 6px 0;
  color: var(--el-text-color-secondary);
  line-height: 1.6;
}

.claim-total {
  margin: 12px 0 18px;
  font-weight: 600;
}

.amount-notice {
  margin: 8px 0 16px;
}

.receipt-search {
  max-width: 340px;
  margin: 0 0 12px;
}

.staff-note {
  padding: 12px;
  background: var(--el-fill-color-light);
  line-height: 1.6;
}

.settlement-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
  gap: 12px;
  margin: 14px 0 24px;
}

.settlement-card {
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
  padding: 16px;
}

.settlement-card header, .settlement-card footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.settlement-card p {
  color: var(--el-text-color-secondary);
  line-height: 1.7;
  font-size: 13px;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.settlement-card footer > span {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

@media(max-width: 760px) {
  .settlement-grid {
    grid-template-columns: minmax(0, 1fr);
  }
  .section-head {
    align-items: flex-start;
    flex-direction: column;
  }
  .expense-line {
    flex-direction: column;
    align-items: stretch;
  }
  .expense-line .el-select {
    width: 100%;
  }
  .expense-line .el-input {
    min-width: 0;
  }
}
</style>
