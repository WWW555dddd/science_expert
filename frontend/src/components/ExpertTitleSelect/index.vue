<template>
  <el-select v-model="selection" placeholder="请选择职称职务" clearable filterable>
    <el-option v-for="title in titles" :key="title" :label="title" :value="title" />
  </el-select>
</template>

<script setup>
const model = defineModel({ type: String })
const { service_title_grade } = useDict("service_title_grade")
const titles = computed(() => [...new Set(service_title_grade.value.map(item => canonicalTitle(item.value)))])
const selection = computed({
  get: () => canonicalTitle(model.value),
  set: value => { model.value = value || "" }
})

function canonicalTitle(value) {
  switch (value?.trim()) {
    case "副高级": return "副高"
    case "正高级": return "正高"
    default: return value?.trim()
  }
}
</script>
