<template>
  <section class="invitation-panel" v-loading="loading">
    <div class="section-heading">
      <h3>我的邀请</h3>
      <el-button @click="load">刷新</el-button>
    </div>
    <el-alert v-if="error" title="邀请加载失败，请重试" type="error" :closable="false" />
    <el-empty v-else-if="!items.length" description="暂无服务邀请" />
    <article
      v-for="i in items"
      :key="i.invitation_id"
      :data-invitation-id="i.invitation_id"
      class="invitation-card"
    >
      <header>
        <strong>{{ i.source_ref }}</strong>
        <el-tag :type="!i.cancelled_at && i.reply_status==='ACCEPTED'?'success':'info'">{{ state(i) }}</el-tag>
      </header>
      <p v-if="i.replacement"><strong>接续邀请</strong> · {{ i.service.responsibility==='LEAD_EXPERT'?'牵头专家':'协作专家' }}</p>
      <p v-else>{{ i.service.serviceType==='SURVEY'?'现场查勘':'咨询服务' }} · {{ i.service.responsibility==='LEAD_EXPERT'?'牵头专家':'协作专家' }}</p>


      <p v-if="i.replacement">涉及节点　{{ i.node_name }}</p>
      <p v-if="!i.replacement && !i.external">本人预计工作量　{{ formatExpertWorkload(i.service) }}</p>
      <p v-if="i.service.region">服务地区　{{ i.service.region === 'TRAVEL' ? '异地' : '本地' }}</p>
      <p v-if="i.replacement">答复期限　{{ date(i.expires_at) }} · 工单计划结束　{{ date(i.planned_end) }}</p>
      <p v-else>工作日期：{{ planDate(i.service.plannedStart) }} 至 {{ planDate(i.service.plannedEnd) }}</p>
      <p v-if="i.replacement && i.canReply && i.availabilityReason">当前无法接受：{{ i.availabilityReason }}</p>
      <p>经办：{{ i.businessOperatorName }} · 邀请于 {{ date(i.invited_at) }}</p>
      <p v-if="i.replied_at">回复于 {{ date(i.replied_at) }}<span v-if="i.reply_note"> · {{ i.reply_note }}</span></p>
      <p v-if="i.cancelled_at">取消说明：{{ i.cancel_note || '本次接续安排已取消' }}</p>
      <p v-if="i.replacement && i.reply_status==='ACCEPTED' && !i.cancelled_at">
        {{ i.effective_at ? '经办已确认交接，可进入工单办理本人任务。' : i.case_status==='STALE' ? '安排条件已变化，等待经办核实。' : '已记录本人接受，等待经办确认交接后即可进入工单。' }}
      </p>
      <el-alert
        v-if="i.expired && !i.cancelled_at"
        :title="i.replacement ? '邀请答复期限已过' : '服务计划已过期，待经办调整'"
        type="warning"
        :closable="false"
      />
      <footer v-if="i.canReply || (i.reply_status==='ACCEPTED' && !i.cancelled_at && (!i.replacement || ['PROPOSED','CONFIRMING','HANDED_OVER'].includes(i.case_status)))">
        <el-button :disabled="busy || (i.expired && i.reply_status==='PENDING')" type="primary" @click="selected=i">{{ i.external ? '补签并确认安排' : '查看协议与需求材料' }}</el-button>
        <el-button v-if="i.canReply && !i.external" :disabled="busy" @click="reply(i,false)">拒绝邀请</el-button>
      </footer>
      <el-button
        v-if="i.order_id && !i.cancelled_at && i.reply_status==='ACCEPTED' && (!i.replacement || i.effective_at)"
        type="primary"
        plain
        @click="$emit('open-order',i.order_id)"
      >查看本人任务</el-button>
    </article>
    <InvitationConsent :invitation="selected" :can-accept="!!selected && (selected.canAccept || (selected.reply_status==='ACCEPTED' && !selected.effective_at && (selected.replacement || !selected.order_id)))" @close="selected=null" @accept="reply(selected,true)" />
  </section>
</template>
<script setup>
import InvitationConsent from './InvitationConsent.vue'
import request from '@/utils/request'
import {
  nextTick,
  onActivated,
  onDeactivated,
  onMounted,
  onUnmounted,
  ref,
  watch
} from 'vue'
import {
  ElMessage,
  ElMessageBox
} from 'element-plus'
import {
  invitations,
  replyInvitation
} from '@/api/expert/servicePreparation'
import {
  replacementInvitations,
  replyReplacement
} from '@/api/expert/serviceCoordination'
import {
  pauseBackgroundSync,
  sameSnapshot
} from './backgroundSync'
import { formatExpertWorkload } from './preparationLabels'
const props = defineProps({
  invitationId: String
})
defineEmits(['open-order'])
const selected=ref(null)
const items = ref([]),
  loading = ref(false),
  busy = ref(false),
  error = ref(false)
