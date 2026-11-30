<template>
  <section ref="panel" v-loading="loading" class="reports">
    <el-alert v-if="failed" type="error" :closable="false" title="报告加载失败">
      <el-button link @click="load">重试</el-button>
    </el-alert>
    <template v-else-if="history">
      <p v-if="history.authority==='EXTERNAL' && !resultOnly">本工单的报告由外部报告系统提交和复核，回传的版本和结论显示在此处。</p>
      <template v-if="!resultOnly">
        <el-alert
          v-if="latest?.status==='RETURNED' && latest.reason"
          type="warning"
          :closable="false"
          :title="'修改要求：'+latest.reason"
        />
        <p v-if="task.awaitingHandoff">经办已决定更换专家，已提交的报告版本保留供交接核对。</p>
        <p v-else-if="expert && !expert.confirmedTime && history.authority==='LOCAL'">请先在执行页确认本人任务，再提交报告。</p>
        <FilePicker
          v-if="writable && (team || history.actions.some(a=>a.key.startsWith('part:'))) "
          :order-id="task.orderId"
          purpose="REPORT_PART"
          label="上传并提交本人分项报告"
          @uploaded="changed"
        />
        <section v-if="!canReview && history.parts.length" aria-label="已提交的分项版本">
          <h4>已提交的分项报告</h4>
          <ul class="part-list">
            <li v-for="p in history.parts" :key="p.fileId">
              <div><strong>{{ p.fileName }}</strong> · 版本 {{ p.fileVersion }}<small>{{ partAuthor(p) }} · {{ formatTime(p.uploadedAt) }}</small></div>
              <el-button link type="primary" @click="download(p.fileId,p.fileName)">下载分项</el-button>
            </li>
          </ul>
        </section>
        <section v-if="!canReview && historicalParts.length">
          <h4>历史分项文件</h4>
          <el-button
            v-for="f in historicalParts"
            :key="f.fileId"
            link
            @click="download(f.fileId,f.fileName)"
          >
            {{ f.fileName }}（文件版本 {{ f.fileVersion }}）
          </el-button>
        </section>
        <el-form v-if="writable && lead" label-position="top" @submit.prevent>
          <fieldset v-if="partAuthors.length" class="part-versions">
            <legend>本次采用的分项版本</legend>
            <el-form-item v-for="author in partAuthors" :key="author.userId" :label="author.name" :required="author.required">
              <el-select v-model="selectedVersion[author.userId]" clearable
                :aria-label="author.name + '的分项版本'" :disabled="!author.versions.length"
                :placeholder="author.versions.length ? '选择采用的一个版本' : '尚未提交分项报告'">
                <el-option v-for="part in author.versions" :key="part.fileId" :value="part.fileId"
                  :label="part.fileName + '（版本 ' + part.fileVersion + '）'" />
              </el-select>
            </el-form-item>
          </fieldset>
          <p v-if="missingReports.length">尚未提交分项报告：{{ missingReports.join('、') }}。交齐后可上传总报告。</p>
          <p v-else-if="missingSelections.length">待选定分项版本：{{ missingSelections.join('、') }}</p>
          <FilePicker
            :order-id="task.orderId"
            purpose="REPORT_FINAL"
            label="上传总报告草稿"
            :disabled="missingReports.length > 0"
            @uploaded="draftUploaded"
          />
          <el-form-item label="本次送审的总报告">
            <el-select v-model="draftId" placeholder="选择本人上传的新文件">
              <el-option
                v-for="f in drafts"
                :key="f.fileId"
                :label="f.fileName+'（文件版本 '+f.fileVersion+'）'"
                :value="f.fileId"
              />
            </el-select>
          </el-form-item>
          <p v-if="!executionComplete">待完成执行：{{ unfinishedNodes.join('、') || '等待本单履约完成' }}</p>
          <el-button
            type="primary"
            :loading="busy"
            :disabled="!canSubmit"
            @click="submit"
          >提交报告复核</el-button>

        </el-form>
        <section v-if="canReview && latest">
          <h4>复核当前送审版本 {{ latest.version }}</h4>
          <el-button v-if="latest.fileId" link type="primary" @click="download(latest.fileId)">下载当前报告{{ fileName(latest.fileId) ? ' · ' + fileName(latest.fileId) : '' }}</el-button>
          <div v-if="reviewParts.length">
            <p>本版采用的分项报告</p>
            <el-button
              v-for="part in reviewParts"
              :key="part.fileId"
              link
              @click="download(part.fileId,part.fileName)"
            >{{ partLabel(part) }}</el-button>
          </div>
          <details v-if="evidence.length">
            <summary>查看过程材料（{{ evidence.length }}）</summary>
            <el-button v-for="f in evidence" :key="f.fileId" link @click="download(f.fileId,f.fileName)">{{f.fileName}}（版本 {{ f.fileVersion }}）</el-button>
          </details>
          <el-form label-position="top" @submit.prevent>
            <el-form-item label="复核意见（退回时必填）">
              <el-input v-model="reason" type="textarea" maxlength="500" show-word-limit />
            </el-form-item>
            <el-form-item v-if="returnTargets.length > 1" label="退回给">
              <el-select v-model="targetMemberId" placeholder="选择需要修改的作者">
                <el-option
                  v-for="m in returnTargets"
                  :key="m.memberId"
                  :value="m.memberId"
                  :label="memberLabel(m, members, m.expertId)+'（'+(m.responsibility==='LEAD_EXPERT'?'责任专家':'分项作者')+'）'"
                />
              </el-select>
            </el-form-item>
            <el-button type="primary" :loading="busy" @click="decide('APPROVED')">复核通过并锁定版本</el-button>
            <el-button
              :disabled="!reason.trim() || !targetMemberId"
              :loading="busy"
              @click="decide('RETURNED')"
            >退回修改</el-button>
          </el-form>
        </section>
      </template>
      <section data-report-ready aria-label="报告记录">
        <p v-if="!shownFacts.length" class="empty">{{ resultOnly || customerOnly ? '暂无可查看的正式成果。' : '暂无报告送审记录。' }}</p>
        <article v-for="row in shownFacts" :key="row.eventId || row.version" class="fact">
          <div class="fact-heading">
            <strong>报告版本 {{ row.version }}</strong>
            <el-tag
              :type="row.status==='RETURNED'?'warning':['APPROVED','ARCHIVED'].includes(row.status)?'success':'info'"
            >{{ statuses[row.status] || row.status }}</el-tag>
          </div>
          <small><template v-if="row.source">{{ row.source }} · </template>{{ row.occurredAt ? formatTime(row.occurredAt) : '历史时间待核对' }}</small>
          <p v-if="!resultOnly && !customerOnly && row.contributors.length">实际贡献者　{{ row.contributors.map(id => contributorName(id,row)).join('、') }}</p>
          <p v-if="!resultOnly && !customerOnly && row.partFileIds.length">引用分项　{{ row.partFileIds.map(partName).join('、') }}</p>
          <p v-if="!resultOnly && row.reason">意见　{{ row.reason }}</p>
          <el-button
            v-if="row.fileId && files.some(f=>f.fileId===row.fileId)"
            link
            type="primary"
            @click="download(row.fileId)"
          >下载 {{ fileName(row.fileId) }}</el-button>
          <a
            v-else-if="authorizedLink(row.artifactRef)"
            :href="row.artifactRef"
            target="_blank"
            rel="noopener noreferrer"
          >查看外部授权成果</a>
          <p v-else-if="row.artifactRef">授权成果引用　{{ row.artifactRef }}</p>
          <small v-else-if="!row.fileId">历史成果引用待核对</small>
        </article>
      </section>
    </template>
  </section>
