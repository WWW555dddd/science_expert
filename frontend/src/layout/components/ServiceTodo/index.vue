<template>
  <el-popover
    v-if="permitted"
    v-model:visible="visible"
    placement="bottom-end"
    :width="panelWidth"
    trigger="click"
  >
    <template #reference>
      <button class="service-todo-trigger" type="button" aria-label="工单待办">
        <el-badge :value="unread" :hidden="!unread" :max="99">
          <el-icon :size="21">
            <Bell />
          </el-icon>
        </el-badge>
      </button>
    </template>
    <div class="todo-header">
      <strong>办理提醒</strong>
      <span>{{ unread }} 条未读 · {{ pending }} 项待办</span>
      <el-button link size="small" @click="loadPage">刷新</el-button>
    </div>
    <el-tabs v-model="category" @tab-change="changeCategory">
      <el-tab-pane label="待我办理" name="todo" />
      <el-tab-pane label="结果通知" name="results" />
      <el-tab-pane label="已办记录" name="done" />
    </el-tabs>
    <el-alert v-if="error" title="待办暂时无法加载，请重试" type="error" :closable="false" />
    <el-empty v-else-if="!items.length" :description="loading ? '正在加载…' : '暂无工单待办'" :image-size="50" />
    <div v-else class="service-todo-list">
      <button
        v-for="item in items"
        :key="item.todoId"
        class="service-todo-item"
        :class="{ unread: !item.read }"
        @click="open(item)"
      >
        <div>
          <span class="todo-dot" />
          <strong>{{ item.title }}</strong>
          <el-tag v-if="item.done" size="small" type="success">已办理</el-tag>
        </div>
        <p>{{ item.description }}</p>
        <footer>
          <span>{{ item.workOrderNo }}</span>
          <time>{{ time(item.createdTime) }}</time>
        </footer>
      </button>
    </div>
    <el-pagination
      v-if="total > pageSize"
      small
      layout="prev, pager, next"
      v-model:current-page="page"
      :page-size="pageSize"
      :total="total"
      @current-change="loadPage"
    />
    <p class="todo-note">点开只标记已读。待办在业务完成后自动关闭。</p>
  </el-popover>
</template>
<script setup>
import {
  computed,
  onMounted,
  onUnmounted,
  ref,
  watch
} from 'vue'
import {
  useRouter
} from 'vue-router'
import {
  useWindowSize
} from '@vueuse/core'
import {
  Bell
} from '@element-plus/icons-vue'
import {
  ElMessage
} from 'element-plus'
import useUserStore from '@/store/modules/user'
import {
  listServiceTodos,
  readServiceTodo,
  serviceTodoCounts
} from '@/api/expert/serviceWorkflow'
const router = useRouter(),
  user = useUserStore(),
  {
    width
  } = useWindowSize()
const visible = ref(false)
const items = ref([]),
  unread = ref(0),
  pending = ref(0),
  total = ref(0),
  page = ref(1),
  category = ref('todo'),
  pageSize = 10,
  loading = ref(false),
  error = ref(false)
const permitted = computed(() => user.permissions?.some(p => ['*:*:*', 'expert:service:view'].includes(p)))
const panelWidth = computed(() => Math.min(380, width.value - 24))
const time = value => String(value || '').replace('T', ' ').slice(0, 16)
let timer, sequence = 0,
  countsRequest = 0,
  countsPending = false,
  pageKey = '',
  pageCounts = ''

function applyCounts(data) {
  unread.value = data.unreadCount
  pending.value = data.pendingCount
  return [unread.value, pending.value, data.resultCount, data.doneCount].join('/')
}

async function loadPage() {
  if (!permitted.value || !user.id || document.hidden || !visible.value) return
  const key = category.value + '/' + page.value
  if (loading.value && pageKey === key) return
  pageKey = key
  const current = ++sequence
  countsRequest++
  countsPending = false
  loading.value = true
  try {
    const {
      data
    } = await listServiceTodos({
      category: category.value,
      page: page.value,
      size: pageSize
    })
    if (current !== sequence) return
    pageCounts = applyCounts(data)
    items.value = data.items
    total.value = data.total
    error.value = false
    const lastPage = Math.max(1, Math.ceil(data.total / pageSize))
    if (page.value > lastPage) {
      page.value = lastPage;
      await loadPage()
    }
  } catch {
    if (current === sequence) error.value = true
  } finally {
    if (current === sequence) loading.value = false
  }
}

