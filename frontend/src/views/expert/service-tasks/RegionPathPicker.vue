<template>
  <div class="region-path">
    <el-select v-for="(name,i) in labels.slice(0,visibleDepth)" :key="name" :model-value="path[i]"
      filterable clearable allow-create default-first-option :reserve-keyword="false"
      :disabled="i>0 && !path[i-1]" :loading="i===1 && loading"
      :aria-label="name" :placeholder="name" @update:model-value="setLevel(i,$event)">
      <el-option v-for="choice in choices(i)" :key="choice" :label="choice" :value="choice" />
    </el-select>
    <el-button v-if="canExpand" link type="primary" @click="expanded = true">
      补充乡镇／街道、村／社区
    </el-button>
    <small v-if="failed">区划目录暂不可用，可输入名称后按回车保存。
      <el-button link @click="reload++">重新加载</el-button>
    </small>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { loadRegionCatalog, loadProvince, regionOptions } from './serviceRegionIndex'
const props = defineProps({ depth: { type: Number, required: true } })
const emit = defineEmits(['catalog'])
const path = defineModel({ type: Array, default: () => [] })
const labels = ['省／自治区／直辖市', '地级市／直辖市', '区县', '乡镇／街道', '村／社区']
const provinces = shallowRef({}), tree = shallowRef(null)
const failed = ref(false), loading = ref(false), reload = ref(0)
const choices = i => regionOptions(provinces.value, tree.value, path.value, i)
const expanded = ref(false)
const visibleDepth = computed(() => {
  let levels = 3
  if (path.value[3] || (expanded.value && path.value[2] && choices(3).length)) levels = 4
  if (path.value[4] || (path.value[3] && choices(4).length)) levels = 5
  return Math.min(props.depth, levels)
})
const canExpand = computed(() => props.depth > 3 && visibleDepth.value === 3 && path.value[2] && choices(3).length > 0)
watch(() => path.value.slice(0, 3).join('/'), () => { expanded.value = false })
function setLevel(i, value) {
  if (path.value[i] === value) return
  // Existing requests retain their submitted names, even when a newer catalog renames an area.
  const updated = path.value.slice(0,i)
  if (value?.trim()) updated.push(value.trim())
  path.value = updated
}
let sequence = 0
onBeforeUnmount(() => { sequence++ })
watch([() => path.value[0], reload], async ([province]) => {
  const current = ++sequence
  tree.value = null
  failed.value = false
  loading.value = true
  try {
    const catalog = await loadRegionCatalog()
    if (sequence !== current) return
    emit('catalog', catalog.snapshot)
    provinces.value = catalog.provinces
    if (Object.hasOwn(catalog.provinces, province)) {
      const data = await loadProvince(catalog.snapshot, catalog.provinces[province])
      if (sequence === current) tree.value = data
    }
  } catch {
    if (sequence === current) failed.value = true
  } finally {
    if (sequence === current) loading.value = false
  }
}, { immediate: true })
</script>
<style scoped>
.region-path { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; max-width: 100%; }
.region-path .el-select { width: min(180px,100%); }
.region-path small { width: 100%; color: var(--el-text-color-secondary); }
</style>
