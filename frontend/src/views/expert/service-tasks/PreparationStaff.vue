<template>
  <details :open="!staffed" class="staff-editor">
    <summary>{{ staffed ? '调整办理人员' : '指定派单办理人员' }}</summary>
    <el-form label-position="top" :disabled="busy" @submit.prevent="save">
      <p v-if="full">费用先由初审财务逐项核定，再由另一名高级财务复审。</p>
      <div class="staff-fields">
        <el-form-item
          v-for="field in fields"
          :key="field.id"
          :label="field.label"
          :required="!field.optional"
        >
          <el-select
            v-model="selection[field.id]"
            :aria-label="field.label"
            :clearable="field.optional"
            filterable
          >
            <el-option
              v-for="u in candidates(field)"
              :key="u.user_id"
              :label="accountLabel(u)"
              :value="u.user_id"
            />
          </el-select>
        </el-form-item>
      </div>
      <el-form-item v-if="item.second_finance_id || (!full && item.first_finance_id)" label="变更说明（选填）">
        <el-input v-model="reason" maxlength="1000" />
      </el-form-item>
      <el-button native-type="submit" :disabled="!ready">保存本单办理人员</el-button>
    </el-form>
  </details>
</template>
<script setup>
import {
  computed,
  ref
} from 'vue'
import {
  accountLabel
} from './preparationLabels'
const props = defineProps({
  item: {
    type: Object,
    required: true
  },
  options: {
    type: Object,
    required: true
  },
  busy: Boolean
})
const emit = defineEmits(['save'])
const dispatched = !!props.item.order_id
const full = dispatched || props.item.status === 'APPROVED'
const fields = [{
    id: 'firstFinanceId',
    label: '费用初审人员',
    list: 'finance'
  },
  {
    id: 'secondFinanceId',
    label: '高级财务复审人员（可在建单后补选）',
    list: 'seniorFinance',
    optional: true
  },
  {
    id: 'reportId',
    label: '报告复核人员',
    list: 'reports'
  },
  {
    id: 'creditId',
    label: '信用管理人员',
    list: 'credits'
  }
].slice(0, full ? 4 : 1)
const staffed = props.item.first_finance_id && (!full ||
  props.item.report_id && props.item.credit_id)
const reason = ref('')
const selection = ref({
  firstFinanceId: props.item.first_finance_id,
  secondFinanceId: full ? props.item.second_finance_id : null,
  reportId: full ? props.item.report_id : null,
  creditId: full ? props.item.credit_id : null
})
const arrangement = typeof props.item.arrangement === 'string' ? JSON.parse(props.item.arrangement) : props.item
  .arrangement

function candidates(field) {
  const excluded = new Set((arrangement?.experts || []).map(e => e.userId))
  if (['finance','seniorFinance'].includes(field.list) || field.id === 'creditId') {
    excluded.add(props.item.customer_id)
    excluded.add(props.item.business_operator_id)
  }
  if (field.id === 'secondFinanceId') excluded.add(selection.value.firstFinanceId)
  if (field.id === 'creditId') excluded.add(selection.value.reportId)
  return (props.options[field.list] || []).filter(u => !excluded.has(u.user_id))
}

const ready = computed(() => fields.every(field => (field.optional && !selection.value[field.id]) || candidates(
  field).some(u => u.user_id === selection.value[field.id])))

function save() {
  if (ready.value && !props.busy) emit('save', {
    ...selection.value,
    version: props.item.staff_version,
    reason: reason.value.trim()
  })
}
</script>
<style scoped>
.staff-editor {
  margin: 16px 0;
  border-top: 1px solid var(--el-border-color-lighter);
}

summary {
  cursor: pointer;
  padding: 10px 0;
  font-weight: 600;
}

.staff-fields {
  display: grid;
  grid-template-columns: repeat(auto-fit,minmax(min(220px,100%),1fr));
  gap: 0 12px
}

form {
  margin: 16px 0
}
</style>
