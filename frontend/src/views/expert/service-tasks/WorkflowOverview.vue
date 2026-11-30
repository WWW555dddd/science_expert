<template>
  <section class="workflow-overview" v-loading="loading" aria-label="工单流程概览">
    <el-alert v-if="error" title="流程进度加载失败" type="error" :closable="false">
      <el-button link @click="emit('retry')">重新加载</el-button>
    </el-alert>
    <template v-if="flow">
      <div class="workflow-focus">
        <div class="focus-icon">
          <el-icon :size="24">
            <Guide />
          </el-icon>
        </div>
        <div>
          <span class="eyebrow">当前办理</span>
          <h3>{{ myActionCount ? `有 ${myActionCount} 项待你办理` : '查看当前事项与办理人' }}</h3>
          <p v-if="!flow.termination && !flow.settlementOnly">选择阶段查看详情。报告通过后，结果确认、适用评价和费用结算分别办理。</p>
        </div>
        <el-tag v-if="flow.settlementOnly" effect="plain">本人结算</el-tag>
        <el-tag v-else-if="flow.termination" type="info" effect="plain">已终止服务</el-tag>
      </div>
      <div class="current-actions">
        <article
          v-for="action in flow.currentActions || []"
          :key="action.key"
          class="current-action"
          :class="{ mine: action.actionable }"
        >
          <div>
            <strong>{{ action.title }}</strong>
            <p>{{ action.description }}</p>
            <p class="action-owner">办理人：{{ action.owners?.length ? action.owners.map(p => `${p.role} ${p.name}`).join('、') : '当前等待系统或外部结果' }}</p>
            <time v-if="action.dueTime">期限：{{ time(action.dueTime) }}</time>
          </div>
          <el-button
            v-if="action.actionable && hasSection(action.section)"
            type="primary"
            @click="emit('navigate', action)"
          >{{ action.button }}</el-button>
          <el-tag v-else type="info">{{ action.owners?.length ? '等待对应人员办理' : '等待结果' }}</el-tag>
        </article>
        <el-empty v-if="!flow.currentActions?.length" description="当前没有待办理事项，可查看各阶段状态" :image-size="45" />
      </div>
      <ExpertNodePlan :task="task" :experts="experts" :active-key="expanded" :plan-stage="facts.plan?.status" @plan="p => emit('plan',p)"
        @changed="emit('changed')" @execute="emit('navigate','execution')" v-slot="{ plan, choices, busy, saveDraft, confirmPlan }">
        <header class="flow-toolbar">
          <h3>工单阶段</h3>
          <div v-if="plan?.canPlan && !flow.settlementOnly" class="plan-actions">
            <el-button v-if="plan.status === 'PENDING'" :disabled="busy" @click="saveDraft">保存草稿</el-button>
            <el-button type="primary" :disabled="busy || plan.status !== 'PENDING'" @click="confirmPlan">
              {{ plan.status === 'CONFIRMED' ? '计划已确认' : '确认整个计划' }}
            </el-button>
          </div>
          <ul class="flow-legend" aria-label="流程图图例">
            <li v-for="status in legendStates" :key="status" :data-status="status">
              <i class="status-mark" aria-hidden="true"></i>{{ status === 'WAITING' ? '待办理' : statusLabel(status) }}
            </li>
          </ul>
          <div class="pan-controls">
            <el-button aria-label="向左查看流程" @click="pan(-1)">←</el-button>
            <el-button aria-label="向右查看流程" @click="pan(1)">→</el-button>
          </div>
        </header>
        <div ref="viewport" class="flow-viewport" tabindex="0" aria-label="工单流程，可左右滚动"
          @keydown.left.self.prevent="pan(-1)" @keydown.right.self.prevent="pan(1)"
          @pointerdown="beginPan" @pointermove="movePan" @pointerup="endPan" @pointercancel="endPan" @click.capture="suppressDrag">
          <div class="flow-track">
            <svg v-if="budgetLinks.length" class="budget-links" aria-label="服务执行可申请调额，费用结算使用生效预算">
              <defs><marker :id="'budget-arrow-'+task.orderId" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="6" markerHeight="6" orient="auto"><path d="M0,0 L8,4 L0,8 Z" /></marker></defs>
              <path v-for="path in budgetLinks" :key="path" :d="path" :marker-end="'url(#budget-arrow-'+task.orderId+')'" />
            </svg>
            <div v-for="column in columns(plan,choices)" :key="column.key" class="flow-column"
                :class="{'fork':column.key==='outcomes', 'budget-column':column.key==='intake', 'optional-column':column.cards[0].optional}">
              <button v-for="stage in column.cards" :key="stage.key" :data-stage="stage.key"
                class="workflow-stage" :data-status="stage.status" :class="{'is-selected':expanded===stage.key,'side-budget':stage.key==='budget'}"
                type="button" :disabled="!stage.actionable" :aria-expanded="expanded===stage.key" @click="select(stage.key)">
                <span class="stage-status"><i class="status-mark" aria-hidden="true"></i>{{ statusLabel(stage.status) }}</span>
                <strong>{{ stage.title }}</strong>
                <span class="stage-owner">{{ stage.nextActor }}</span>
                <small v-if="stage.issue">异常或交接待处理</small>
              </button>
            </div>
          </div>
        </div>
        <section v-if="detail" class="stage-detail">
          <h4>{{ detail.title }}</h4>
          <p>{{ detail.description }}</p>
          <ul v-if="expanded==='intake' && flow.intakeMilestones?.length">
            <li v-for="(event, index) in flow.intakeMilestones" :key="index">{{ time(event.happened) }} · {{ event.label }}</li>
          </ul>
          <p v-if="expanded==='intake'">建单时间：{{ time(task.createTime) }}</p>
          <el-button v-if="expanded==='execution' && facts.budget?.actionable" link type="primary" @click="select('budget')">查看服务预算与调额</el-button>
          <p v-if="expanded==='expense'">按生效预算申报费用 → 财务初审 → 高级财务复审 → 外部回单与对账</p>
          <p v-if="expanded==='report'">{{ experts.length > 1 ? '各在任专家提交本人分项 → 牵头专家选定每人版本并汇总 → 正式送审与专业复核' : '专家准备正式报告 → 送审与专业复核' }}</p>
          <ul v-if="expanded==='archive' && flow.archiveBlockers?.length"><li v-for="b in flow.archiveBlockers" :key="b">{{ b }}</li></ul>
          <el-button v-if="expanded==='intake' && task.preparationId && canViewPreparation" link type="primary" @click="emit('navigate','preparation')">查看原始需求、预算批复与邀请签约</el-button>
          <el-button v-if="expanded!=='intake'" link type="primary" @click="open(detail)">进入{{ detail.title }}</el-button>
        </section>
        <div v-if="nodeIssues(expanded).length" class="stage-detail">
          <p v-for="i in nodeIssues(expanded)" :key="i.issueId">{{ issueKind(i.kind) }} · {{ issueStatus(i.status) }} · {{ i.reason }}</p>
          <el-button v-if="hasSection('coordination')" link @click="emit('navigate','coordination')">查看异常与交接</el-button>
        </div>
      </ExpertNodePlan>
      <section v-if="flow.issues?.length" class="issue-overview">
        <div class="workflow-heading">
          <h3><el-icon>
              <Warning />
            </el-icon> 异常与协调</h3>
          <el-button
            v-if="hasSection('coordination')"
            link
            type="primary"
            @click="emit('navigate', 'coordination')"
          >查看办理记录 <el-icon>
              <ArrowRight />
            </el-icon></el-button>
        </div>
        <div v-for="item in flow.issues" :key="item.issueId" class="issue-track">
          <div class="issue-track-title">
            <strong>{{ issueKind(item.kind) }}</strong>
            <span>{{ item.applicantName || '责任专家' }}</span>
            <el-tag size="small" :type="issueClosed(item.status) ? 'success' : 'warning'">{{ issueStatus(item.status) }}</el-tag>
          </div>
          <p>{{ item.reason }}</p>
          <ol class="exception-steps">
            <li
              v-for="(step, index) in exceptionSteps(item)"
              :key="step"
              :class="{ done: index < issueStep(item), current: index === issueStep(item) }"
            ><span>{{ index < issueStep(item) ? '✓' : index + 1 }}</span>{{ step }}</li>
          </ol>
        </div>
      </section>
      <WorkflowHistory
        v-if="hasSection('history')"
        :records="flow.timeline"
        @all="emit('navigate', 'history')"
      />
    </template>
  </section>
