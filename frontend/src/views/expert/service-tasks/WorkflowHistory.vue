<template>
  <section class="records" aria-label="办理记录">
    <div class="records-heading">
      <h3>{{ full ? '全程办理记录' : '最近办理记录' }}</h3>
      <span>{{ full ? (ascending ? '从开始到结束' : '最新在前') : '最近 5 条关键记录 · 最新在前' }}</span>
      <el-button v-if="full" size="small" @click="ascending = !ascending">{{ ascending ? '切换为最新在前' : '切换为从开始到结束' }}</el-button>
      <el-button v-else link type="primary" @click="$emit('all')">查看全部记录</el-button>
    </div>
    <el-empty v-if="!records.length" description="暂无可查看的办理记录" :image-size="55" />
    <ol class="record-list">
      <li v-for="entry in shown" :key="entry.eventKey || entry.timelineId">
        <div class="record-mark" aria-hidden="true">✓</div>
        <div class="record-content">
          <strong>{{ entry.title || `${entry.operatorName || '办理人待核对'} 登记了办理结果` }}</strong>
          <p>处理结果：{{ entry.eventSummary || '历史记录未提供处理说明' }}</p>
          <time>时间：{{ time(entry.eventTime) }}</time>
          <details>
            <summary>查看记录信息</summary>
            <p>业务类型：{{ stage(entry.stageCode) }}<br>原始记录：{{ entry.eventKey || entry.timelineId }}<br>动作标识：{{ entry.eventType }}</p>
          </details>
        </div>
      </li>
    </ol>
    <el-collapse v-if="full && detailRecords.length" class="details">
      <el-collapse-item
        v-for="group in detailGroups"
        :key="group.name"
        :title="`${group.name} · 进度与文件（${group.records.length} 条）`"
        :name="group.name"
      >
        <ol class="record-list">
          <li v-for="entry in group.records" :key="entry.eventKey || entry.timelineId">
            <div class="record-content">
              <strong>{{ entry.title }}</strong>
              <p>{{ entry.eventSummary }}</p>
              <time>{{ time(entry.eventTime) }}</time>
            </div>
          </li>
        </ol>
      </el-collapse-item>
    </el-collapse>
  </section>
</template>
<script setup>
import {
  computed,
  ref
} from 'vue'
const props = defineProps({
  records: {
    type: Array,
    default: () => []
  },
  full: Boolean
})
defineEmits(['all'])
const ascending = ref(true)
const time = value => value ? String(value).replace('T', ' ').slice(0, 16) : '历史记录未提供时间'
const stage = key => ({
  INTAKE: '工单建立',
  EXECUTION: '执行',
  COORDINATION: '异常与交接',
  REPORT: '报告结果',
  FINANCE: '预算与费用',
  FEEDBACK: '结果与评价',
  ARCHIVE: '归档'
})[key] || '历史办理'
const ordered = computed(() => {
  const unique = new Map()
  for (const entry of props.records) unique.set(entry.eventKey || entry.timelineId, entry)
  return [...unique.values()].sort((a, b) => String(a.eventTime).localeCompare(String(b.eventTime)) ||
    String(a.eventKey || a.timelineId).localeCompare(String(b.eventKey || b.timelineId)))
})
const direction = rows => props.full && ascending.value ? rows : [...rows].reverse()
const shown = computed(() => {
  const key = direction(ordered.value.filter(e => !e.detail));
  return props.full ? key : key.slice(0, 5)
})
const detailRecords = computed(() => direction(ordered.value.filter(e => e.detail)))
const detailGroups = computed(() => {
  const groups = new Map()
  for (const record of detailRecords.value) {
    const name = record.detailGroup || '历史明细（未记录所属节点）'
    if (!groups.has(name)) groups.set(name, [])
    groups.get(name).push(record)
  }
  return [...groups].map(([name, records]) => ({
    name,
    records
  }))
})
</script>
<style scoped>
.records {
  margin-top: 24px;
  border-top: 1px solid var(--el-border-color);
  color: var(--el-text-color-primary);
}

.records-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  margin: 20px 0;
}

.records-heading h3 {
  margin: 0;
  font-size: 16px;
}

.records-heading > span {
  font-size: 12px;
  color: var(--el-text-color-regular);
}

.records-heading > .el-button {
  margin-left: auto;
}

.record-list {
  list-style: none;
  padding: 0;
  margin: 0;
}

.record-list > li {
  display: flex;
  gap: 12px;
  padding-bottom: 22px;
}

.record-mark {
  flex-shrink: 0;
  border: 1px solid var(--el-color-success);
  border-radius: 50%;
  color: var(--el-color-success);
  width: 24px;
  height: 24px;
  text-align: center;
  line-height: 22px;
}

.record-content {
  min-width: 0;
  line-height: 1.7;
  overflow-wrap: anywhere;
}

.record-content strong {
  font-size: 14px;
}

.record-content p {
  margin: 6px 0;
  font-size: 13px;
  white-space: pre-wrap;
}

.record-content time, details {
  color: var(--el-text-color-regular);
  font-size: 12px;
}

summary {
  cursor: pointer;
  margin-top: 6px;
  color: var(--el-color-primary);
}

.details {
  margin-top: 10px;
}

@media(max-width:600px) {
  .records-heading > .el-button {
    margin-left: 0;
  }
  .record-content strong {
    font-size: 13px;
  }
}
</style>
