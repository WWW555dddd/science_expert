<template>
  <div class="app-container" v-loading="loading">
    <el-card shadow="never" class="graph-header">
      <div>
        <span class="eyebrow">PROFILE SNAPSHOT</span>
        <h2>专家能力画像</h2>
        <p>系统基于已审核认证材料独立派生30维画像。每个分数均可回溯到材料证据和画像规则版本。</p>
      </div>
      <div class="graph-meta">
        <el-tag :type="graphTagType" effect="dark">
          {{ graphStatusText }}
        </el-tag>
        <el-tag v-if="profileKindLabel" type="warning" effect="plain">{{ profileKindLabel }}</el-tag>
        <strong v-if="graph.status === 'APPROVED'">V{{ graph.graphVersion }}</strong>
        <span>证据覆盖 {{ graph.coverage || 0 }}%</span>
        <span>平均能力分 {{ averageScore }}</span>
      </div>
    </el-card>

    <el-empty
      v-if="!dimensions.length"
      :description="graph.message || '正式认证通过并生成正式画像后，才可查看能力画像'"
    />
    <div v-else class="dimension-groups">
      <el-card v-for="group in groups" :key="group.groupCode" shadow="never" class="dimension-card">
        <template #header>
          <div class="group-title">
            <span>{{ group.groupName }}</span>
            <strong>{{ group.average }}</strong>
          </div>
        </template>
        <div v-for="dimension in group.items" :key="dimension.dimensionCode" class="dimension-row">
          <div class="dimension-label">
            <span>{{ dimension.dimensionName }}</span>
            <el-tooltip :content="dimensionTooltip(dimension)" placement="top">
              <el-button link icon="InfoFilled" />
            </el-tooltip>
          </div>
          <el-tag v-if="dimension.dataStatus === 'INSUFFICIENT_EVIDENCE'" type="info" size="small">
            证据不足
          </el-tag>
          <el-tag v-else-if="dimension.dataStatus === 'CONFLICT'" type="danger" size="small">
            冲突 · {{ Math.round(Number(dimension.score || 0)) }}
          </el-tag>
          <el-progress
            v-else
            :percentage="Number(dimension.score || 0)"
            :stroke-width="9"
            :color="scoreColor(dimension.score)"
          />
          <small v-if="dimension.dataStatus !== 'INSUFFICIENT_EVIDENCE'">
            置信度 {{ Math.round(Number(dimension.confidence || 0) * 100) }}%
            · {{ dimension.sourceCount || 0 }} 份材料证据
          </small>
          <small v-else>不生成占位分</small>
        </div>
      </el-card>
    </div>

    <el-card shadow="never" class="feedback-card">
      <template #header>
        <div class="feedback-head">
          <div>
            <strong>工单履约评价</strong>
            <span>当前登录机构内，与本专家有关的有效评价，按工单归集。</span>
          </div>
          <el-button icon="Refresh" :loading="feedbackLoading" @click="loadFeedback">刷新</el-button>
        </div>
      </template>
      <div v-loading="feedbackLoading">
        <el-empty
          v-if="!feedback.orders?.length"
          description="暂无已生效的工单评价"
          :image-size="70"
        />
        <el-card
          v-for="order in feedback.orders || []"
          v-else
          :key="order.orderId"
          shadow="never"
          class="order-card"
        >
          <template #header>
            <div class="feedback-head">
              <div>
                <strong>工单 {{ order.orderId }}</strong>
                <span>{{ order.ratings?.length || 0 }} 条评价</span>
              </div>
              <div class="order-tags">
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
            <div class="rating-top">
              <div>
                <el-tag size="small" effect="plain">{{ dutyText(rating.duty) }}</el-tag>
                <strong>综合 {{ rating.overallStars }} 星</strong>
                <el-tag v-if="rating.lowScoreWarning" type="danger" size="small">低分预警</el-tag>
              </div>
              <span>{{ formatDateTime(rating.reviewedAt) }}</span>
            </div>
            <div class="rating-scores">
              <span>{{ rating.firstDimension }}：{{ rating.firstScore }} 星</span>
              <span>{{ rating.secondDimension }}：{{ rating.secondScore }} 星</span>
              <span>积分 {{ signed(rating.creditDelta) }}</span>
            </div>
            <p>{{ rating.grounds || "评价人未填写文字依据" }}</p>
            <small>{{ rating.ruleVersion || "历史评价" }} · {{ rating.ratingId }}</small>
          </div>
        </el-card>
      </div>
    </el-card>
  </div>
</template>

<script setup name="ExpertGraph">
import {
  getExpertGraph,
  getServiceProfileFeedback
} from "@/api/expert/platform"
import useUserStore from "@/store/modules/user"