</template>

<script setup>
import {
  computed,
  ref,
  watch,
  nextTick,
  onBeforeUnmount
} from 'vue'
import {
  ArrowRight,
  Guide,
  Warning
} from '@element-plus/icons-vue'
import {
  issueKind,
  issueStatus,
  issueClosed,
  issueStep,
  exceptionSteps
} from './workflowLabels'
import ExpertNodePlan from './ExpertNodePlan.vue'
import WorkflowHistory from './WorkflowHistory.vue'
const props = defineProps({
  task: Object,
  experts: Array,
  canViewPreparation: Boolean,
  flow: Object,
  loading: Boolean,
  error: Boolean
})
const emit = defineEmits(['navigate', 'retry', 'plan', 'changed'])
const myActionCount = computed(() => (props.flow?.currentActions || []).filter(a => a.actionable).length)
const hasSection = section => props.task.visibleSections?.includes(section)
const expanded = ref(''),
  viewport = ref(null)
const facts = computed(() => Object.fromEntries((props.flow?.stages || []).map(s => [s.key, s])))
const detail = computed(() => expanded.value !== 'plan' && facts.value[expanded.value]?.actionable ? facts
  .value[expanded.value] : null)
const catalog = {
  intake: ['接收安排／建立工单', '业务经办'],
  plan: ['专家确定节点计划', '牵头或唯一专家'],
  confirmation: ['专家启动', '参与专家'],
  execution: ['服务执行', '责任专家'],
  report: ['服务报告', '专家与报告审核人员'],
  result: ['服务结果确认', '需求方'],
  evaluation: ['服务评价', '适用评价人员'],
  expense: ['费用结算与对账', '专家与财务'],
  coordination: ['终止与交接', '业务经办'],
  archive: ['工单归档', '业务经办'],
  budget: ['服务预算', '业务经办与财务']
}

