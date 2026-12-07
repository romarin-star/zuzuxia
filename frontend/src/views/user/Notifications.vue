<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '@/api/request'
import { useUserStore } from '@/stores/user'
import { NOTIFICATION_TYPE_META } from '@/utils/constants'

const router = useRouter()
const userStore = useUserStore()
const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = 10
const unreadOnly = ref(false)
const busy = ref(false)
const markingAll = ref(false)
const loadError = ref('')
const unreadTotal = ref(0)
let loadSeq = 0

async function loadUnreadCount(seq) {
  try {
    const data = await request.get('/notifications/unread-count', { silent: true })
    if (seq !== loadSeq) return
    unreadTotal.value = Number(data?.count) || 0
  } catch {}
}

async function load() {
  const seq = ++loadSeq
  busy.value = true
  loadError.value = ''
  try {
    const [data] = await Promise.all([
      request.get('/notifications', { params: { page: page.value, size, unreadOnly: unreadOnly.value } }),
      loadUnreadCount(seq)
    ])
    if (seq !== loadSeq) return
    rows.value = data.list || []
    total.value = data.total || 0
  } catch (e) {
    if (seq === loadSeq) {
      rows.value = []
      total.value = 0
      loadError.value = e?.message || '通知加载失败'
    }
  } finally {
    if (seq === loadSeq) busy.value = false
  }
}
load()

function onExternalNoticeUpdate(event) {
  if (event?.detail?.source === 'notifications-page') return
  load()
}

onMounted(() => {
  window.addEventListener('zuzuxia:item-audit-updated', onExternalNoticeUpdate)
  window.addEventListener('zuzuxia:notifications-updated', onExternalNoticeUpdate)
})
onUnmounted(() => {
  window.removeEventListener('zuzuxia:item-audit-updated', onExternalNoticeUpdate)
  window.removeEventListener('zuzuxia:notifications-updated', onExternalNoticeUpdate)
})

async function open(row) {
  if (!row.readAt) {
    try {
      await request.put(`/notifications/${row.id}/read`)
      row.readAt = new Date().toISOString()
      unreadTotal.value = Math.max(0, unreadTotal.value - 1)
      window.dispatchEvent(new CustomEvent('zuzuxia:notifications-updated', { detail: { source: 'notifications-page' } }))
    } catch {}
  }

  if (row.refType === 'ORDER' && row.refId) {
    const isAdminDisputeTask =
      userStore.isAdmin &&
      row.type === 'ORDER_DISPUTE' &&
      /待仲裁|争议仲裁台/.test(`${row.title || ''} ${row.content || ''}`)
    if (isAdminDisputeTask) {
      router.push({ path: '/admin/disputes', query: { orderId: String(row.refId) } })
    } else {
      router.push(`/orders/${row.refId}`)
    }
    return
  }

  const directItemId = Number(row.itemId) || (row.refType === 'ITEM' ? Number(row.refId) : 0)
  const myId = Number(userStore.userInfo?.id)
  if (row.type === 'REALNAME_AUDIT') {
    const refUid = Number(row.refId)
    const isAdminReview =
      userStore.isAdmin &&
      ((refUid > 0 && myId > 0 && refUid !== myId) || /新.*实名|实名.*申请|待审核/.test(String(row.title || '')))
    if (isAdminReview) {
      router.push({ path: '/admin/audits', query: { tab: 'realnames' } })
    } else {
      router.push({ path: '/profile', hash: '#realname' })
    }
    return
  }

  if (row.type === 'ITEM_AUDIT') {
    const isAdminReview = userStore.isAdmin && /待审核|新的.*上架|上架申请/.test(String(row.title || ''))
    if (isAdminReview) {
      router.push({ path: '/admin/audits', query: { tab: 'items' } })
      return
    }
    if (directItemId > 0) {
      router.push(`/items/${directItemId}`)
      return
    }
    router.push('/items/mine')
    return
  }

  if (directItemId > 0) {
    router.push(`/items/${directItemId}`)
    return
  }
}

