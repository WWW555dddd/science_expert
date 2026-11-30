<template>
  <div class="node-deadline-picker">
    <el-date-picker
      :model-value="modelValue"
      type="datetime"
      value-format="YYYY-MM-DDTHH:mm:ss"
      placeholder="节点截止时间"
      aria-label="节点截止时间"
      :disabled="!start || !end"
      :disabled-date="disabledDate"
      :disabled-hours="disabledHours"
      :disabled-minutes="disabledMinutes"
      :disabled-seconds="disabledSeconds"
      :default-value="initialDate"
      :default-time="initialDate"
      :show-now="false"
      @update:model-value="$emit('update:modelValue', $event)"
    />
    <small class="deadline-range">{{ start && end ? `允许范围：${displayTime(start)} 至 ${displayTime(end)}` : '请先填写服务计划开始和结束时间' }}</small>
    <small v-if="error" role="alert" class="deadline-error">{{ error }}</small>
  </div>
</template>
<script setup>
import {
  computed
} from 'vue'
import {
  localDate,
  beijingNow,
  displayTime,
  nodeTimeError
} from './scheduleTime'
const props = defineProps({
  modelValue: String,
  start: String,
  end: String,
  nodeName: {
    type: String,
    default: '未命名'
  }
})
defineEmits(['update:modelValue'])
const lower = computed(() => localDate(props.start)),
  upper = computed(() => localDate(props.end))
const error = computed(() => nodeTimeError(props.modelValue, props.start, props.end, props.nodeName))
const initialDate = computed(() => {
  const now = localDate(beijingNow())
  return new Date(Math.min(upper.value?.getTime() ?? Infinity, Math.max(lower.value?.getTime() ?? -Infinity,
    now.getTime())))
})
const selected = computed(() => localDate(props.modelValue) || initialDate.value)
const dayStart = date => new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime()
const disabledDate = date => !lower.value || !upper.value || dayStart(date) < dayStart(lower.value) || dayStart(
  date) > dayStart(upper.value)
// A slot is unavailable only when its entire hour/minute/second falls outside the plan.
function outside(hour, minute, second, span) {
  const date = new Date(selected.value);
  date.setHours(hour, minute, second, 0)
  return !lower.value || !upper.value || date.getTime() + span < lower.value.getTime() || date.getTime() > upper
    .value.getTime()
}

const list = (length, predicate) => Array.from({
  length
}, (_, i) => i).filter(predicate)
const disabledHours = () => list(24, h => outside(h, 0, 0, 3599999))
const disabledMinutes = h => list(60, m => outside(h, m, 0, 59999))
const disabledSeconds = (h, m) => list(60, s => outside(h, m, s, 999))
</script>
<style scoped>
.node-deadline-picker {
  min-width: 0
}

.node-deadline-picker :deep(.el-date-editor) {
  width: 100%;
  max-width: 100%
}

.deadline-range,.deadline-error {
  display: block;
  font-size: 12px;
  line-height: 1.6;
  margin-top: 5px;
  overflow-wrap: anywhere
}

.deadline-range {
  color: var(--el-text-color-secondary)
}

.deadline-error {
  color: var(--el-color-danger)
}
</style>
