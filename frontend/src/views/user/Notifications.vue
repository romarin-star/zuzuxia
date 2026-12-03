<script setup>
import { ref, computed } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '@/api/request'
import { NOTIFICATION_TYPE_META } from '@/utils/constants'

const router = useRouter()
const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = 10
const unreadOnly = ref(false)
const busy = ref(false)

const unreadHint = computed(() => rows.value.filter((r) => !r.readAt).length)

async function load() {
  busy.value = true
  try {
    const data = await request.get('/notifications', { params: { page: page.value, size, unreadOnly: unreadOnly.value } })
    rows.value = data.list || []
    total.value = data.total || 0
  } catch {
    rows.value = []
    total.value = 0
  } finally {
    busy.value = false
  }
}
load()

async function open(row) {
  if (!row.readAt) {
    await request.put(`/notifications/${row.id}/read`).catch(() => {})
    row.readAt = new Date().toISOString()
  }
  if (row.refType === 'ORDER' && row.refId) router.push('/orders')
}

async function readAll() {
  await request.put('/notifications/read-all')
  ElMessage.success('已全部标记为已读')
  load()
}

function switchTab(value) {
  unreadOnly.value = value
  page.value = 1
  load()
}

const fmt = (v) => (v ? String(v).replace('T', ' ').slice(0, 16) : '')
</script>

<template>
  <h1>站内通知</h1>
  <p class="muted">订单流转、审核结果都会在这里提醒你。</p>

  <el-card>
    <div class="toolbar">
      <el-radio-group :model-value="unreadOnly" @change="switchTab">
        <el-radio-button :value="false">全部</el-radio-button>
        <el-radio-button :value="true">未读（{{ unreadHint }}）</el-radio-button>
      </el-radio-group>
      <el-button @click="readAll" :disabled="!unreadHint">全部标为已读</el-button>
      <el-button @click="load">刷新</el-button>
    </div>

    <el-skeleton v-if="busy && !rows.length" :rows="5" animated />
    <el-empty v-else-if="!rows.length" description="暂无通知" />

    <ul v-else class="notice-list">
      <li v-for="row in rows" :key="row.id" :class="{ unread: !row.readAt }" @click="open(row)">
        <div class="notice-head">
          <el-tag size="small" :type="NOTIFICATION_TYPE_META[row.type]?.type || 'info'">
            {{ NOTIFICATION_TYPE_META[row.type]?.label || '通知' }}
          </el-tag>
          <strong>{{ row.title }}</strong>
          <span class="notice-time">{{ fmt(row.createdAt) }}</span>
        </div>
        <p class="notice-body">{{ row.content }}</p>
      </li>
    </ul>

    <el-pagination
      v-if="total > size"
      v-model:current-page="page"
      :page-size="size"
      :total="total"
      layout="prev,pager,next"
      @current-change="load"
    />
  </el-card>
</template>

<style scoped>
.notice-list {
  list-style: none;
  margin: 0;
  padding: 0;
}
.notice-list li {
  padding: 14px 4px;
  border-bottom: 1px solid var(--line, #f1f1f1);
  cursor: pointer;
}
.notice-list li:last-child {
  border-bottom: 0;
}
.notice-list li:hover {
  background: var(--surface-2, #fbfbfb);
}
.notice-list li.unread strong {
  color: var(--brand, #fe1251);
}
.notice-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.notice-head strong {
  font-size: 15px;
}
.notice-time {
  margin-left: auto;
  font-size: 12px;
  color: var(--subtle, #8f8f8f);
}
.notice-body {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--muted, #6b6b6b);
}
</style>