let focusedInvitation

async function focusRequested() {
  if (!props.invitationId || props.invitationId === focusedInvitation) return
  await nextTick()
  const card = document.querySelector('[data-invitation-id="' + CSS.escape(props.invitationId) + '"]')
  if (card) {
    focusedInvitation = props.invitationId;
    card.scrollIntoView({
      block: 'center'
    })
  }
}

const date = value => String(value || '').replace('T', ' ').slice(0, 19)
const planDate = value => String(value || '').slice(0, 10)

function state(i) {
  if (i.cancelled_at) return '已取消'
  if (i.replacement && i.reply_status === 'ACCEPTED') {
    if (i.effective_at) return '已交接'
    return i.case_status === 'STALE' ? '待重新安排' : '已接受 · 待确认交接'
  }
  if (i.expired && i.reply_status === 'PENDING') return i.replacement ? '邀请已过期' : '服务计划已过期'
  return {
    PENDING: '待本人回复',
    ACCEPTED: '已接受',
    DECLINED: '已拒绝',
    EXPIRED: '答复超时',
    CANCELLED: '已取消'
  } [i.reply_status]
}

let timer, sequence = 0,
  pending = false,
  active = true

function replacementCard(row) {
  return {
    ...row,
    replacement: true,
    source_ref: row.work_order_no,
    businessOperatorName: row.business_operator_name,
    service: {
      serviceType: row.service_type,
      serviceScope: row.service_scope,
      serviceLocation: row.service_location,
      responsibility: row.responsibility
    }
  }
}

async function load(quiet = false) {
  const silent = quiet === true
  if (!active || document.hidden || busy.value || (silent && (pending || pauseBackgroundSync()))) return
  const current = ++sequence
  pending = true
  loading.value = !silent
  try {
    const [initial, replacement, external] = await Promise.all([invitations(), replacementInvitations(), request({url:'/expert/service/invitation-consent/external'})])
    if (current === sequence && (!silent || !pauseBackgroundSync())) {
      const next = [...initial.data, ...replacement.data.map(replacementCard), ...external.data.map(i=>({...i,external:true,canAccept:true,canReply:true,reply_status:'PENDING',businessOperatorName:'外部安排',service:{responsibility:i.responsibility,serviceType:i.service_type,plannedStart:i.planned_start,plannedEnd:i.planned_end}}))].sort((a, b) => date(b
        .invited_at).localeCompare(date(a.invited_at)))
      if (!silent || !sameSnapshot(items.value, next)) items.value = next
      error.value = false
      await focusRequested()
    }
  } catch {
    if (current === sequence && !silent) error.value = true
  } finally {
    if (current === sequence) {
      loading.value = false;
      pending = false
    }
  }
}

async function reply(i, accepted) {
  if (busy.value) return
  let note = ''
  if (!accepted) {
    try {
      note = (await ElMessageBox.prompt('请说明无法接受的原因', '拒绝邀请', {
        inputValidator: v => !!v?.trim() || '请填写原因'
      })).value
    } catch {
      return
    }
  }
  busy.value = true
  try {
    if (i.external) await request({url:'/expert/service/invitation-consent/EXTERNAL/'+i.invitation_id+'/confirm',method:'post'})
    else if (i.replacement) await replyReplacement(i.order_id, i.invitation_id, {
      accepted,
      note
    })
    else await replyInvitation(i.preparation_id, i.invitation_id, {
      version: i.invitation_version,
      accepted,
      note
    })
    selected.value=null
    ElMessage.success(accepted ? '已接受邀请' : '已记录拒绝原因');
    window.dispatchEvent(new Event('service-todos-changed'))
  } finally {
    busy.value = false;
    await load()
  }
}

watch(() => props.invitationId, () => {
  focusedInvitation = null;
  load()
})
const poll = () => load(true)
onDeactivated(() => {
  active = false
})
onActivated(() => {
  if (!active) {
    active = true;
    poll()
  }
})
onMounted(() => {
  load();
  timer = setInterval(poll, 10000);
  window.addEventListener('focus', poll)
})
onUnmounted(() => {
  sequence++;
  clearInterval(timer);
  window.removeEventListener('focus', poll)
})
</script>
<style scoped>
.invitation-panel {
  padding: 16px 0
}

.section-heading,.invitation-card header {
  display: flex;
  align-items: center;
  gap: 12px;
  justify-content: space-between
}

.invitation-card {
  padding: 18px;
  margin-bottom: 14px;
  border: 1px solid var(--el-border-color);
  border-radius: 10px;
  background: var(--el-bg-color)
}

.invitation-card p {
  line-height: 1.7;
  overflow-wrap: anywhere;
  color: var(--el-text-color-regular)
}

.invitation-card footer {
  display: flex;
  gap: 8px;
  flex-wrap: wrap
}
</style>
