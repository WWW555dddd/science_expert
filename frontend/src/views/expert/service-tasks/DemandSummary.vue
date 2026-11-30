<template>
  <dl class="summary-grid">
    <div v-if="demand.serviceType">
      <dt>服务类型</dt>
      <dd>{{ demand.labels?.serviceType || serviceTypes[demand.serviceType] || demand.serviceType }}</dd>
    </div>
    <div v-if="demand.region">
      <dt>地区</dt>
      <dd>{{ demand.labels?.region || regions[demand.region] || demand.region }}</dd>
    </div>
    <div v-if="demand.serviceLocation">
      <dt>服务地点</dt>
      <dd v-if="demand.locations?.length"><div v-for="(place,i) in demand.locations" :key="i">
        {{ place.level === 'COUNTRY' ? '全国' : [...(place.areaPath || []),place.address].filter(Boolean).join(' / ') }}
        <small v-if="place.longitude != null">（{{ place.longitude }}, {{ place.latitude }} · {{ place.coordinateSystem }}）</small>
      </div></dd>
      <dd v-else>{{ demand.serviceLocation }}</dd>
    </div>
    <div v-if="demand.serviceScope" class="wide">
      <dt>服务范围</dt>
      <dd>{{ demand.serviceScope }}</dd>
    </div>
    <div v-if="demand.expectedStart">
      <dt>期望开始时间</dt>
      <dd>{{ dateText(demand.expectedStart) }}</dd>
    </div>
    <div v-if="demand.expectedEnd">
      <dt>期望结束时间</dt>
      <dd>{{ dateText(demand.expectedEnd) }}</dd>
    </div>
    <div v-if="demand.expertCount != null">
      <dt>预计专家人数</dt>
      <dd>{{ demand.expertCount }} 人</dd>
    </div>
    <div v-if="demand.workloads?.length">
      <dt>计划计价依据</dt>
      <dd v-for="(w,i) in demand.workloads" :key="i">
        {{ demand.labels?.[w.grade] || w.grade }} · {{ w.people }} 人
        <template v-if="w.unit === 'DAY' && Number.isInteger(w.quantity / w.people)">
          × {{ w.quantity / w.people }} 天/人，共 {{ w.quantity }} 人天
        </template>
        <template v-else> · 合计 {{ w.quantity }} {{ demand.labels?.[w.unit] || w.unit }}</template>
      </dd>
    </div>
    <div v-else-if="demand.personDays != null">
      <dt>各专家预计工作天数合计</dt>
      <dd>{{ demand.personDays }} 天</dd>
    </div>
    <div v-if="demand.deliverables" class="wide">
      <dt>预期成果</dt>
      <dd>{{ demand.deliverables }}</dd>
    </div>
    <div>
      <dt>需求提交时预计总支出</dt>
      <dd>{{ demand.requestedBudget == null ? '未填写' : money(demand.requestedBudget) }}</dd>
    </div>
    <div v-if="demand.budgetReason">
      <dt>预算依据</dt>
      <dd>{{ demand.budgetReason }}</dd>
    </div>
  </dl>
</template>
<script setup>
import {
  regions,
  serviceTypes,
  dateText,
  money
} from './preparationLabels'
defineProps({
  demand: {
    type: Object,
    required: true
  }
})
</script>
<style scoped>
.summary-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit,minmax(min(230px,100%),1fr));
  gap: 12px 24px;
  margin: 12px 0
}

.wide {
  grid-column: 1/-1
}

dt {
  color: var(--el-text-color-secondary);
  font-size: 13px
}

dd {
  margin: 4px 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  line-height: 1.5
}
</style>
