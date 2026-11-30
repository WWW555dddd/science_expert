<template>
  <section>
    <el-table :data="groups" row-key="id" empty-text="暂无可查看的过程文档">
      <el-table-column type="expand">
        <template #default="{ row }">
          <ul class="history">
            <li v-for="file in row.versions" :key="file.fileId">
              <strong>第 {{ file.revision }} 版</strong> {{ file.fileName }} · {{ file.uploadedTime }}
              <el-button link type="primary" @click="download(file)">下载</el-button>
            </li>
          </ul>
        </template>
      </el-table-column>
      <el-table-column label="过程文档" min-width="160">
        <template #default="{ row }">{{ row.latest.fileName }}</template>
      </el-table-column>
      <el-table-column label="所属节点" min-width="110">
        <template #default="{ row }">{{ task.nodes?.find(n => n.nodeCode===row.latest.nodeCode)?.nodeName || row.latest.nodeCode }}</template>
      </el-table-column>
      <el-table-column label="可见最新版" width="100">
        <template #default="{ row }">第 {{ row.latest.revision }} 版</template>
      </el-table-column>
      <el-table-column label="操作" min-width="160">
        <template #default="{ row }">
          <el-button link type="primary" @click="download(row.latest)">下载</el-button>
          <el-button v-if="row.versions.length > 1" link type="primary" @click="open(row)">版本对比</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="opened" title="过程文档版本对比" width="min(960px, 95vw)" destroy-on-close append-to-body>
      <div v-if="selectedGroup" class="comparison">
        <div class="columns">
          <label v-for="(side,index) in ['基准版本','对照版本']" :key="side">
            {{ side }}
            <el-select v-model="selected[index]" :aria-label="side">
              <el-option v-for="f in selectedGroup.versions" :key="f.fileId" :value="f.fileId"
                :label="'第 '+f.revision+' 版 · '+f.fileName" :disabled="f.fileId===selected[1-index]" />
            </el-select>
          </label>
        </div>
        <p v-if="loading" role="status">正在读取所选版本…</p>
        <el-alert v-if="error" type="error" :closable="false" :title="error" />
        <template v-if="comparison">
          <el-alert v-if="comparison.notice" type="info" :closable="false" :title="comparison.notice" />
          <template v-if="comparison.mode==='TEXT'">
            <strong>删除 {{ comparison.removed }} 处，新增 {{ comparison.added }} 处</strong>
            <p v-if="!comparison.changes.length">两个版本的正文一致。</p>
            <ol v-else class="changes">
              <li v-for="(item,index) in comparison.changes" :key="index" :class="item.kind">
                <small>{{ item.kind==='ADD'?'＋ 新增':'− 删除' }} · {{ item.location }}</small>
                <pre>{{ item.text || '（空行）' }}</pre>
              </li>
            </ol>
          </template>
          <div class="columns">
            <section v-for="(f,index) in chosen" :key="f.fileId">
              <strong>第 {{ f.revision }} 版 · {{ f.fileName }}</strong>
              <el-button link type="primary" @click="download(f)">下载此版本</el-button>
              <template v-if="comparison.mode==='FILES'">
                <img v-if="previews[index]?.type.startsWith('image/')" :src="previews[index].url" :alt="f.fileName">
                <object v-else-if="previews[index]?.type==='application/pdf'" :data="previews[index].url" type="application/pdf" :aria-label="f.fileName">浏览器无法显示 PDF，请下载此版本。</object>
                <p v-else>{{ previewStatus[index] || '此格式请下载查看。' }}</p>
              </template>
            </section>
          </div>
        </template>
      </div>
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { compareDocuments, downloadDocument, previewDocument } from '@/api/expert/serviceTask'
const props = defineProps({ task: Object, files: Array })
const groups = computed(() => {
  const byId = new Map()
  for (const f of props.files) {
    const id = f.documentGroupId || f.fileId
    if (!byId.has(id)) byId.set(id, [])
    byId.get(id).push(f)
  }
  return Array.from(byId, ([id, versions]) => {
    versions.sort((a,b) => b.revision-a.revision)
    return { id, latest: versions[0], versions }
  })
})
const opened = ref(false), groupId = ref(''), selected = ref(['',''])
const comparison = ref(null), error = ref(''), loading = ref(false)
const previews = ref([]), previewStatus = ref([])
const selectedGroup = computed(() => groups.value.find(g => g.id === groupId.value))
const chosen = computed(() => selected.value.map(id => selectedGroup.value?.versions.find(f => f.fileId===id)).filter(Boolean))
const download = f => downloadDocument(props.task.orderId, f.fileId, f.fileName)
function open(group) {
  groupId.value = group.id
  selected.value = [group.versions[1].fileId, group.versions[0].fileId]
  opened.value = true
}
let requestId = 0
function clearPreviews() {
  for (const p of previews.value) if (p?.url) URL.revokeObjectURL(p.url)
  previews.value = []
  previewStatus.value = []
}
onBeforeUnmount(() => { requestId++; clearPreviews() })
watch(() => [opened.value, ...selected.value, chosen.value.map(f=>f.fileId).join(',')], async () => {
  const request = ++requestId
  clearPreviews()
  comparison.value = null
  loading.value = false
  error.value = ''
  const pair = chosen.value
  if (!opened.value || pair.length !== 2) return
  const order = props.task.orderId
  loading.value = true
  try {
    const { data } = await compareDocuments(order, pair[0].fileId, pair[1].fileId)
    if (request !== requestId) return
    comparison.value = data
    if (data.mode === 'FILES') await Promise.all(pair.map(async (f,index) => {
      if (!/\.(pdf|png|jpe?g)$/i.test(f.fileName)) return
      previewStatus.value[index] = '正在加载预览…'
      try {
        const blob = await previewDocument(order, f.fileId)
        if (request === requestId) previews.value[index] = { url: URL.createObjectURL(blob), type: blob.type }
      } catch (ex) {
        if (request === requestId) previewStatus.value[index] = ex.message || '预览加载失败，请下载此版本。'
      }
    }))
  } catch (ex) {
    if (request === requestId) error.value = ex.message || '读取版本失败，请重新选择。'
  } finally {
    if (request === requestId) loading.value = false
  }
})
</script>
<style scoped>
.history { display: grid; gap: 6px; margin: 8px 24px; padding-left: 16px; }
.comparison { display: grid; gap: 14px; }
.columns { display: grid; gap: 12px; grid-template-columns: repeat(2,minmax(0,1fr)); }
.columns label,.columns section { display: grid; align-content: start; gap: 6px; overflow-wrap: anywhere; }
.columns .el-button { justify-self: start; }
.columns img,.columns object { width: 100%; }
.columns object { height: 52vh; }
.changes { list-style: none; padding: 0; margin: 0; max-height: 48vh; overflow-y: auto; }
.changes li { margin: 4px 0; padding: 6px 10px; border-inline-start: 3px solid; }
.changes .ADD { border-color: var(--el-color-success); background: var(--el-color-success-light-9); }
.changes .REMOVE { border-color: var(--el-color-danger); background: var(--el-color-danger-light-9); }
.changes pre { white-space: pre-wrap; overflow-wrap: anywhere; margin: 4px 0; }
@media (max-width: 650px) { .columns { grid-template-columns: minmax(0,1fr); } }
</style>