function stage(key) {
  return facts.value[key] || {
    key,
    title: catalog[key][0],
    nextActor: catalog[key][1],
    status: 'RESTRICTED',
    actionable: false
  }
}

function nodeIssues(key) {
  if (!key.startsWith('node:')) return []
  const code = key.slice(5)
  return (props.flow?.issues || []).filter(i => i.nodeCode === code || i.nodeCodes?.includes(code))
}

function columns(plan, choices) {
  const group = (key, ...cards) => ({
    key,
    cards
  })
  if (props.flow.settlementOnly) return ['expense', 'evaluation'].filter(k => facts.value[k]).map(k => group(k,
    stage(k)))
  const out = [group('intake', stage('intake'), stage('budget')), group('plan', stage('plan')), group(
    'confirmation', stage('confirmation')), group('execution', stage('execution'))]
  const source = plan ? choices : props.flow.templates || []
  for (const n of source) {
    const editingPlan = expanded.value === 'plan' || expanded.value.startsWith('node:')
    if (plan?.status === 'CONFIRMED' && !n.selected && (!plan.canPlan || !editingPlan || n.cancelled)) continue
    const key = 'node:' + n.code
    const row = props.task.nodes?.find(x => x.nodeCode === n.code)
    const permitted = !!plan && (plan.canPlan || !!row || plan.fullDetails || n.responsibleUserId === props.task
      .currentUserId || n.participantUserIds?.includes(props.task.currentUserId))
    const status = !permitted ? 'RESTRICTED' : row ? ({
        PENDING: 'WAITING',
        IN_PROGRESS: 'ACTIVE',
        COMPLETED: 'DONE'
      } [row.nodeStatus] || 'WAITING') :
      n.required ? 'REQUIRED' : n.selected ? 'CHOSEN' : 'OPTIONAL'
    out.push(group(key, {
      key,
      title: n.name,
      nextActor: permitted && row ? props.experts.find(e => e.userId === row.responsibleUserId)
        ?.displayName || '责任专家' : '责任专家',
      status: permitted && row?.paused ? 'PAUSED' : status,
      actionable: permitted,
      optional: status === 'OPTIONAL',
      issue: permitted && (row?.confirmationPending || nodeIssues(key).some(i => !issueClosed(i.status)))
    }))
  }
  if (!props.flow.termination) out.push(group('report', stage('report')), group('outcomes', stage('result'),
    stage('evaluation'), stage('expense')))
  else out.push(group('coordination', stage('coordination')), group('expense', stage('expense')))
  out.push(group('archive', stage('archive')))
  return out
}

