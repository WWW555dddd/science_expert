<template>
  <form class="filters" @submit.prevent="apply">
    <el-input v-model="fields.keyword" clearable placeholder="编号或服务范围" aria-label="编号或关键词" />
    <el-select v-model="fields.status" clearable placeholder="全部状态" aria-label="状态">
      <el-option v-for="(label,value) in statuses" :key="value" :value="value" :label="label" />
    </el-select>
    <el-select v-model="fields.serviceType" clearable placeholder="全部服务类型" aria-label="服务类型">
      <el-option v-for="o in service_service_type" :key="o.value" :value="o.value" :label="o.label" />
    </el-select>
    <el-input v-model="fields.location" clearable placeholder="服务地点" aria-label="服务地点" />
    <el-date-picker
      v-model="dates"
      type="daterange"
      value-format="YYYY-MM-DD"
      start-placeholder="创建起日"
      end-placeholder="创建止日"
    />
    <el-button native-type="submit">筛选</el-button>
    <el-button @click="reset">重置</el-button>
  </form>
</template>
<script setup>
import {
  ref
} from 'vue'
const {
  service_service_type
} = useDict('service_service_type')
defineProps({
  statuses: Object
})
const emit = defineEmits(['search'])
const fields = ref({}),
  dates = ref(null)

function apply() {
  emit('search', {
    ...fields.value,
    fromDate: dates.value?.[0],
    toDate: dates.value?.[1]
  })
}

function reset() {
  fields.value = {};
  dates.value = null;
  apply()
}
</script>
<style scoped>
.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin: 12px 0
}

.filters .el-input,.filters .el-select {
  width: min(170px,100%)
}

.filters .el-range-editor {
  max-width: 270px
}
</style>
