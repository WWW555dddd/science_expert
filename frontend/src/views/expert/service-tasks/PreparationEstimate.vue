<template>
  <div class="estimate">
    <header>
      <strong>{{ title }}　{{ money(estimate.total) }}</strong>
      <span>费用标准 {{ estimate.standardVersion }}</span>
    </header>
    <p v-if="estimate.expertCount != null">{{ serviceTypes[estimate.serviceType] || estimate.serviceType }} · {{ regions[estimate.region] }} · {{ estimate.expertCount }} 位专家，预计工作天数合计 {{ estimate.personDays }} 天</p>
    <template v-if="estimate.expertEstimates?.length">
      <table aria-label="逐人费用预估">
        <caption>各专家预计费用</caption>
        <thead>
          <tr>
            <th>专家</th>
            <th>预计工作量</th>
            <th>服务费</th>
            <th>差旅费</th>
            <th>预计合计</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in estimate.expertEstimates" :key="row.userId">
            <th>{{ expertName(row.userId) }}</th>
            <td>{{ formatExpertWorkload(row) }}</td>
            <td>{{ money(row.service) }}</td>
            <td>{{ money(row.travel) }}</td>
            <td class="amount">{{ money(row.total) }}</td>
          </tr>
        </tbody>
      </table>
      <p>专家按本人实际服务和差旅凭证申报。累计核定费用受整单批准额度约束，预计超额时由经办申请调整预算。</p>
    </template>
    <table v-if="estimate.items?.length" :aria-label="title + '明细'">
      <thead>
        <tr>
          <th scope="col">费用项目</th>
          <th scope="col">计算依据</th>
          <th scope="col">预计金额</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="(line,index) in estimate.items" :key="index">
          <th scope="row">{{ line.code === 'TRAVEL' ? '异地交通费' : '服务费' }}</th>
          <td>{{ estimateBasis(line) }}</td>
          <td class="amount">{{ money(line.amount) }}</td>
        </tr>
      </tbody>
    </table>
  </div>
</template>
<script setup>
import {
  estimateBasis,
  formatExpertWorkload,
  money,
  regions,
  serviceTypes
} from './preparationLabels'
const props = defineProps({
  title: String,
  estimate: {
    type: Object,
    required: true
  },
  experts: Array
})
const expertName = id => props.experts?.find(e => String(e.user_id) === String(id))?.real_name || '专家 ' + id
</script>
<style scoped>
table {
  width: 100%;
  border-collapse: collapse;
  margin-top: 10px;
  font-size: 13px;
}

th, td {
  text-align: left;
  border-top: 1px solid var(--el-border-color);
  padding: 7px 8px;
}

caption {
  text-align: left;
  font-weight: 600;
  margin: 4px 0 8px;
}

thead {
  color: var(--el-text-color-secondary);
}

tbody th {
  font-weight: 400;
}

.amount, th:last-child {
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.estimate {
  padding: 12px 16px;
  border-left: 3px solid var(--el-color-primary);
  background: var(--el-fill-color-light);
  margin: 12px 0;
  overflow-wrap: anywhere
}

header {
  display: flex;
  align-items: baseline;
  gap: 6px 16px;
  flex-wrap: wrap
}

header span,p {
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-regular)
}

p {
  margin: 6px 0 0
}

.expert-days {
  display: inline-block;
  margin-right: 16px
}
</style>
