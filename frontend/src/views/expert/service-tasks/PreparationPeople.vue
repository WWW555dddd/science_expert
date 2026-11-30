<template>
  <table v-if="people.length" class="people">
    <caption>{{ history ? '当时的人员分工' : '办理人员' }}</caption>
    <colgroup>
      <col class="role-column">
      <col>
    </colgroup>
    <thead>
      <tr>
        <th scope="col">岗位</th>
        <th scope="col">人员</th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="person in people" :key="person.role">
        <th scope="row">{{ person.role }}</th>
        <td>{{ person.name }}<small v-if="person.identifier">{{ person.identifier }}</small></td>
      </tr>
    </tbody>
  </table>
</template>

<script setup>
import {
  computed
} from 'vue'

const props = defineProps({
  record: {
    type: Object,
    required: true
  },
  accounts: Array,
  history: Boolean
})
const people = computed(() => {
  const row = props.record
  const roles = [
    ['需求方', row.customerName, row.customer_id],
    ['业务经办', row.businessOperatorName, row.business_operator_id],
    ['费用初审', row.firstFinanceName, row.first_finance_id],
    ['增补费用审核', row.secondFinanceName, row.second_finance_id],
    ['报告复核', row.reportOfficerName || row.reportName, row.report_id],
    ['信用管理', row.creditOfficerName || row.creditName, row.credit_id]
  ].filter(([, name]) => name)
  return roles.map(([role, name, id]) => {
    let identifier = ''
    if (id != null && roles.some(([, otherName, otherId]) => otherName === name && otherId != null &&
        otherId !== id)) {
      const account = props.accounts?.find(person => String(person.user_id) === String(id))
      identifier = account?.user_name ? '账号 ' + account.user_name : '用户编号 ' + id
    }
    return {
      role,
      name,
      identifier
    }
  })
})
</script>

<style scoped>
.people {
  width: 100%;
  border-collapse: collapse;
  table-layout: fixed;
  margin: 14px 0;
  font-size: 14px;
}

caption {
  text-align: left;
  font-weight: 600;
  margin-bottom: 8px;
}

th, td {
  padding: 8px 12px;
  border: 1px solid var(--el-border-color-lighter);
  text-align: left;
  overflow-wrap: anywhere;
}

thead th {
  background: var(--el-fill-color-light);
  font-weight: 600;
}

.role-column {
  width: 160px;
}

@media (max-width: 620px) {
  .role-column {
    width: 105px;
  }
}

tbody th {
  font-weight: 400;
  color: var(--el-text-color-regular);
}

small {
  display: block;
  margin-top: 2px;
  color: var(--el-text-color-secondary);
}
</style>
