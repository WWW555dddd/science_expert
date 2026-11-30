<template>
  <div class="app-container business-workspace">
    <div class="page-head">
      <div>
        <span class="eyebrow">BUSINESS EXPERT VIEW</span>
        <h2>业务专家查询</h2>
        <p>查看正式认证专家的有效档案、能力画像、服务时间、工单占用和履约评价。</p>
      </div>
      <el-tag type="info" effect="plain">只读</el-tag>
    </div>

    <el-alert
      title="本页面只提供专家资料查询，不发起接单、不确认安排、不修改档案、画像或长期利益冲突声明。"
      type="info"
      :closable="false"
      show-icon
      class="read-only-tip"
    />

    <el-form :inline="true" :model="queryParams" class="search-form">
      <el-form-item label="业务关键词">
        <el-input
          v-model="queryParams.keyword"
          clearable
          placeholder="姓名、单位、专业、产业或区域"
          style="width: 270px"
          @keyup.enter="handleQuery"
        />
      </el-form-item>
      <el-form-item label="专家姓名">
        <el-input v-model="queryParams.realName" clearable placeholder="姓名" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="所属单位">
        <el-input v-model="queryParams.organization" clearable placeholder="单位" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="接单状态">
        <el-select v-model="queryParams.serviceStatus" clearable placeholder="全部" style="width: 140px">
          <el-option label="正常接单" value="AVAILABLE" />
          <el-option label="暂停接单" value="PAUSED" />
          <el-option label="信誉禁止接单" value="CREDIT_BLOCKED" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">查询</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-card shadow="never">
      <el-table :data="experts" v-loading="loading" row-key="userId" border>
        <el-table-column label="专家" width="170" fixed="left">
          <template #default="{ row }">
            <strong>{{ row.realName }}</strong>
            <div class="sub-text">{{ row.professionalTitle || "未填写职称" }}</div>
          </template>
        </el-table-column>
        <el-table-column label="单位 / 区域" min-width="210" show-overflow-tooltip>
          <template #default="{ row }">
            <div>{{ row.organization || "未填写单位" }}</div>
            <div class="sub-text">{{ row.serviceRegion || "未填写服务区域" }}</div>
          </template>
        </el-table-column>
        <el-table-column label="专业方向" prop="researchField" min-width="180" show-overflow-tooltip />
        <el-table-column label="产业领域" prop="industryField" min-width="160" show-overflow-tooltip />
        <el-table-column label="有效档案" width="115" align="center">
          <template #default="{ row }">
            <el-tag type="success" size="small">已认证</el-tag>
            <div class="sub-text">档案 V{{ row.profileVersion || 0 }}</div>
          </template>
        </el-table-column>
        <el-table-column label="接单状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.serviceStatus)" size="small">
              {{ statusText(row.serviceStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="画像版本" width="125" align="center">
          <template #default="{ row }">
            <el-tag
              v-if="Number(row.latestGraphVersion ?? row.graphVersion ?? 0) > 0"
              type="success"
              size="small"
            >
              V{{ row.latestGraphVersion ?? row.graphVersion }}
            </el-tag>
            <span v-else class="sub-text">暂无</span>
            <div class="sub-text">{{ row.scheduleCount || 0 }} 个时段</div>
          </template>
        </el-table-column>
        <el-table-column label="入库时间" prop="approvedTime" width="165" />
        <el-table-column label="操作" width="140" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" icon="View" @click="openDetail(row)">
              查看专家资料
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <pagination
        v-show="total > 0"
        :total="total"
        v-model:page="queryParams.pageNum"
        v-model:limit="queryParams.pageSize"
        @pagination="getList"
      />
    </el-card>

    <el-drawer
      v-model="detailOpen"
      :title="`${detail.expert?.realName || '专家'} · 业务只读资料`"
      size="92%"
      destroy-on-close
    >
      <div v-loading="detailLoading" class="detail-shell">
        <template v-if="detail.expert">
          <div class="expert-hero">
            <div>
              <div class="hero-title">
                <h3>{{ detail.expert.realName }}</h3>
                <el-tag :type="statusTag(detail.expert.serviceStatus)" size="small">
                  {{ statusText(detail.expert.serviceStatus) }}
                </el-tag>
                <el-tag type="success" size="small">有效档案</el-tag>
              </div>
              <p>
                {{ detail.expert.organization || "未填写单位" }}
                · {{ detail.expert.professionalTitle || "未填写职称" }}
                · {{ detail.expert.serviceRegion || "未填写服务区域" }}
              </p>
            </div>
            <div class="hero-version">
              <span>档案版本</span>
              <strong>V{{ detail.expert.profileVersion || 0 }}</strong>
              <span>画像版本</span>
              <strong v-if="Number(detail.expert.graphVersion || 0) > 0">
                V{{ detail.expert.graphVersion }}
              </strong>
              <strong v-else class="empty-version">暂无</strong>
            </div>
          </div>

          <el-tabs v-model="activeTab" class="business-tabs">
            <el-tab-pane label="有效档案" name="overview">
              <el-card shadow="never">
                <el-descriptions :column="3" border>
                  <el-descriptions-item label="专业方向">{{ detail.expert.researchField || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="产业领域">{{ detail.expert.industryField || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="服务区域">{{ detail.expert.serviceRegion || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="认证状态">已认证</el-descriptions-item>
                  <el-descriptions-item label="接单状态">{{ statusText(detail.expert.serviceStatus) }}</el-descriptions-item>
                  <el-descriptions-item label="入库时间">{{ detail.expert.approvedTime || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="专家简介" :span="3">
                    {{ detail.expert.careerSummary || "暂无简介" }}
                  </el-descriptions-item>
                </el-descriptions>
              </el-card>
            </el-tab-pane>

            <el-tab-pane label="能力画像" name="profile">
              <div v-if="detail.dimensions?.length" class="profile-summary">
                <div>
                  <span>已发布维度</span>
                  <strong>{{ scoredDimensions.length }}</strong>
                </div>
                <div>
                  <span>证据冲突维度</span>
                  <strong>{{ conflictDimensionCount }}</strong>
                </div>
                <div>
                  <span>画像覆盖率</span>
                  <strong>{{ profileCoverage }}%</strong>
                </div>
              </div>
              <el-table v-if="detail.dimensions?.length" :data="detail.dimensions" border max-height="600">
                <el-table-column label="维度组" prop="groupName" width="180" fixed="left" />
                <el-table-column label="能力维度" prop="dimensionName" min-width="190" fixed="left" />
                <el-table-column label="评分" width="90" align="center">
                  <template #default="{ row }">{{ scoreText(row) }}</template>
                </el-table-column>
                <el-table-column label="状态" width="115">
                  <template #default="{ row }">
                    <el-tag :type="dimensionTag(row.dataStatus)" size="small">
                      {{ dimensionStatusText(row.dataStatus) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column label="证据摘要" prop="evidence" min-width="360" show-overflow-tooltip>
                  <template #default="{ row }">{{ row.evidence || "证据不足" }}</template>
                </el-table-column>
              </el-table>
              <el-empty v-else description="暂无已发布能力画像" />
            </el-tab-pane>

            <el-tab-pane label="常规服务时间" name="schedule">
              <el-alert
                title="常规服务时间是专家长期声明，仅用于资料查看，不代表具体任务已经可用。"
                type="info"
                :closable="false"
                show-icon
                class="tab-tip"
              />
              <el-table :data="detail.schedules || []" border>
                <el-table-column label="星期" width="110">
                  <template #default="{ row }">{{ weekdayText(row.weekday) }}</template>
                </el-table-column>
                <el-table-column label="服务时间" width="160">
                  <template #default="{ row }">{{ row.startTime }}–{{ row.endTime }}</template>
                </el-table-column>
                <el-table-column label="服务方式" width="130">
                  <template #default="{ row }">{{ modeText(row.serviceMode) }}</template>
                </el-table-column>
                <el-table-column label="生效日期" prop="effectiveFrom" width="150" />
              </el-table>
            </el-tab-pane>

            <el-tab-pane label="业务时间占用" name="occupancy">
              <el-alert
                title="仅展示当前服务工单形成的在途任职和未来排期，不读取旧版模拟业务快照。"
                type="info"
                :closable="false"
                show-icon
                class="tab-tip"
              />
              <el-table :data="detail.occupancyPeriods || []" border empty-text="当前没有在途或未来服务工单占用">
                <el-table-column label="工单编号" prop="workOrderNo" min-width="210" />
                <el-table-column label="服务范围" prop="serviceScope" min-width="220" show-overflow-tooltip />
                <el-table-column label="任职" width="110">
                  <template #default="{ row }">{{ responsibilityText(row.responsibility) }}</template>
                </el-table-column>
                <el-table-column label="计划时间" min-width="310">
                  <template #default="{ row }">{{ formatDateTime(row.serviceStart) }} 至 {{ formatDateTime(row.serviceEnd) }}</template>
                </el-table-column>
                <el-table-column label="状态" width="120">
                  <template #default="{ row }">{{ executionText(row.executionStatus) }}</template>
                </el-table-column>
              </el-table>
            </el-tab-pane>

            <el-tab-pane label="利益冲突说明" name="conflict">
              <el-alert
                :title="detail.conflict?.message"
                type="warning"
                :closable="false"
                show-icon
                class="tab-tip"
              />
              <el-card
                v-if="detail.conflict?.declaration?.materialId"
                shadow="never"
                header="最近一次已审核声明"
              >
                <el-descriptions :column="2" border>
                  <el-descriptions-item label="材料文件">
                    {{ detail.conflict.declaration.fileName || "-" }}
                  </el-descriptions-item>
                  <el-descriptions-item label="材料版本">
                    V{{ detail.conflict.declaration.versionNo || "-" }}
                  </el-descriptions-item>
                  <el-descriptions-item label="有效性">
                    {{ detail.conflict.declaration.validityStatus === "EXPIRED" ? "已过期" : "当前有效" }}
                  </el-descriptions-item>
                  <el-descriptions-item label="有效期">
                    {{ validityText(detail.conflict.declaration) }}
                  </el-descriptions-item>
                  <el-descriptions-item label="审核意见" :span="2">
                    {{ detail.conflict.declaration.reviewComment || "无补充意见" }}
                  </el-descriptions-item>
                </el-descriptions>
              </el-card>
              <el-empty v-else description="未找到已审核通过的利益冲突说明" :image-size="72" />

              <el-card shadow="never" header="利益冲突与独立性画像" class="detail-block">
                <el-table :data="detail.conflict?.dimensions || []" border>
                  <el-table-column label="维度" prop="dimensionName" min-width="180" />
                  <el-table-column label="评分" width="90" align="center">
                    <template #default="{ row }">{{ scoreText(row) }}</template>
                  </el-table-column>
                  <el-table-column label="状态" width="110">
                    <template #default="{ row }">
                      <el-tag :type="dimensionTag(row.dataStatus)" size="small">
                        {{ dimensionStatusText(row.dataStatus) }}
                      </el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column label="证据摘要" prop="evidence" min-width="360" show-overflow-tooltip />
                </el-table>
              </el-card>
            </el-tab-pane>

            <el-tab-pane label="工单履约评价" name="feedback">
              <el-alert
                title="仅展示当前登录机构内、已经审核通过或申诉处理中的有效评价。评价明细按工单归集。"
                type="info"
                :closable="false"
                show-icon
                class="tab-tip"
              />
              <div v-loading="feedbackLoading">
                <el-empty
                  v-if="!feedback.orders?.length"
                  description="当前机构内暂无有效工单评价"
                />
                <el-card
                  v-for="order in feedback.orders || []"
                  v-else
                  :key="order.orderId"
                  shadow="never"
                  class="feedback-order"
                >
                  <template #header>
                    <div class="feedback-order-head">
                      <div>
                        <strong>工单 {{ order.orderId }}</strong>
                        <span>{{ order.ratings?.length || 0 }} 条有效评价</span>
                      </div>
                      <div>
                        <el-tag :type="order.creditDelta < 0 ? 'danger' : 'success'" size="small">
                          本单积分 {{ signed(order.creditDelta) }}
                        </el-tag>
                        <el-tag v-if="order.warnings" type="warning" size="small">
                          {{ order.warnings }} 条低分预警
                        </el-tag>
                      </div>
                    </div>
                  </template>
                  <div v-for="rating in order.ratings || []" :key="rating.ratingId" class="rating-row">
                    <div class="rating-head">
                      <div>
                        <el-tag size="small" effect="plain">{{ dutyText(rating.duty) }}</el-tag>
                        <strong>综合 {{ rating.overallStars }} 星</strong>
                        <el-tag v-if="rating.lowScoreWarning" type="danger" size="small">低分预警</el-tag>
                      </div>
                      <span>{{ formatDateTime(rating.reviewedAt) }}</span>
                    </div>
                    <div class="rating-dimensions">
                      <span>{{ rating.firstDimension }}：{{ rating.firstScore }} 星</span>
                      <span>{{ rating.secondDimension }}：{{ rating.secondScore }} 星</span>
                      <span>积分 {{ signed(rating.creditDelta) }}</span>
                    </div>
                    <p>{{ rating.grounds || "评价人未填写文字依据" }}</p>
                    <small>评价ID：{{ rating.ratingId }} · 规则：{{ rating.ruleVersion || "-" }}</small>
                  </div>
                </el-card>
              </div>
            </el-tab-pane>
          </el-tabs>
        </template>
        <el-empty v-else description="请选择专家查看有效业务资料" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="BusinessExpert">
import {
  getBusinessExpertDetail,
  getServiceProfileFeedback,
  listBusinessExperts
} from "@/api/expert/platform"

const loading = ref(false)
const experts = ref([])
const total = ref(0)
const detailOpen = ref(false)
const detailLoading = ref(false)
const feedbackLoading = ref(false)
const detail = ref({})
const feedback = ref({ orders: [] })
const activeTab = ref("overview")
const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  keyword: undefined,
  realName: undefined,
  organization: undefined,
  serviceStatus: undefined
})

const scoredDimensions = computed(() =>
  (detail.value.dimensions || []).filter(item =>
    item.dataStatus === "AVAILABLE" || item.dataStatus === "CONFLICT"
  )
)
const conflictDimensionCount = computed(() =>
  (detail.value.dimensions || []).filter(item => item.dataStatus === "CONFLICT").length
)
const profileCoverage = computed(() => {
  const totalCount = detail.value.dimensions?.length || 0
  return totalCount ? Math.round(scoredDimensions.value.length * 100 / totalCount) : 0
})

function getList() {
  loading.value = true
  listBusinessExperts(queryParams)
    .then(res => {
      experts.value = res.rows || []
      total.value = res.total || 0
    })
    .finally(() => {
      loading.value = false
    })
}

function handleQuery() {
  queryParams.pageNum = 1
  getList()
}

function resetQuery() {
  Object.assign(queryParams, {
    pageNum: 1,
    keyword: undefined,
    realName: undefined,
    organization: undefined,
    serviceStatus: undefined
  })
  getList()
}

function openDetail(row) {
  detail.value = {}
  feedback.value = { orders: [] }
  activeTab.value = "overview"
  detailOpen.value = true
  detailLoading.value = true
  getBusinessExpertDetail(row.userId)
    .then(res => {
      detail.value = res.data || {}
      loadFeedback(row.userId)
    })
    .finally(() => {
      detailLoading.value = false
    })
}

function loadFeedback(userId) {
  feedbackLoading.value = true
  getServiceProfileFeedback(userId)
    .then(res => {
      feedback.value = res.data || { orders: [] }
    })
    .catch(() => {
      feedback.value = { orders: [] }
    })
    .finally(() => {
      feedbackLoading.value = false
    })
}

function statusText(value) {
  return {
    AVAILABLE: "正常接单",
    PAUSED: "暂停接单",
    CREDIT_BLOCKED: "信誉禁止接单",
    PENDING_CERTIFICATION: "待认证",
    EXITED: "已退出"
  }[value] || value || "未知"
}

function statusTag(value) {
  return value === "AVAILABLE" ? "success"
    : value === "CREDIT_BLOCKED" || value === "EXITED" ? "danger" : "warning"
}

function weekdayText(value) {
  return ["", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日"][Number(value)] || "-"
}

function modeText(value) {
  return { REMOTE: "远程", ONSITE: "现场", BOTH: "远程或现场" }[value] || value || "-"
}

function responsibilityText(value) {
  return { LEAD_EXPERT: "牵头专家", COLLABORATOR: "协作专家" }[value] || value || "-"
}

function executionText(value) {
  return {
    WAIT_CONFIRM: "待专家启动",
    IN_PROGRESS: "执行中",
    COMPLETED: "已完成",
    PAUSED: "暂停等待",
    CONFIRMING: "交接确认中"
  }[value] || value || "-"
}

function dimensionStatusText(value) {
  return {
    AVAILABLE: "有证据",
    CONFLICT: "证据冲突",
    INSUFFICIENT_EVIDENCE: "证据不足"
  }[value] || "未知"
}

function dimensionTag(value) {
  return { AVAILABLE: "success", CONFLICT: "danger", INSUFFICIENT_EVIDENCE: "info" }[value] || "info"
}

function scoreText(row) {
  return row.dataStatus === "INSUFFICIENT_EVIDENCE" ? "—" : Math.round(Number(row.score || 0))
}

function validityText(declaration) {
  if (!declaration.validFrom && !declaration.validUntil) return "长期有效"
  return `${declaration.validFrom || "不限"} 至 ${declaration.validUntil || "长期"}`
}

function dutyText(value) {
  return {
    CUSTOMER: "需求方",
    BUSINESS: "业务经办人",
    REPORT_REVIEWER: "报告复核人",
    LEAD_EXPERT: "牵头专家",
    COLLABORATOR: "协作专家"
  }[value] || value || "评价人"
}

function signed(value) {
  const number = Number(value || 0)
  return number > 0 ? `+${number}` : String(number)
}

function formatDateTime(value) {
  return value ? String(value).replace("T", " ").slice(0, 16) : "-"
}

getList()
</script>

<style scoped lang="scss">
.business-workspace {
  .page-head {
    display: flex;
    justify-content: space-between;
    align-items: flex-start;
    gap: 20px;
    padding: 18px 22px;
    margin-bottom: 16px;
    border: 1px solid var(--el-border-color-lighter);
    border-radius: 10px;
    background: linear-gradient(135deg, color-mix(in srgb, var(--el-color-primary) 8%, #fff), #fff 55%);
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
    color: var(--el-color-primary);
    font-size: 11px;
    font-weight: 700;
    letter-spacing: .12em;
  }
}
.read-only-tip {
  margin-bottom: 16px;
}
.search-form {
  padding: 16px 16px 0;
  margin-bottom: 16px;
  border-radius: 10px;
  background: #fff;
}
.sub-text {
  margin-top: 3px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.detail-shell {
  min-height: 360px;
}
.expert-hero {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 24px;
  padding: 18px 20px;
  margin-bottom: 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  background: var(--el-fill-color-extra-light);
  h3 {
    margin: 0;
    color: #20384b;
  }
  p {
    margin: 8px 0 0;
    color: var(--el-text-color-secondary);
  }
}
.hero-title {
  display: flex;
  align-items: center;
  gap: 9px;
}
.hero-version {
  display: grid;
  grid-template-columns: auto auto;
  gap: 5px 10px;
  text-align: right;
  span {
    color: var(--el-text-color-secondary);
    font-size: 12px;
  }
  strong {
    color: var(--el-color-primary);
  }
  .empty-version {
    color: var(--el-text-color-secondary);
    font-weight: 400;
  }
}
.business-tabs {
  margin-top: 4px;
}
.detail-block,
.tab-tip {
  margin-top: 16px;
}
.profile-summary {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
  > div {
    padding: 14px 16px;
    border: 1px solid var(--el-border-color-lighter);
    border-radius: 9px;
    background: var(--el-fill-color-extra-light);
  }
  span,
  strong {
    display: block;
  }
  span {
    color: var(--el-text-color-secondary);
    font-size: 12px;
  }
  strong {
    margin-top: 6px;
    color: #27475d;
    font-size: 24px;
  }
}
.feedback-order {
  margin-top: 14px;
}
.feedback-order-head,
.rating-head,
.rating-dimensions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.feedback-order-head {
  div {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  span {
    color: var(--el-text-color-secondary);
    font-size: 12px;
  }
}
.rating-row {
  padding: 14px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
  &:last-child {
    border-bottom: 0;
  }
  p {
    margin: 10px 0;
    color: #334b5d;
    line-height: 1.75;
  }
  small {
    color: var(--el-text-color-secondary);
  }
}
.rating-head,
.rating-dimensions {
  justify-content: flex-start;
  flex-wrap: wrap;
  div {
    display: flex;
    align-items: center;
    gap: 8px;
  }
}
.rating-dimensions {
  margin-top: 8px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
@media (max-width: 900px) {
  .profile-summary {
    grid-template-columns: 1fr;
  }
  .expert-hero {
    flex-direction: column;
    align-items: flex-start;
  }
  .hero-version {
    text-align: left;
  }
}
</style>