function select(key) {
  expanded.value = expanded.value === key ? '' : key
}

function open(stage) {
  if (stage.actionable && hasSection(stage.section)) emit('navigate', {
    section: stage.section,
    progressKey: stage.key
  })
}

function pan(direction) {
  viewport.value?.scrollBy({
    left: direction * viewport.value.clientWidth * .75,
    behavior: 'smooth'
  })
}
let drag = null,
  suppress = false

function beginPan(e) {
  if (e.pointerType !== 'mouse' || e.button !== 0) return
  drag = {
    x: e.clientX,
    left: viewport.value.scrollLeft,
    moved: false
  };
  suppress = false
}

function movePan(e) {
  if (!drag || !(e.buttons & 1)) {
    drag = null;
    return
  }
  const dx = e.clientX - drag.x
  if (!drag.moved && Math.abs(dx) < 6) return
  if (!drag.moved) viewport.value.setPointerCapture(e.pointerId)
  drag.moved = true;
  viewport.value.scrollLeft = drag.left - dx
}

function endPan(e) {
  suppress = !!drag?.moved;
  drag = null
  if (viewport.value?.hasPointerCapture(e.pointerId)) viewport.value.releasePointerCapture(e.pointerId)
}

function suppressDrag(e) {
  if (suppress) {
    e.preventDefault();
    e.stopPropagation();
    suppress = false
  }
}
const budgetLinks = ref([])
let trackObserver
watch(viewport, view => {
  trackObserver?.disconnect()
  budgetLinks.value = []
  if (!view) return
  const track = view.querySelector('.flow-track')
  const box = key => track.querySelector('[data-stage="' + key + '"]')?.getBoundingClientRect()
  trackObserver = new ResizeObserver(() => {
    const base = track.getBoundingClientRect()
    const budget = box('budget'),
      execution = box('execution'),
      expense = box('expense')
    if (!budget || !execution || !expense || !base.width) {
      budgetLinks.value = []
      return
    }
    const middle = rect => rect.left + rect.width / 2 - base.left
    const bottom = rect => rect.bottom - base.top
    const branchY = Math.max(bottom(budget), bottom(expense)) + 12
    budgetLinks.value = [
      `M ${middle(execution)} ${bottom(execution)} V ${bottom(budget) - 12} H ${budget.right - base.left + 2}`,
      `M ${middle(budget)} ${bottom(budget)} V ${branchY} H ${middle(expense)} V ${bottom(expense) + 2}`
    ]
  })
  trackObserver.observe(track)
}, {
  flush: 'post'
})
onBeforeUnmount(() => trackObserver?.disconnect())

