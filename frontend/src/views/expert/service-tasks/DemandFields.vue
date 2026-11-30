<template>
  <div class="demand-fields">
    <el-form-item label="服务类型" required>
      <el-select v-model="model.serviceType" aria-label="服务类型">
        <el-option
          v-for="opt in service_service_type"
          :key="opt.value"
          :value="opt.value"
          :label="opt.label"
        />
      </el-select>
    </el-form-item>
    <el-form-item label="服务地区" required>
      <el-select v-model="model.region" aria-label="服务地区">
        <el-option v-for="opt in service_region" :key="opt.value" :value="opt.value" :label="opt.label" />
      </el-select>
    </el-form-item>
    <el-form-item label="服务地点" required class="wide">
      <ServiceLocations v-model="model.locations" />
    </el-form-item>
    <el-form-item label="服务范围" required class="wide">
      <el-input v-model="model.serviceScope" type="textarea" maxlength="1000"
        placeholder="本次涉及的事项 + 当前情况 + 需要专家核查或判断的问题" />
    </el-form-item>
    <el-form-item label="预计开始时间" required>
      <el-date-picker v-model="model.expectedStart" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" />
    </el-form-item>
    <el-form-item label="预计结束时间" required>
      <el-date-picker v-model="model.expectedEnd" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" />
    </el-form-item>
    <el-form-item label="预计专家与工作量" class="wide" required>
      <div class="workloads">
        <div v-for="(row,i) in model.workloads" :key="i" class="workload">
          <div class="workload-field"><span>职称档位</span>
            <el-select v-model="row.grade" aria-label="预计职称档位">
              <el-option v-for="o in service_grade" :key="o.value" :value="o.value" :label="o.label" />
            </el-select>
          </div>
          <div class="workload-field"><span>人数</span>
            <el-input-number v-model="row.people" aria-label="人数" :min="1" :max="100" controls-position="right" step-strictly />
          </div>
          <div class="workload-field"><span>每人天数</span>
            <el-input-number v-model="row.days" aria-label="每人天数" :min="1" :max="365" controls-position="right" step-strictly />
          </div>
          <div class="workload-field"><span>本组总量</span>
            <output>{{ groupPersonDays(row) == null ? '—' : groupPersonDays(row) + ' 人天' }}</output>
          </div>
          <el-button class="remove-group" link :disabled="model.workloads.length === 1" @click="model.workloads.splice(i,1)">移除</el-button>
        </div>
        <el-button
          link
          type="primary"
          @click="model.workloads.push({grade:'GENERAL',people:1,days:1})"
        >添加另一组专家</el-button>
      </div>
    </el-form-item>
    <el-form-item label="预期成果" class="wide">
      <span>{{ model.deliverables }}</span>
    </el-form-item>
    <el-form-item label="本次服务预计总支出（元，选填）">
      <el-input-number
        v-model="model.requestedBudget"
        :precision="2"
        :controls="false"
        :max="999999999999.99"
        placeholder="可留空"
        aria-label="本次服务预计总支出"
      />
      <small>填所有专家服务费、差旅费等合计金额，供预算审批参考。</small>
    </el-form-item>
  </div>
</template>
<script setup>
import { groupPersonDays } from './preparationLabels'
import ServiceLocations from './ServiceLocations.vue'
const {
  service_service_type,
  service_region,
  service_grade
} = useDict('service_service_type', 'service_region', 'service_grade')
const model = defineModel({
  type: Object,
  required: true
})
</script>
<style scoped>
.demand-fields {
  display: grid;
  gap: 0 16px;
  grid-template-columns: repeat(2,minmax(0,1fr));
}

.workloads { width: 100%; }
.workload {
  display: grid;
  grid-template-columns: minmax(110px, 1.5fr) repeat(2, minmax(80px, 1fr)) minmax(72px, 1fr) auto;
  align-items: end;
  gap: 8px;
  margin: 6px 0
}

.workload-field { display: grid; min-width: 0; gap: 4px; line-height: 1.5; }
.workload output, .remove-group { display: inline-flex; align-items: center; min-height: var(--el-component-size, 32px); }

.wide {
  grid-column: 1/-1;
}

.demand-fields :deep(.el-date-editor),.demand-fields :deep(.el-input-number) {
  width: 100%;
}

@media(max-width:620px) {
  .workload { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .remove-group { justify-self: start; }
  .demand-fields {
    grid-template-columns: 1fr
  }
}
</style>
