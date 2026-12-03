<script setup>
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/api/request'
import { ITEM_STATUS_META, REALNAME_STATUS_META } from '@/utils/constants'
import { itemArt } from '@/utils/storefront'
import { useUserStore } from '@/stores/user'

const tab = ref('items')
const counts = ref({ items: 0, realnames: 0 })
const itemRows = ref([])
const itemTotal = ref(0)
const itemPage = ref(1)
const itemStatus = ref('PENDING_REVIEW')
const realRows = ref([])
const realTotal = ref(0)
const realPage = ref(1)
const realStatus = ref('PENDING')
const busy = ref(false)
const userStore = useUserStore()
const thumbOf = (row) => row.coverImage || itemArt(row, []) || ''

const itemStatusOptions = [
  { value: 'PENDING_REVIEW', label: '待审核' },
  { value: 'REJECTED_APPROVAL', label: '已驳回' },
  { value: 'ON_SHELF', label: '已上架' },
  { value: 'ALL', label: '全部' }
]
const realStatusOptions = [
  { value: 'PENDING', label: '待审核' },
  { value: 'REJECTED', label: '已驳回' },
  { value: 'APPROVED', label: '已通过' },
  { value: 'ALL', label: '全部' }
]

async function loadItems() {
  busy.value = true
  try {
    const data = await request.get('/admin/item-audits', { params: { status: itemStatus.value, page: itemPage.value, size: 10 } })
    itemRows.value = data.list || []
    itemTotal.value = data.total || 0
  } finally { busy.value = false }
}

async function loadRealnames() {
  busy.value = true
  try {
    const data = await request.get('/admin/realnames', { params: { status: realStatus.value, page: realPage.value, size: 10 } })
    realRows.value = data.list || []
    realTotal.value = data.total || 0
  } finally { busy.value = false }
}

async function loadCounts() {
  try {
    const [a, b] = await Promise.all([
      request.get('/admin/item-audits', { params: { status: 'PENDING_REVIEW', page: 1, size: 1 } }),
      request.get('/admin/realnames', { params: { status: 'PENDING', page: 1, size: 1 } })
    ])
    counts.value = { items: a.total || 0, realnames: b.total || 0 }
  } catch {}
}

function load() {
  if (tab.value === 'items') loadItems()
  else loadRealnames()
}
load()
loadCounts()

async function passItem(row) {
  await request.put(`/admin/item-audits/${row.id}`, null, { params: { approved: true } })
  ElMessage.success('已通过审核，物品已上架')
  loadItems(); loadCounts()
}

async function rejectItem(row) {
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回理由（不少于 5 个字，会通知出租人）', '驳回物品', {
      inputValidator: (v) => !!v && v.trim().length >= 5
    })
    await request.put(`/admin/item-audits/${row.id}`, null, { params: { approved: false, reason: value.trim() } })
    ElMessage.success('已驳回')
    loadItems(); loadCounts()
  } catch {}
}

async function passReal(row) {
  await request.put(`/admin/realnames/${row.id}`, null, { params: { approved: true } })
  ElMessage.success('实名已通过')
  loadRealnames(); loadCounts()
}

async function rejectReal(row) {
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回原因（会通知用户）', '驳回实名', {
      inputValidator: (v) => !!v && v.trim().length > 0
    })
    await request.put(`/admin/realnames/${row.id}`, null, { params: { approved: false, reason: value.trim() } })
    ElMessage.success('已驳回')
    loadRealnames(); loadCounts()
  } catch {}
}

const maskId = (v) => (v && v.length > 8 ? v.slice(0, 4) + '**********' + v.slice(-4) : v || '—')
</script>