let positioned = ''
watch(() => [props.task.orderId, props.flow, viewport.value], async () => {
  if (!props.flow || !viewport.value || positioned === props.task.orderId) return
  await nextTick()
  const view = viewport.value
  if (!view || view.clientWidth === 0) return
  positioned = props.task.orderId
  const action = props.flow.currentActions?.find(a => a.actionable)
  const key = action?.stage === 'NODE_PLAN' ? 'plan' : action?.stage === 'START' ? 'confirmation' : action
    ?.stage === 'PROGRESS' ? 'node:' + action.recordId : ['report', 'coordination'].includes(action
      ?.section) ? action.section : action?.section === 'finance' ? (action.stage?.includes('BUDGET') ?
      'budget' : 'expense') : action?.section === 'feedback' ? (action.stage?.startsWith('RESULT') ?
      'result' : 'evaluation') : null
  const target = (key && Array.from(view.querySelectorAll('[data-stage]')).find(el => el.dataset.stage ===
    key)) || view.querySelector('[data-status="ACTIVE"]')
  if (target) view.scrollLeft += target.getBoundingClientRect().left - view.getBoundingClientRect().left -
    16
}, {
  flush: 'post',
  immediate: true
})

function showPlan() {
  expanded.value = 'plan';
  nextTick(() => viewport.value?.querySelector('[data-stage="plan"]')?.focus())
}
defineExpose({
  showPlan
})
const legendStates = computed(() => {
  const states = ['DONE', 'ACTIVE', 'WAITING', 'ATTENTION']
  if (props.flow.termination) states.push('TERMINATED')
  if (!props.flow.settlementOnly) states.push('REQUIRED', 'OPTIONAL', 'CHOSEN')
  return states
})
const statusLabel = status => ({
  WAITING: '等待前置事项',
  ACTIVE: '办理中',
  DONE: '已完成',
  ATTENTION: '需关注',
  PAUSED: '已暂停',
  TERMINATED: '已终止',
  RESTRICTED: '由对应岗位办理',
  REQUIRED: '必选',
  OPTIONAL: '可选 · 未选用',
  CHOSEN: '已选用',
  SKIPPED: '不适用'
})[status] || status
const time = value => value ? String(value).replace('T', ' ').slice(0, 16) : '历史记录未提供时间'
</script>

<style scoped>
.workflow-overview {
  padding: 4px 0 16px;
  color: var(--el-text-color-primary);
}

.current-actions {
  display: grid;
  gap: 10px;
  margin: 14px 0 22px;
}

.current-action {
  display: flex;
  gap: 18px;
  align-items: center;
  justify-content: space-between;
  padding: 16px;
  border: 1px solid var(--el-border-color);
  border-radius: 9px;
  background: var(--el-bg-color);
}

.current-action.mine {
  border-left: 4px solid var(--el-color-primary);
}

.current-action strong {
  font-size: 15px;
}

.current-action p {
  font-size: 13px;
  margin: 6px 0;
  line-height: 1.6;
  color: var(--el-text-color-regular);
}

.current-action time {
  font-size: 12px;
  color: var(--el-text-color-regular);
}

.current-action>div {
  min-width: 0;
  overflow-wrap: anywhere;
}

.current-action>.el-button,
.current-action>.el-tag {
  flex-shrink: 0;
}

.workflow-focus {
  color: var(--el-text-color-primary);
}

html.dark .workflow-focus {
  background: #172436;
}

html.dark .issue-overview {
  background: #2b2518;
}

@media(max-width:760px) {
  .current-action {
    align-items: flex-start;
    flex-direction: column;
    gap: 8px;
  }
}

.workflow-focus {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 22px 24px;
  background: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-8);
  border-radius: 12px;
}

.focus-icon {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 46px;
  height: 46px;
  border-radius: 12px;
  background: var(--el-bg-color);
  color: var(--el-color-primary);
}

.eyebrow {
  color: var(--el-color-primary);
  font-size: 12px;
  font-weight: 600;
}

.workflow-focus h3 {
  margin: 5px 0;
  font-size: 18px;
  line-height: 1.5;
}

