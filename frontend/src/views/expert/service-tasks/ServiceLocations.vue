<template>
  <div class="locations">
    <div v-for="(place,index) in model" :key="index" class="place">
      <RegionPathPicker v-model="place.areaPath" :depth="5" />
      <el-input v-model="place.address" :aria-label="'具体地址 ' + (index + 1)"
        placeholder="请输入街道门牌、园区或现场名称" maxlength="255" />
      <template v-if="mapKey">
        <el-button @click="openMap(place)">地图选点</el-button>
        <small v-if="place.longitude != null">{{ place.longitude }}, {{ place.latitude }}</small>
      </template>
      <el-button v-if="model.length > 1" link @click="model.splice(index, 1)">移除</el-button>
    </div>
    <el-button v-if="model.length < 30" link type="primary" @click="model.push({level: 'ADDRESS', areaPath: [], address: ''})">
      添加另一处地址
    </el-button>
    <el-dialog v-model="visible" title="点击地图选择服务地点" @opened="mountMap" @closed="closeMap">
      <div ref="canvas" class="map"></div>
      <p v-if="mapError">{{ mapError }}</p>
      <template #footer><el-button @click="visible=false">取消</el-button>
        <el-button type="primary" :disabled="!point" @click="applyPoint">使用此位置</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onBeforeUnmount } from 'vue'
import RegionPathPicker from './RegionPathPicker.vue'
const model = defineModel({ type: Array, default: () => [] })

const mapKey = import.meta.env.VITE_AMAP_KEY
const visible = ref(false), canvas = ref(), point = ref(null), mapError = ref('')
let place, map, marker
function openMap(selected) {
  place = selected
  point.value = selected.longitude == null ? null : [selected.longitude, selected.latitude]
  visible.value = true
  mapError.value = ''
}
async function mountMap() {
  try {
    if (!window.AMap) await new Promise((resolve,reject) => {
      const script = document.createElement('script')
      script.src = 'https://webapi.amap.com/maps?v=2.0&key=' + encodeURIComponent(mapKey)
      script.onload = resolve
      script.onerror = reject
      document.head.append(script)
    })
    if (!visible.value || !canvas.value) return
    map = new window.AMap.Map(canvas.value, point.value ? { center: point.value, zoom: 14 } : { zoom: 5 })
    const mark = pos => {
      if (!marker) { marker = new window.AMap.Marker(); map.add(marker) }
      marker.setPosition(pos)
    }
    if (point.value) mark(point.value)
    map.on('click', e => {
      point.value = [Number(e.lnglat.lng.toFixed(6)), Number(e.lnglat.lat.toFixed(6))]
      mark(point.value)
    })
  } catch { mapError.value = '地图暂不可用，可关闭地图并继续填写地址。' }
}
function applyPoint() {
  ;[place.longitude, place.latitude] = point.value
  place.coordinateSystem = 'GCJ02'
  visible.value = false
}
function closeMap() { map?.destroy(); map = marker = null }
onBeforeUnmount(closeMap)
</script>
<style scoped>
.locations { width:100% }
.place { display:flex; flex-wrap:wrap; align-items:center; gap:8px; margin-bottom:6px }
.place .region-path { flex-basis:100%; }
.place .el-input { flex: 1 1 min(260px,100%); }
.map { height:340px }
</style>