async function readAll() {
  if (markingAll.value || !unreadTotal.value) return
  markingAll.value = true
  try {
    await request.put('/notifications/read-all')
    ElMessage.success('已全部标记为已读')
    window.dispatchEvent(new CustomEvent('zuzuxia:notifications-updated', { detail: { source: 'notifications-page' } }))
    await load()
  } catch {} finally {
    markingAll.value = false
  }
}

function switchTab(value) {
  unreadOnly.value = value
  page.value = 1
  load()
}

const fmt = (v) => (v ? String(v).replace('T', ' ').slice(0, 16) : '')
</script>

<template>
  <div class="page-wrap notifications-page">
    <header class="page-head">
      <div>
        <h1>站内通知</h1>
        <p class="page-sub">订单流转、支付合同、交付提醒、争议仲裁与审核结果将实时同步在这里。</p>
      </div>
      <div class="notice-head-actions">
        <el-button :loading="markingAll" :disabled="!unreadTotal" @click="readAll">全部标为已读</el-button>
        <el-button :loading="busy" @click="load">刷新</el-button>
      </div>
    </header>

    <el-card>
      <div class="notice-toolbar">
        <div class="seg-switch" role="tablist" aria-label="通知筛选">
          <button
            type="button"
            role="tab"
            class="seg-switch-btn"
            :class="{ 'is-active': !unreadOnly }"
            :aria-selected="!unreadOnly"
            @click="switchTab(false)"
          >全部通知</button>
          <button
            type="button"
            role="tab"
            class="seg-switch-btn"
            :class="{ 'is-active': unreadOnly }"
            :aria-selected="unreadOnly"
            @click="switchTab(true)"
          >
            未读
            <span v-if="unreadTotal > 0" class="notice-badge tabular-nums">{{ unreadTotal > 99 ? '99+' : unreadTotal }}</span>
          </button>
        </div>
      </div>

      <el-alert v-if="loadError" :title="loadError" type="error" :closable="false" style="margin-bottom: 12px">
        <template #default>
          <el-button link type="primary" size="small" @click="load">重试</el-button>
        </template>
      </el-alert>

      <el-skeleton v-if="busy && !rows.length" :rows="5" animated />
      <el-empty v-else-if="!rows.length && !loadError" description="暂无通知" />

      <ul v-else class="notice-list">
        <li
          v-for="row in rows"
          :key="row.id"
          :class="{ unread: !row.readAt }"
          tabindex="0"
          role="button"
          @click="open(row)"
          @keydown.enter.prevent="open(row)"
          @keydown.space.prevent="open(row)"
        >
          <div class="notice-head">
            <span v-if="!row.readAt" class="notice-dot" aria-hidden="true" />
            <el-tag size="small" round :type="NOTIFICATION_TYPE_META[row.type]?.type || 'info'">
              {{ NOTIFICATION_TYPE_META[row.type]?.label || '通知' }}
            </el-tag>
            <strong>{{ row.title }}</strong>
            <span class="notice-time tabular-nums">{{ fmt(row.createdAt) }}</span>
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
  </div>
</template>

<style scoped>
.notice-head-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.notice-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}

.notice-badge {
  display: inline-grid;
  place-items: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: var(--brand, #fe1251);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
}

.notice-list {
  list-style: none;
  margin: 0;
  padding: 0;
}

.notice-list li {
  padding: 15px 12px;
  border-radius: 12px;
  border-bottom: 1px solid var(--line, #f1f1f1);
  cursor: pointer;
  transition: background-color 0.15s ease;
}

.notice-list li:last-child {
  border-bottom: 0;
}

.notice-list li:hover {
  background: #fffafb;
}

.notice-list li.unread strong {
  color: var(--brand, #fe1251);
}

.notice-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--brand, #fe1251);
  flex: none;
}

.notice-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.notice-head strong {
  font-size: 14.5px;
  color: var(--ink-strong, #1d1d1d);
}

.notice-time {
  margin-left: auto;
  font-size: 12px;
  color: var(--subtle, #6f6f6f);
}

.notice-body {
  margin: 7px 0 0;
  font-size: 13px;
  line-height: 1.65;
  color: var(--muted, #595959);
}
</style>