.workflow-focus p {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.workflow-focus>.el-tag {
  margin-left: auto;
  flex-shrink: 0;
}

.workflow-heading {
  display: flex;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
  margin: 26px 0 16px;
}

.workflow-heading h3 {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 16px;
  margin: 0;
}

.flow-toolbar {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px 16px;
  margin: 26px 0 12px;
}

.flow-toolbar h3 {
  margin: 0;
  font-size: 16px;
}

.plan-actions,
.pan-controls {
  display: flex;
  gap: 8px;
  justify-self: end;
}

.flow-toolbar .el-button + .el-button {
  margin-left: 0;
}

.flow-legend {
  grid-column: 1;
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  padding: 0;
  margin: 0;
  list-style: none;
  font-size: 12px;
  color: var(--el-text-color-regular);
}

.flow-legend li,
.stage-status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

[data-status] { --state-accent: var(--el-color-info); }
[data-status="DONE"] { --state-accent: var(--el-color-success); }
[data-status="ACTIVE"] { --state-accent: var(--el-color-primary); }
[data-status="ATTENTION"],
[data-status="PAUSED"] { --state-accent: var(--el-color-warning); }
[data-status="TERMINATED"] { --state-accent: var(--el-color-danger); }
[data-status="REQUIRED"] { --state-accent: #8261cb; }
[data-status="OPTIONAL"] { --state-accent: #a05a91; }
[data-status="CHOSEN"] { --state-accent: #168c90; }

.status-mark {
  box-sizing: border-box;
  width: 10px;
  height: 10px;
  flex: 0 0 auto;
  border-radius: 50%;
  background: var(--state-accent);
}

[data-status="REQUIRED"] .status-mark,
[data-status="OPTIONAL"] .status-mark,
[data-status="CHOSEN"] .status-mark {
  border-radius: 2px;
}

[data-status="OPTIONAL"] .status-mark {
  border: 1.5px dashed var(--state-accent);
  background: transparent;
}

.flow-viewport {
  overflow-x: auto;
  padding: 8px 2px 16px;
  scrollbar-width: auto;
  overscroll-behavior-x: contain;
  cursor: grab
}

.flow-viewport:active {
  cursor: grabbing
}

.flow-track {
  display: flex;
  align-items: center;
  width: max-content;
  min-height: 160px;
  padding: 4px 12px;
  user-select: none
}

.flow-column {
  position: relative;
  display: grid;
  gap: 6px;
  align-content: center;
  width: 164px;
  margin-right: 28px
}

.flow-column:last-child {
  margin-right: 0
}

.flow-column:not(:last-child)::after {
  content: '→';
  position: absolute;
  left: 100%;
  width: 28px;
  text-align: center;
  top: 50%;
  transform: translateY(-50%);
  color: var(--el-text-color-secondary)
}

.workflow-stage {
  display: grid;
  gap: 6px;
  min-height: 92px;
  width: 100%;
  padding: 12px;
  text-align: left;
  font: inherit;
  color: var(--el-text-color-regular);
  border: 1px solid color-mix(in srgb, var(--state-accent) 55%, var(--el-border-color));
  border-top: 3px solid var(--state-accent);
  border-radius: 8px;
  background: color-mix(in srgb, var(--state-accent) 10%, var(--el-bg-color))
}

.workflow-stage strong {
  font-size: 15px
}

.stage-status,
.stage-owner {
  font-size: 12px
}

.workflow-stage:disabled {
  color: var(--el-text-color-secondary)
}

.workflow-stage small {
  color: var(--el-color-warning-dark-2)
}

.workflow-stage:not(:disabled) {
  cursor: pointer
}

.workflow-stage.is-selected,
.workflow-stage:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 1px
}

.budget-column {
  align-self: center
}

.budget-column .side-budget {
  position: absolute;
  top: calc(100% + 12px);
  min-height: 0;
  border-style: dashed
}

.budget-column .side-budget::before {
  content: '';
  position: absolute;
  bottom: 100%;
  left: 20px;
  height: 12px;
  border-left: 1px dashed var(--el-border-color-darker)
}

.flow-track {
  position: relative;
  min-height: 340px;
  padding-bottom: 28px
}

.budget-links {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
  overflow: visible
}

.budget-links>path {
  fill: none;
  stroke: var(--el-border-color-darker);
  stroke-dasharray: 5 4
}

.budget-links marker path {
  fill: var(--el-text-color-secondary)
}

.optional-column .workflow-stage {
  border-style: dashed
}

.optional-column::before {
  content: '';
  position: absolute;
  left: -14px;
  right: -14px;
  top: -12px;
  bottom: 50%;
  border: 1px dashed var(--el-border-color-darker);
  border-bottom: 0;
  pointer-events: none
}

.fork::before {
  content: '';
  position: absolute;
  inset: 15% -9px;
  border-inline: 1px solid var(--el-border-color-darker);
  pointer-events: none
}

.fork .workflow-stage {
  position: relative
}

.fork .workflow-stage::before,
.fork .workflow-stage::after {
  content: '';
  position: absolute;
  top: 50%;
  width: 8px;
  border-top: 1px solid var(--el-border-color-darker)
}

.fork .workflow-stage::before {
  right: 100%
}

.fork .workflow-stage::after {
  left: 100%
}

.stage-detail {
  padding: 12px 16px;
  border-left: 3px solid var(--el-color-primary);
  margin: 12px 0;
  background: var(--el-fill-color-lighter)
}

.stage-detail h4 {
  margin: 0
}

.issue-overview {
  border: 1px solid var(--el-color-warning-light-7);
  border-radius: 12px;
  background: var(--el-color-warning-light-9);
  margin-top: 24px;
  padding: 0 20px 18px;
}

.issue-overview .workflow-heading {
  margin-top: 18px;
}

.issue-track+.issue-track {
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px solid var(--el-color-warning-light-7);
}

.issue-track-title {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.issue-track-title>span {
  font-size: 13px;
}

.issue-track p {
  font-size: 13px;
  color: var(--el-text-color-regular);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.exception-steps {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin: 16px 0 0;
  padding: 0;
  list-style: none;
}

.exception-steps li {
  display: flex;
  align-items: center;
  gap: 7px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.exception-steps li:not(:last-child)::after {
  content: '→';
  padding-left: 6px;
}

.exception-steps li>span {
  display: grid;
  place-items: center;
  height: 21px;
  width: 21px;
  border-radius: 50%;
  border: 1px solid currentColor;
}

.exception-steps .done {
  color: var(--el-color-success);
}

.exception-steps .current {
  color: var(--el-color-warning-dark-2);
  font-weight: 600;
}

@media(max-width: 760px) {
  .flow-toolbar {
    column-gap: 8px;
  }

  .flow-legend {
    grid-column: 1 / -1;
  }

  .pan-controls {
    grid-column: -2 / -1;
    grid-row: 1;
  }

  .plan-actions {
    flex-wrap: wrap;
    justify-content: flex-end;
  }

  .plan-actions ~ .pan-controls {
    grid-row: 3;
  }

  .workflow-focus {
    padding: 16px;
    flex-wrap: wrap;
  }

  .workflow-focus>div:nth-child(2) {
    flex: 1;
    min-width: 0;
  }

  .workflow-focus h3 {
    font-size: 16px;
  }

  .workflow-focus p {
    line-height: 1.7;
  }

  .workflow-heading {
    flex-wrap: wrap;
  }

  .workflow-stage {
    gap: 8px;
    padding: 15px;
  }

  .workflow-stage strong {
    font-size: 15px;
  }

  .issue-overview {
    padding: 0 14px 14px;
  }

  .exception-steps {
    flex-direction: column;
  }

  .exception-steps li:not(:last-child)::after {
    display: none;
  }
}
</style>