<template>
  <h1>审核中心</h1>
  <p class="muted">物品发布后需审核通过才会在「全部物品」页展示；实名认证通过后才能发布与申请。</p>

  <el-card>
    <el-tabs v-model="tab" @tab-change="load">
      <el-tab-pane :label="`物品审核（${counts.items}）`" name="items">
        <div class="toolbar">
          <el-select v-model="itemStatus" @change="itemPage = 1; loadItems()">
            <el-option v-for="o in itemStatusOptions" :key="o.value" :value="o.value" :label="o.label" />
          </el-select>
          <el-button @click="loadItems">刷新</el-button>
        </div>
        <el-table v-loading="busy" :data="itemRows" empty-text="没有待处理的物品">
          <el-table-column prop="id" label="编号" width="80" />
          <el-table-column label="物品" min-width="240">
            <template #default="{ row }">
              <div class="item-cell">
                <img class="item-thumb" :src="thumbOf(row)" :alt="row.title" />
                <div class="item-meta">
                  <strong>{{ row.title }}</strong>
                  <span class="muted">
                    {{ row.categoryName || '未分类' }} · 押金 ¥{{ row.deposit }} · {{ row.location || '地点未填' }}
                  </span>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="ownerNickname" label="出租人" width="120" />
          <el-table-column label="日租金" width="110">
            <template #default="{ row }">¥{{ row.dailyPrice }} / 天</template>
          </el-table-column>
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag size="small" :type="ITEM_STATUS_META[row.status]?.type || 'info'">{{ ITEM_STATUS_META[row.status]?.label || row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="auditReason" label="驳回理由" min-width="180" />
          <el-table-column label="操作" width="170">
            <template #default="{ row }">
              <div v-if="row.status === 'PENDING_REVIEW'" class="ops">
                <el-button link type="success" @click="passItem(row)">通过</el-button>
                <el-button link type="danger" @click="rejectItem(row)">驳回</el-button>
              </div>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination v-if="itemTotal > 10" v-model:current-page="itemPage" :page-size="10" :total="itemTotal" layout="prev,pager,next,total" @current-change="loadItems" />
      </el-tab-pane>

      <el-tab-pane :label="`实名审核（${counts.realnames}）`" name="realnames">
        <div class="toolbar">
          <el-select v-model="realStatus" @change="realPage = 1; loadRealnames()">
            <el-option v-for="o in realStatusOptions" :key="o.value" :value="o.value" :label="o.label" />
          </el-select>
          <el-button @click="loadRealnames">刷新</el-button>
        </div>
        <el-table v-loading="busy" :data="realRows" empty-text="没有待处理的实名申请">
          <el-table-column prop="id" label="编号" width="80" />
          <el-table-column prop="username" label="用户名" width="140" />
          <el-table-column prop="nickname" label="昵称" width="120" />
          <el-table-column prop="realName" label="姓名" width="110" />
          <el-table-column label="证件号" min-width="200">
            <template #default="{ row }">{{ maskId(row.idCard) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag size="small" :type="REALNAME_STATUS_META[row.realnameStatus]?.type || 'info'">{{ REALNAME_STATUS_META[row.realnameStatus]?.label || row.realnameStatus }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="realnameReason" label="驳回原因" min-width="160" />
          <el-table-column label="操作" width="170">
            <template #default="{ row }">
              <div v-if="row.realnameStatus === 'PENDING'" class="ops">
                <el-button link type="success" @click="passReal(row)">通过</el-button>
                <el-button link type="danger" @click="rejectReal(row)">驳回</el-button>
              </div>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination v-if="realTotal > 10" v-model:current-page="realPage" :page-size="10" :total="realTotal" layout="prev,pager,next,total" @current-change="loadRealnames" />
      </el-tab-pane>
    </el-tabs>
  </el-card>
</template>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
}
.toolbar .el-select {
  width: 180px;
}
.item-cell{display:flex;align-items:center;gap:10px}
.item-thumb{width:40px;height:40px;border-radius:8px;object-fit:contain;background:var(--surface,#f7f7f7);flex:none}
.item-meta{display:flex;flex-direction:column;gap:2px;min-width:0}
.item-meta strong{font-size:13.5px;font-weight:600}
.item-meta span{font-size:12px}
.ops{display:flex;gap:12px}
</style>