async function pollCounts() {
  if (!permitted.value || !user.id || document.hidden || loading.value || countsPending) return
  const request = ++countsRequest
  countsPending = true
  try {
    const {
      data
    } = await serviceTodoCounts()
    if (request !== countsRequest) return
    const counts = applyCounts(data)
    if (visible.value && (counts !== pageCounts || error.value)) await loadPage()
  } catch {
    /* Keep the last badge until the next refresh. */ } finally {
    if (request === countsRequest) countsPending = false
  }
}

function refresh() {
  return visible.value ? loadPage() : pollCounts()
}

async function open(item) {
  const {
    data
  } = await readServiceTodo(item.todoId)
  visible.value = false
  const section = data?.section || item.section || 'overview'
  if (data?.active === false && section !== 'invitations') {
    if (data.message) ElMessage.info(data.message);
    await pollCounts();
    return
  }
  const subject = section === 'invitations' ? {} : data?.orderId ? {
    orderId: data.orderId
  } : item.preparationId ? {
    preparationId: item.preparationId
  } : {
    orderId: item.orderId
  }
  await router.push({
    path: '/service-center/tasks',
    query: {
      ...subject,
      section,
      recordId: item.recordId || undefined,
      action: item.kind === 'ACTION' ? item.stage : undefined,
      noticeId: item.todoId
    }
  })
  await pollCounts()
}

function changeCategory() {
  items.value = [];
  page.value = 1;
  loadPage()
}

watch(visible, open => {
  if (open) loadPage()
})
watch(() => [user.id, user.token, permitted.value, user.roles.join('|')], () => {
  sequence++;
  countsRequest++;
  countsPending = false;
  pageCounts = '';
  visible.value = false
  items.value = [];
  unread.value = 0;
  pending.value = 0;
  total.value = 0;
  page.value = 1;
  loading.value = false;
  error.value = false
  pollCounts()
})
onMounted(() => {
  pollCounts();
  timer = setInterval(pollCounts, 10000);
  document.addEventListener('visibilitychange', pollCounts);
  window.addEventListener('focus', pollCounts);
  window.addEventListener('service-todos-changed', refresh)
})
onUnmounted(() => {
  sequence++;
  countsRequest++;
  clearInterval(timer);
  document.removeEventListener('visibilitychange', pollCounts);
  window.removeEventListener('focus', pollCounts);
  window.removeEventListener('service-todos-changed', refresh)
})
</script>
<style scoped>
.service-todo-trigger {
  border: 0;
  background: transparent;
  padding: 12px 16px;
  color: var(--el-text-color-regular);
  cursor: pointer;
  vertical-align: middle;
  height: 50px;
}

.service-todo-trigger:hover {
  background: var(--el-fill-color-light);
}

.service-todo-trigger:focus-visible {
  outline: 2px solid var(--el-color-primary);
}

.todo-header {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 3px 0 14px;
}

.todo-header > span {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.todo-header > .el-button {
  margin-left: auto;
}

.service-todo-list {
  max-height: 380px;
  overflow-y: auto;
}

.service-todo-item {
  display: block;
  width: 100%;
  padding: 14px 10px;
  border: 0;
  border-top: 1px solid var(--el-border-color-lighter);
  background: var(--el-bg-color);
  text-align: left;
  color: var(--el-text-color-primary);
  font: inherit;
  cursor: pointer;
}

.service-todo-item:hover {
  background: var(--el-fill-color-light);
}

.service-todo-item > div {
  display: flex;
  gap: 8px;
  align-items: center;
  font-size: 13px;
}

.todo-dot {
  height: 6px;
  width: 6px;
  border-radius: 50%;
  flex-shrink: 0;
  background: var(--el-border-color);
}

.unread .todo-dot {
  background: var(--el-color-primary);
}

.service-todo-item p {
  margin: 8px 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--el-text-color-regular);
  overflow-wrap: anywhere;
}

.service-todo-item footer {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 5px;
  color: var(--el-text-color-secondary);
  font-size: 11px;
}

.todo-note {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--el-border-color-lighter);
  margin-bottom: 0;
}
</style>