const userStore = useUserStore()
const loading = ref(false)
const feedbackLoading = ref(false)
const graph = ref({ dimensions: [] })
const feedback = ref({ orders: [] })
const dimensions = computed(() => graph.value.dimensions || [])
const graphTagType = computed(() => ({
  APPROVED: "success",
  PARTIAL: "warning",
  PENDING: "info",
  UNAVAILABLE: "info"
})[graph.value.status] || "info")
const graphStatusText = computed(() => ({
  APPROVED: "正式能力画像",
  PARTIAL: "部分能力画像",
  PENDING: "画像待生成",
  UNAVAILABLE: "暂无画像"
})[graph.value.status] || "暂无画像")
const profileKindLabel = computed(() => ({
  LEGACY_PROFILE: "旧版评分画像",
  EVIDENCE_SCORE: "独立30维画像",
  GRAPH_PROFILE: "历史知识图谱画像",
  MIXED: "混合来源画像"
})[graph.value.profileKind] || "")
const averageScore = computed(() => {
  const scored = dimensions.value.filter(item =>
    item.dataStatus === "AVAILABLE" || item.dataStatus === "CONFLICT"
  )
  if (!scored.length) return 0
  const total = scored.reduce((sum, item) => sum + Number(item.score || 0), 0)
  return Math.round(total / scored.length)
})
const groups = computed(() => {
  const result = new Map()
  dimensions.value.forEach(item => {
    if (!result.has(item.groupCode)) {
      result.set(item.groupCode, {
        groupCode: item.groupCode,
        groupName: item.groupName,
        items: []
      })
    }
    result.get(item.groupCode).items.push(item)
  })
  return [...result.values()].map(group => ({
    ...group,
    average: group.items.some(item => item.dataStatus !== "INSUFFICIENT_EVIDENCE")
      ? Math.round(
          group.items
            .filter(item => item.dataStatus !== "INSUFFICIENT_EVIDENCE")
            .reduce((sum, item) => sum + Number(item.score || 0), 0)
          / group.items.filter(item => item.dataStatus !== "INSUFFICIENT_EVIDENCE").length
        )
      : "—"
  }))
})

function scoreColor(score) {
  if (Number(score) >= 80) return "#2f9e76"
  if (Number(score) >= 60) return "#3c82c4"
  if (Number(score) >= 40) return "#d89c35"
  return "#c75b5b"
}

function dimensionTooltip(dimension) {
  const definition = dimension.description
    ? `维度说明：${dimension.description}\n`
    : ""
  if (dimension.evidenceItems?.length) {
    return definition + dimension.evidenceItems
      .slice(0, 3)
      .map(item => `材料#${item.materialId}：${item.evidence}`)
      .join("\n")
  }
  return definition + (dimension.evidence || "暂无可追溯证据")
}

function loadFeedback() {
  if (!userStore.id) return
  feedbackLoading.value = true
  getServiceProfileFeedback(userStore.id)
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

function loadGraph() {
  loading.value = true
  getExpertGraph()
    .then(res => {
      graph.value = res.data || { dimensions: [] }
    })
    .finally(() => {
      loading.value = false
    })
}

loadGraph()
loadFeedback()
</script>

<style scoped lang="scss">
.graph-header {
  margin-bottom: 16px;
  :deep(.el-card__body) {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 24px;
    padding: 28px;
    background: linear-gradient(120deg, #f3f8fc, #edf7f2);
  }
  h2 {
    margin: 6px 0 8px;
    color: #17324d;
  }
  p {
    max-width: 720px;
    margin: 0;
    color: #6e7c88;
    line-height: 1.8;
  }
  .eyebrow {
    color: #4a7c9e;
    font-size: 12px;
    letter-spacing: 2px;
  }
}
.graph-meta {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 8px;
  strong {
    color: #17324d;
    font-size: 28px;
  }
  span {
    color: #6e7c88;
  }
}
.dimension-groups {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}
.group-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
  color: #17324d;
  strong {
    font-size: 22px;
  }
}
.dimension-row {
  display: grid;
  grid-template-columns: minmax(130px, 1fr) minmax(150px, 2fr) 92px;
  align-items: center;
  gap: 12px;
  padding: 8px 0;
  small {
    color: #8a97a3;
    text-align: right;
  }
}
.dimension-label {
  display: flex;
  align-items: center;
  gap: 4px;
  color: #465665;
}
@media (max-width: 900px) {
  .dimension-groups {
    grid-template-columns: 1fr;
  }
}
.feedback-card {
  margin-top: 16px;
}
.feedback-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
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
.order-tags {
  display: flex;
  gap: 6px;
}
.order-card {
  margin-top: 12px;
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
    line-height: 1.7;
  }
  small {
    color: var(--el-text-color-secondary);
  }
}
.rating-top,
.rating-scores {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.rating-top {
  justify-content: space-between;
}
.rating-scores {
  margin-top: 8px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