</template>
<script setup>
import {
  pauseBackgroundSync,
  sameSnapshot
} from './backgroundSync'
import {
  computed,
  ref,
  watch
} from 'vue'
import {
  ElMessage
} from 'element-plus'
import FilePicker from './FilePicker.vue'
import {
  memberLabel
} from './workflowLabels'
import {
  getReportFacts,
  submitReport,
  reviewReport,
  downloadDocument
} from '@/api/expert/serviceTask'
const props = defineProps({
  task: Object,
  files: Array,
  target: Object,
  resultOnly: Boolean
})
const emit = defineEmits(['refresh'])
const statuses = {
  SUBMITTED: '已送审',
  RETURNED: '退回修改',
  APPROVED: '正式通过',
  ARCHIVED: '已归档'
}
const history = ref(null),
  loading = ref(false),
  failed = ref(false),
  busy = ref(false),
  panel = ref(null)
const draftId = ref(''),
  selectedVersion = ref({}),
  reason = ref(''),
  targetMemberId = ref(null)
const members = computed(() => props.task.members || [])
const experts = computed(() => members.value.filter(m => m.memberStatus === 'ACTIVE' && m.expertId && [
  'LEAD_EXPERT', 'COLLABORATOR'
].includes(m.responsibility)))
const expert = computed(() => experts.value.find(m => m.userId === props.task.currentUserId && m
  .responsibility === 'LEAD_EXPERT') || experts.value.find(m => m.userId === props.task.currentUserId))
