<template>
  <el-button v-hasPermi="[permission]" @click="open">{{ title }}</el-button>
  <el-dialog v-model="opened" :title="title" append-to-body width="min(760px,94vw)">
    <el-table :data="versions" v-loading="loading" empty-text="暂无制度版本">
      <el-table-column :prop="finance?'standard_version':'rule_version'" label="版本"/>
      <template v-if="finance">
        <el-table-column prop="grade" label="档位" />
        <el-table-column label="服务类型">
          <template #default="{row}">{{service_service_type.find(o => o.value === row.service_type)?.label || row.service_type}}</template>
        </el-table-column>
        <el-table-column prop="daily_rate" label="服务费日单价（元/天）" min-width="135"/>
        <el-table-column prop="travel_per_person" label="异地交通费（元/人）" min-width="125"/>
        <el-table-column prop="effective_at" label="生效时间" min-width="140"/>
      </template>
      <template v-else>
        <el-table-column prop="neutral_score" label="中性分值"/>
        <el-table-column prop="low_threshold" label="低分阈值"/>
      </template>
      <el-table-column label="类型">
        <template #default="{row}">{{Number(row.is_demo) ? '教学示例' : (row.standard_version === 'BASE-CNY-V1' || row.rule_version === 'BASE-CREDIT-V1' ? '平台初始' : '业务制度')}}</template>
      </el-table-column>
      <el-table-column label="状态">
        <template #default="{row}">{{Number(row.enabled)?'启用':'停用'}}</template>
      </el-table-column>
    </el-table>
    <el-form label-position="top">
      <el-form-item label="制度版本">
        <el-input v-model="data.version" :maxlength="finance?40:80"/>
      </el-form-item>
      <template v-if="finance">
        <el-form-item label="服务类型">
          <el-select v-model="data.serviceType">
            <el-option v-for="o in service_service_type" :key="o.value" :value="o.value" :label="o.label" />
          </el-select>
        </el-form-item>
        <el-form-item label="职称档位"><el-select v-model="data.grade">
          <el-option v-for="o in service_grade" :key="o.value" :value="o.value" :label="o.label" />
        </el-select></el-form-item>
        <el-form-item label="服务费日单价（元/天）">
          <el-input-number v-model="data.dailyRate" :precision="2" :min="0"/>
        </el-form-item>
        <el-form-item label="异地交通费（元/人）">
          <el-input-number v-model="data.travelPerPerson" :precision="2" :min="0"/>
        </el-form-item>
        <el-form-item label="生效时间">
          <el-date-picker v-model="data.effectiveAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss"/>
        </el-form-item>
      </template>
      <template v-else>
        <el-form-item label="中性分值">
          <el-input-number v-model="data.neutralScore" :min="1" :max="5"/>
        </el-form-item>
        <el-form-item label="低分阈值">
          <el-input-number v-model="data.lowThreshold" :min="1" :max="data.neutralScore"/>
        </el-form-item>
      </template>
    </el-form>
    <template #footer>
      <el-button type="primary" :loading="saving" @click="save">发布新版本</el-button>
    </template>
  </el-dialog>
</template>
<script setup>
import {
  ref,
  computed
} from 'vue'
import request from '@/utils/request'
import {
  ElMessage
} from 'element-plus'
const { service_service_type, service_grade } = useDict('service_service_type','service_grade')
const props = defineProps({
  finance: Boolean
})
const title = computed(() => props.finance ? '发布费用标准' : '发布评价规则')
const permission = computed(() => props.finance ? 'expert:service:standard:manage' :
  'expert:service:rule:manage')
const emit = defineEmits(['change'])
const opened = ref(false),
  saving = ref(false),
  versions = ref([]),
  loading = ref(false)
const url = computed(() => props.finance ? '/expert/service/standards' : '/expert/service/credit-rules')

async function reload() {
  loading.value = true
  try {
    versions.value = (await request({
      url: url.value
    })).data
  } finally {
    loading.value = false
  }
}

async function open() {
  opened.value = true;
  versions.value = [];
  await reload()
}

const data = ref(props.finance ? {
  version: '',
  serviceType: 'SURVEY',
  grade: 'GENERAL',
  billingUnit: 'DAY',
  dailyRate: 0,
  travelPerPerson: 0,
  effectiveAt: ''
} : {
  version: '',
  neutralScore: 3,
  lowThreshold: 2
})

async function save() {
  if (saving.value) return
  saving.value = true
  try {
    await request({
      url: url.value,
      method: 'post',
      data: data.value
    })
    ElMessage.success('新版本已发布');
    data.value.version = '';
    emit('change');
    await reload()
  } finally {
    saving.value = false
  }
}
</script>
