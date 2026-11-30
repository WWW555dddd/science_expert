<template>
  <div class="app-container risk-review-page">
    <div class="page-head">
      <div>
        <span class="eyebrow">RISK REVIEW</span>
        <h2>风险预警审核</h2>
        <p>处理投诉、低评价和信用风险事件。确认或忽略预警不会自动删除档案、退出专家或更改接单状态。</p>
      </div>
      <div class="head-actions">
        <el-button icon="Refresh" :loading="syncing" @click="syncFeedback">
          同步本机构工单评价
        </el-button>
        <el-tag type="danger" effect="plain">人工审核</el-tag>
      </div>
    </div>

    <el-alert
      v-if="operationNotice"
      :title="operationNotice.title"
      :description="operationNotice.description"
      :type="operationNotice.type"
      :closable="true"
      show-icon
      class="operation-notice"
      @close="operationNotice = null"
    />

    <el-form :inline="true" class="search-form">
      <el-form-item label="预警状态">
        <el-select v-model="queryParams.status" clearable placeholder="全部" style="width: 150px">
          <el-option label="待处理" value="OPEN" />
          <el-option label="已确认" value="ACKNOWLEDGED" />
          <el-option label="已忽略" value="DISMISSED" />
          <el-option label="已撤销" value="CANCELLED" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="loadList">查询</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-card shadow="never">
      <el-table :data="risks" v-loading="loading" border>
        <el-table-column label="专家" width="130">
          <template #default="{ row }">{{ row.realName || ("用户 " + row.userId) }}</template>
        </el-table-column>
        <el-table-column label="信誉分" width="90" align="center">
          <template #default="{ row }">
            <el-tag
              :type="Number(row.creditScore ?? 100) < 70 ? 'danger' : 'success'"
              size="small"
            >
              {{ row.creditScore ?? 100 }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="风险类型" width="130">
          <template #default="{ row }">{{ riskTypeText(row.riskType) }}</template>
        </el-table-column>
        <el-table-column label="等级" width="90">
          <template #default="{ row }">
            <el-tag :type="severityTag(row.severity)" size="small">{{ row.severity }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="风险标题" prop="title" min-width="220" show-overflow-tooltip />
        <el-table-column label="摘要" prop="summary" min-width="320" show-overflow-tooltip />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="来源" width="130" prop="sourceSystem" />
        <el-table-column label="操作" width="110">
          <template #default="{ row }">
            <el-button link type="primary" icon="View" @click="openDetail(row)">
              {{ row.status === "OPEN" ? "审核" : "查看" }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <pagination
        v-show="total > 0"
        :total="total"
        v-model:page="queryParams.pageNum"
        v-model:limit="queryParams.pageSize"
        @pagination="loadList"
      />
    </el-card>

    <el-dialog v-model="dialogOpen" title="风险预警审核" width="720px" append-to-body>
      <div v-loading="detailLoading">
        <el-alert
          v-if="operationNotice"
          :title="operationNotice.title"
          :description="operationNotice.description"
          :type="operationNotice.type"
          :closable="false"
          show-icon
          class="review-result"
        />
        <el-descriptions :column="2" border>
          <el-descriptions-item label="专家">{{ current.realName || ("用户 " + current.userId) }}</el-descriptions-item>
          <el-descriptions-item label="当前信誉分">{{ current.creditScore ?? 100 }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{ riskTypeText(current.riskType) }}</el-descriptions-item>
          <el-descriptions-item label="等级">
            <el-tag :type="severityTag(current.severity)" size="small">{{ current.severity }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="处理状态">
            <el-tag :type="statusTag(current.status)" size="small">{{ statusText(current.status) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="来源">{{ current.sourceSystem }}</el-descriptions-item>
          <el-descriptions-item label="建议积分变化">
            {{ current.creditDelta == null ? "按风险等级规则" : signed(current.creditDelta) }}
          </el-descriptions-item>
          <el-descriptions-item label="审核人">{{ current.reviewerName || "尚未审核" }}</el-descriptions-item>
          <el-descriptions-item label="标题" :span="2">{{ current.title }}</el-descriptions-item>
          <el-descriptions-item label="摘要" :span="2">{{ current.summary }}</el-descriptions-item>
          <el-descriptions-item v-if="current.reviewComment" label="审核意见" :span="2">
            {{ current.reviewComment }}
          </el-descriptions-item>
        </el-descriptions>
        <el-alert
          v-if="current.status === 'CANCELLED'"
          title="风险已随原评价撤销"
          description="原工单评价申诉成立，本风险预警已自动关闭，不会扣分。"
          type="info"
          :closable="false"
          show-icon
          class="risk-tip"
        />
        <el-alert
          v-if="current.status === 'OPEN'"
          title="确认预警会应用来源工单评价的真实积分变化；信誉分低于 70 时将生成禁止接单申请，审核通过后生效。忽略预警不扣分。"
          type="warning"
          :closable="false"
          show-icon
          class="risk-tip"
        />
        <el-form v-if="current.status === 'OPEN'" label-position="top">
          <el-form-item label="审核意见">
            <el-input v-model="reviewComment" type="textarea" :rows="3" />
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <el-button @click="dialogOpen = false">
          {{ current.status === "OPEN" ? "关闭" : "完成" }}
        </el-button>
        <template v-if="current.status === 'OPEN'">
          <el-button type="info" plain :loading="reviewing" @click="submit('DISMISS')">忽略预警</el-button>
          <el-button type="primary" :loading="reviewing" @click="submit('ACKNOWLEDGE')">确认并记录</el-button>
        </template>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ExpertRiskReview">
import {
  getRiskReview,
  listRiskReviews,
  reviewRisk,
  syncServiceProfileFeedback
} from "@/api/expert/platform"

const loading = ref(false)
const detailLoading = ref(false)
const reviewing = ref(false)
const syncing = ref(false)
const risks = ref([])
const total = ref(0)
const dialogOpen = ref(false)
const current = ref({})
const reviewComment = ref("")
const operationNotice = ref(null)
let listRequestId = 0
const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  status: "OPEN"
})

async function loadList() {
  const requestId = ++listRequestId
  loading.value = true
  try {
    const res = await listRiskReviews(queryParams)
    if (requestId === listRequestId) {
      risks.value = res.rows || []
      total.value = res.total || 0
    }
  }
  catch {
    // 请求层已经统一展示错误信息。
  }
  finally {
    if (requestId === listRequestId) loading.value = false
  }
}

function resetQuery() {
  queryParams.status = "OPEN"
  queryParams.pageNum = 1
  loadList()
}

function syncFeedback() {
  syncing.value = true
  syncServiceProfileFeedback()
    .then(res => {
      const expertCount = res.data?.expertCount || 0
      const riskCount = (res.data?.experts || [])
        .reduce((sum, item) => sum + Number(item.riskSuggestionCount || 0), 0)
      ElMessage.success(`已同步 ${expertCount} 位专家，生成或确认 ${riskCount} 条风险建议`)
      loadList()
    })
    .finally(() => {
      syncing.value = false
    })
}

async function openDetail(row) {
  dialogOpen.value = true
  detailLoading.value = true
  reviewComment.value = ""
  operationNotice.value = null
  current.value = { ...row }
  try {
    const res = await getRiskReview(row.riskId)
    current.value = res.data || {}
  }
  catch {
    // 保留列表行数据，请求层已经提示详情加载失败。
  }
  finally {
    detailLoading.value = false
  }
}

async function submit(action) {
  if (reviewing.value || current.value.status !== "OPEN") return
  if (action === "DISMISS" && !reviewComment.value.trim()) {
    ElMessage.warning("忽略预警时必须填写审核意见")
    return
  }
  reviewing.value = true
  operationNotice.value = null
  try {
    const res = await reviewRisk(current.value.riskId, {
      action,
      version: current.value.version,
      comment: reviewComment.value || undefined
    })
    const result = res.data || {}
    const changedRisk = result.risk
    if (changedRisk) current.value = { ...current.value, ...changedRisk }
    const change = result.creditChange
    const confirmed = action === "ACKNOWLEDGE"
    let description = confirmed
      ? "审核已通过，风险预警已从待处理列表移除。"
      : "预警已忽略，风险预警已从待处理列表移除。"
    if (change) {
      description = `审核已通过，信誉分 ${change.beforeScore} → ${change.afterScore}。`
      if (change.blockRequested) {
        description += " 已生成禁止接单申请，请到专家状态审核中处理。"
      }
      else if (change.blocked) {
        description += " 专家当前处于禁止接单状态。"
      }
    }
    operationNotice.value = {
      type: confirmed ? "success" : "info",
      title: confirmed ? "风险预警已确认" : "风险预警已忽略",
      description
    }
    ElMessage.success(operationNotice.value.title)
    await loadList()
  }
  catch {
    // 请求层已经统一展示错误信息，保留弹窗供审核人重试或刷新。
  }
  finally {
    reviewing.value = false
  }
}

function riskTypeText(value) {
  return {
    COMPLAINT: "投诉",
    LOW_EVALUATION: "低评价",
    CREDIT_WARNING: "信用预警"
  }[value] || value
}

function severityTag(value) {
  return { HIGH: "danger", MEDIUM: "warning", LOW: "info" }[value] || "info"
}

function signed(value) {
  const number = Number(value || 0)
  return number > 0 ? `+${number}` : String(number)
}

function statusText(value) {
  return {
    OPEN: "待处理",
    ACKNOWLEDGED: "已确认",
    DISMISSED: "已忽略",
    CANCELLED: "已撤销"
  }[value] || value
}

function statusTag(value) {
  return {
    OPEN: "danger",
    ACKNOWLEDGED: "success",
    DISMISSED: "info",
    CANCELLED: "info"
  }[value] || "info"
}

loadList()
</script>

<style scoped lang="scss">
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 20px;
  padding: 18px 22px;
  margin-bottom: 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  background: linear-gradient(135deg, color-mix(in srgb, var(--el-color-danger) 7%, #fff), #fff 55%);
  h2 {
    margin: 5px 0 8px;
    color: #20384b;
  }
  p {
    margin: 0;
    color: var(--el-text-color-secondary);
    line-height: 1.65;
  }
}
.eyebrow {
  color: var(--el-color-danger);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: .12em;
}
.head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.search-form {
  padding: 16px 16px 0;
  margin-bottom: 16px;
  border-radius: 10px;
  background: #fff;
}
.operation-notice {
  margin-bottom: 16px;
}
.review-result {
  margin-bottom: 16px;
}
.risk-tip {
  margin-top: 16px;
}
</style>