const team = computed(() => new Set(experts.value.map(m => m.userId)).size > 1)
const lead = computed(() => expert.value && (!team.value || expert.value.responsibility === 'LEAD_EXPERT'))
const latest = computed(() => history.value?.facts[0])
const customerOnly = computed(() => props.resultOnly || (props.task.members || []).some(m => m.userId === props
  .task.currentUserId && m.memberStatus === 'ACTIVE' && m.responsibility === 'CUSTOMER') && !(props.task
  .members || []).some(m => m.userId === props.task.currentUserId && m.memberStatus === 'ACTIVE' && [
  'LEAD_EXPERT', 'COLLABORATOR', 'BUSINESS', 'REPORT_REVIEWER'
].includes(m.responsibility)))
const writable = computed(() => !props.task.awaitingHandoff && history.value?.authority === 'LOCAL' && expert
  .value?.confirmedTime && !['ARCHIVED', 'TERMINATED', 'TERMINATED_ARCHIVED'].includes(props.task
    .executionStatus) &&
  (['NOT_SUBMITTED', 'RETURNED'].includes(props.task.reportStatus) || props.task.reportStatus ===
    'APPROVED' && history.value.correctionRequested))
const unfinishedNodes = computed(() => (props.task.nodes || [])
  .filter(n => !['COMPLETED','CANCELLED'].includes(n.nodeStatus)).map(n => n.nodeName))
const executionComplete = computed(() => props.task.executionStatus === 'COMPLETED' && !unfinishedNodes.value.length)
const partAuthors = computed(() => {
  const authors = new Map(experts.value.map(m => [m.userId, {
    userId: m.userId, memberId: m.memberId, name: memberLabel(m, members.value, m.expertId),
    required: team.value, versions: []
  }]))
  for (const part of history.value?.parts || []) {
    if (!authors.has(part.userId)) {
      authors.set(part.userId, { userId: part.userId, name: partAuthor(part), required: false, versions: [] })
    }
    const author = authors.get(part.userId)
    if (!author.required || author.memberId === part.memberId) author.versions.push(part)
  }
  return [...authors.values()]
    .filter(author => author.required || author.versions.length)
    .map(author => ({ ...author, selectedId: author.versions.find(p => p.fileId === selectedVersion.value[author.userId])?.fileId }))
})
const missingReports = computed(() => partAuthors.value.filter(a => a.required && !a.versions.length).map(a => a.name))
const partIds = computed(() => partAuthors.value.map(a => a.selectedId).filter(Boolean))
const missingSelections = computed(() => partAuthors.value.filter(a => a.required && !a.selectedId).map(a => a.name))
const canReview = computed(() => history.value?.actions.some(a => a.key.startsWith('review:')))
const drafts = computed(() => props.files.filter(f => f.uploadedBy === props.task.currentUserId && f.purpose ===
  'REPORT_FINAL' && !history.value?.facts.some(r => r.fileId === f.fileId)))
const canSubmit = computed(() => writable.value && lead.value && executionComplete.value && !missingSelections.value.length
  && drafts.value.some(f => f.fileId === draftId.value) && history.value?.actions.some(a => a.key.startsWith('submit:')))
const historicalParts = computed(() => props.files.filter(f => f.purpose === 'REPORT_PART' && !history.value
  ?.parts.some(p => p.fileId === f.fileId)))
const evidence = computed(() => props.files.filter(f => f.purpose === 'PROCESS'))
const reviewParts = computed(() => history.value?.parts.filter(p => latest.value?.partFileIds?.includes(p
  .fileId)) || [])
const returnTargets = computed(() => experts.value.filter(m => m.memberId === latest.value?.authorMemberId ||
  history.value?.parts.some(p => p.memberId === m.memberId && latest.value?.partFileIds.includes(p
  .fileId)) ||
  !experts.value.some(e => e.memberId === latest.value?.authorMemberId) && m.responsibility ===
  'LEAD_EXPERT'))
const shownFacts = computed(() => props.resultOnly ? history.value?.facts.filter(f => ['APPROVED', 'ARCHIVED']
  .includes(f.status) && f.versionKey === latest.value?.versionKey).slice(0, 1) : history.value?.facts)

function authorizedLink(ref) {
  try {
    return new URL(ref).protocol === 'https:'
  } catch {
    return false
  }
}

function formatTime(value) {
  return value?.replace('T', ' ').slice(0, 19)
}

