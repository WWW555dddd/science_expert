<template>
  <el-dialog v-model="visible" title="保密协议与需求材料" width="min(660px, 95vw)" append-to-body destroy-on-close>
    <section v-if="summary">
      <h3>服务保密协议</h3>
      <p>{{ summary.agreement }}</p>
      <p>协议版本 {{ summary.agreementVersion }} · 需求版本 {{ summary.demandVersion }}</p>
      <template v-if="!summary.signed">
        <label>本人手写签名</label>
        <canvas ref="pad" width="640" height="200" aria-label="手写签名区" @pointerdown="start"
          @pointermove="move" @pointerup="stop" @pointercancel="stop" />
        <el-button @click="clear">清除重写</el-button>
        <el-button type="primary" :loading="busy" :disabled="!strokes.length" @click="sign">签署协议</el-button>
      </template>
      <el-button v-else-if="!packet" type="primary" :loading="busy" @click="openMaterials">查阅当前需求及附件</el-button>
      <template v-if="packet">
        <h3>需求材料 · 第 {{ packet.version }} 版</h3>
        <dl>
          <template v-for="field in demandFields" :key="field.label">
            <dt>{{ field.label }}</dt>
            <dd>{{ field.value }}</dd>
          </template>
        </dl>
        <el-button v-for="f in packet.attachments" :key="f.fileId" @click="download(f)">{{ f.fileName }}</el-button>
        <p v-if="!packet.attachments.length">此版本无附件</p>
        <el-button v-if="canAccept" :loading="busy" type="primary" @click="$emit('accept')">{{ kind==='EXTERNAL' ? '确认已生效安排' : '确认并接受邀请' }}</el-button>
      </template>
    </section>
  </el-dialog>
</template>
<script setup>
import { computed, ref, watch } from 'vue'
import request from '@/utils/request'
import { saveAs } from 'file-saver'
import { ElMessage } from 'element-plus'
import { dateText, regions, serviceTypes } from './preparationLabels'

const props=defineProps({ invitation: Object, canAccept: Boolean })
const emit=defineEmits(['close','accept'])
const visible=computed({get:()=>!!props.invitation,set:v=>{if(!v)emit('close')}})
const kind=computed(()=>props.invitation?.external?'EXTERNAL':props.invitation?.replacement?'REPLACEMENT':'INITIAL')
const base=computed(()=>'/expert/service/invitation-consent/'+kind.value+'/'+encodeURIComponent(props.invitation?.invitation_id))
const summary=ref(null), packet=ref(null), busy=ref(false), pad=ref(null),strokes=ref([])
const demandFields = computed(() => {
  const demand = packet.value?.demand
  if (!demand) return []
  const names = demand.labels || {}
  const locations = (demand.locations || []).map(site => {
    const address = [...(site.areaPath || []), site.address].filter(Boolean).join(' · ') || '全国'
    return site.longitude == null ? address : address + '（经度 ' + site.longitude + '，纬度 ' + site.latitude + '）'
  })
  const workloads = (demand.workloads || []).map(w =>
    (names[w.grade] || w.grade) + ' · ' + w.people + ' 人 · 共 ' + w.quantity + ' ' + (names[w.unit] || w.unit))
  return [
    ['服务类型', names.serviceType || serviceTypes[demand.serviceType] || demand.serviceType],
    ['服务内容', demand.serviceScope],
    ['服务地点', demand.serviceLocation],
    ['工作地点明细', locations.join('\n')],
    ['费用地区', names.region || regions[demand.region] || demand.region],
    ['计划开始', demand.expectedStart && dateText(demand.expectedStart)],
    ['计划结束', demand.expectedEnd && dateText(demand.expectedEnd)],
    ['预计专家人数', demand.expertCount],
    ['预计工作人天', demand.personDays],
    ['预计专家工作量', workloads.join('\n')],
    ['成果要求', demand.deliverables]
  ].filter(([, value]) => value != null && value !== '').map(([label, value]) => ({ label, value }))
})
let pointer=null
watch(()=>props.invitation,async i=>{
  summary.value=null
  packet.value=null
  strokes.value=[]
  pointer=null
  if(i) {
    const r=await request({url:base.value})
    if(i===props.invitation) summary.value=r.data
  }
})
function position(e) {
  const r=pad.value.getBoundingClientRect()
  return {x:Math.max(0,Math.min(639,Math.round((e.clientX-r.left)*640/r.width))),
    y:Math.max(0,Math.min(199,Math.round((e.clientY-r.top)*200/r.height)))}
}
function start(e) {
  if(pointer!==null || busy.value) return
  pointer=e.pointerId
  pad.value.setPointerCapture(pointer)
  strokes.value.push([position(e)])
}
function move(e) {
  if(e.pointerId!==pointer) return
  const line=strokes.value.at(-1), old=line.at(-1), p=position(e)
  if(old.x===p.x && old.y===p.y) return
  line.push(p)
  const ctx=pad.value.getContext('2d')
  ctx.beginPath()
  ctx.lineWidth=2.5
  ctx.moveTo(old.x,old.y)
  ctx.lineTo(p.x,p.y)
  ctx.stroke()
}
function stop(e) { if(e.pointerId===pointer) {move(e); pointer=null} }
function clear() { pad.value?.getContext('2d').clearRect(0,0,640,200); strokes.value=[] }
async function sign() {
  const i=props.invitation
  busy.value=true
  try {
    await request({url:base.value+'/sign',method:'post',data:{evidenceKey:summary.value.evidenceKey,strokes:strokes.value}})
    if(i===props.invitation) summary.value.signed=true
  } finally {busy.value=false}
}
async function openMaterials() {
  const i=props.invitation
  busy.value=true
  try {
    const r=await request({url:base.value+'/open',method:'post',headers:{repeatSubmit:false}})
    if(i===props.invitation) packet.value=r.data
  } finally {busy.value=false}
}
async function download(f) {
  const data=await request({url:base.value+'/attachments/'+encodeURIComponent(f.fileId),responseType:'blob'})
  if(data.type.includes('json')) return ElMessage.error(JSON.parse(await data.text()).msg)
  saveAs(data,f.fileName)
}
</script>
<style scoped>
canvas { display:block; width:100%; height:auto; touch-action:none; background:#fff; border:1px solid #9da5b1; margin:.5rem 0 1rem }
dl {display:grid;grid-template-columns:auto 1fr;gap:.4rem 1rem} dd { margin:0;white-space:pre-wrap;overflow-wrap:anywhere }
</style>