function partAuthor(part) {
  const member = members.value.find(m => m.memberId === part.memberId) ||
    members.value.find(m => m.userId === part.userId && m.expertId === part.expertId)
  return memberLabel(member, members.value, part.expertId)
}

function contributorName(id, fact) {
  const matches = members.value.filter(m => m.expertId === id)
  const cited = matches.filter(m => m.memberId === fact.authorMemberId || history.value.parts.some(
    part => part.memberId === m.memberId && fact.partFileIds.includes(part.fileId)))
  const candidates = cited.length ? cited : matches
  return new Set(candidates.map(m => m.userId)).size === 1 ? memberLabel(candidates[0], members.value, id) : id
}

function partLabel(p) {
  return partAuthor(p) + ' · ' + p.fileName + '（版本 ' + p.fileVersion + '）'
}

function partName(id) {
  const p = history.value.parts.find(p => p.fileId === id);
  return p ? partLabel(p) : '引用分项版本'
}

function fileName(id) {
  return props.files.find(f => f.fileId === id)?.fileName
}

function download(id, name) {
  return downloadDocument(props.task.orderId, id, name || fileName(id))
}

let seq = 0

async function load(quiet = false) {
  const request = ++seq
  const silent = quiet === true && !!history.value
  loading.value = !silent
  try {
    const {
      data
    } = await getReportFacts(props.task.orderId)
    if (request !== seq || (silent && pauseBackgroundSync())) return
    if (!silent || !sameSnapshot(history.value, data)) history.value = data
    failed.value = false
  } catch {
    if (request === seq && !silent) {
      failed.value = true;
      history.value = null
    }
  } finally {
    if (request === seq) loading.value = false
  }
}

defineExpose({
  poll: () => load(true)
})

async function changed() {
  await load();
  emit('refresh')
}

async function draftUploaded(file) {
  draftId.value = file.fileId;
  await changed()
}

async function submit() {
  if (busy.value || !canSubmit.value) return
  busy.value = true
  try {
    await submitReport(props.task.orderId, {
      fileId: draftId.value,
      partFileIds: partIds.value
    });
    draftId.value = '';
    selectedVersion.value = {};
    ElMessage.success('报告已送审');
    await changed()
  } finally {
    busy.value = false
  }
}

async function decide(status) {
  busy.value = true
  try {
    await reviewReport(props.task.orderId, {
      versionKey: latest.value.versionKey,
      status,
      reason: reason.value,
      targetMemberId: targetMemberId.value
    });
    reason.value = '';
    ElMessage.success(status === 'APPROVED' ? '正式报告已通过' : '已退回作者修改');
    await changed()
  } finally {
    busy.value = false
  }
}

watch([() => props.task.orderId, () => props.task.currentUserId], () => {
  history.value = null;
  draftId.value = '';
  selectedVersion.value = {};
  reason.value = '';
  targetMemberId.value = null
}, {
  immediate: true
})
watch(() => props.task, () => load(!!history.value), {
  immediate: true
})
watch(() => latest.value?.eventId, () => {
  targetMemberId.value = returnTargets.value.find(m => m.memberId === latest.value?.authorMemberId)
    ?.memberId || returnTargets.value[0]?.memberId
})
watch(() => [props.target, panel.value], () => {
  if (props.target?.stage === 'REPORT') panel.value?.scrollIntoView({
    block: 'center'
  })
}, {
  flush: 'post'
})
</script>
<style scoped>
.reports {
  display: grid;
  gap: 16px;
  min-width: 0
}

.reports :deep(.el-select) {
  max-width: 580px;
  width: 100%
}

.part-versions {
  margin: 0 0 12px;
  padding: 0;
  border: 0;
  min-width: 0;
}

.part-versions legend {
  margin-bottom: 8px;
  font-weight: 600;
}

.reports h4,.reports p {
  margin: 4px 0
}

.part-list {
  list-style: none;
  margin: 0;
  padding: 0
}

.part-list li,.fact {
  padding: 12px 0;
  border-bottom: 1px solid var(--el-border-color-lighter)
}

.part-list li,.fact-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px
}

.fact-heading {
  justify-content: flex-start
}

.fact {
  display: grid;
  gap: 5px;
  justify-items: start
}

.reports small,.empty {
  display: block;
  color: var(--el-text-color-secondary)
}

.fact,.part-list li {
  overflow-wrap: anywhere
}

@media(max-width:600px) {
  .reports :deep(.el-form-item__content) {
    min-width: 0
  }
  .reports :deep(.el-button+.el-button) {
    margin: 5px 0
  }
  .reports .fact :deep(.el-button) {
    white-space: normal;
    text-align: start
  }
}
</style>
