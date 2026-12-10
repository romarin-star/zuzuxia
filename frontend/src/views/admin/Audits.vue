<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/api/request'
import { ITEM_STATUS_META, REALNAME_STATUS_META, avatarUrl } from '@/utils/constants'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const route = useRoute()
const router = useRouter()

const tab = ref(route.query.tab === 'realnames' ? 'realnames' : 'items')
const counts = ref({ items: 0, realnames: 0 })
const itemRows = ref([])
const itemTotal = ref(0)
const itemPage = ref(1)
const itemStatus = ref('PENDING_REVIEW')
const realRows = ref([])
const realTotal = ref(0)
const realPage = ref(1)
const realStatus = ref('PENDING')
const itemsBusy = ref(false)
const realBusy = ref(false)
const actingKey = ref('')
const failedThumbs = ref(new Set())

const inspectDialog = ref(false)
const inspectLoading = ref(false)
const inspectItem = ref(null)

const thumbOf = (row) => {
  if (!row) return ''
  if (failedThumbs.value.has(row.id)) return itemFallbackArt(row, []) || ''
  if (row.coverImage && !String(row.coverImage).startsWith('/uploads/demo/')) return row.coverImage
  return itemArt(row, []) || itemFallbackArt(row, []) || ''
}

function onThumbError(id) {
  if (failedThumbs.value.has(id)) return
  const next = new Set(failedThumbs.value)
  next.add(id)
  failedThumbs.value = next
}

function onAvatarError(e) {
  const img = e?.target
  if (img && !img.dataset.fallbackApplied) {
    img.dataset.fallbackApplied = '1'
    img.src = avatarUrl('')
  }
}

function formatDateTime(v) {
  if (!v) return '—'
  return String(v).replace('T', ' ').slice(0, 16)
}

function formatMoney(v) {
  const n = Number(v || 0)
  return Number.isFinite(n) ? n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) : '0.00'
}

function emitBadgeRefresh() {
  window.dispatchEvent(new CustomEvent('zuzuxia:admin-badge-refresh'))
}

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

const totalPending = computed(() => (counts.value.items || 0) + (counts.value.realnames || 0))
const itemEmptyText = computed(() => (itemStatus.value === 'PENDING_REVIEW' ? '暂无待审核物品，队列已清空' : '暂无符合条件的物品记录'))
const realEmptyText = computed(() => (realStatus.value === 'PENDING' ? '暂无待审核实名申请，队列已清空' : '暂无符合条件的实名记录'))

const inspectGallery = computed(() => {
  const v = inspectItem.value
  if (!v) return []
  const urls = []
  const push = (u) => {
    const s = String(u || '').trim()
    if (s && !s.startsWith('/uploads/demo/') && !urls.includes(s)) urls.push(s)
  }
  push(v.coverImage)
  if (Array.isArray(v.images)) v.images.forEach(push)
  return urls
})

function switchTab(nextTab) {
  if (tab.value === nextTab) return
  tab.value = nextTab
  router.replace({ path: '/admin/audits', query: { tab: nextTab } })
  load()
}

function setItemStatus(val) {
  if (itemStatus.value === val) return
  itemStatus.value = val
  itemPage.value = 1
  loadItems()
}

function setRealStatus(val) {
  if (realStatus.value === val) return
  realStatus.value = val
  realPage.value = 1
  loadRealnames()
}

async function openInspect(row) {
  inspectItem.value = { ...row }
  inspectDialog.value = true
  inspectLoading.value = true
  try {
    const detail = await request.get('/items/' + row.id, { silent: true })
    if (detail) inspectItem.value = { ...row, ...detail }
  } catch {} finally {
    inspectLoading.value = false
  }
}

async function loadItems() {
  itemsBusy.value = true
  try {
    const data = await request.get('/admin/item-audits', {
      params: { status: itemStatus.value, page: itemPage.value, size: 10 }
    })
    itemRows.value = data.list || []
    itemTotal.value = data.total || 0
    if (!itemRows.value.length && itemPage.value > 1 && itemTotal.value > 0) {
      itemPage.value = Math.max(1, Math.ceil(itemTotal.value / 10))
      return loadItems()
    }
  } catch {} finally {
    itemsBusy.value = false
  }
}

async function loadRealnames() {
  realBusy.value = true
  try {
    const data = await request.get('/admin/realnames', {
      params: { status: realStatus.value, page: realPage.value, size: 10 }
    })
    realRows.value = data.list || []
    realTotal.value = data.total || 0
    if (!realRows.value.length && realPage.value > 1 && realTotal.value > 0) {
      realPage.value = Math.max(1, Math.ceil(realTotal.value / 10))
      return loadRealnames()
    }
  } catch {} finally {
    realBusy.value = false
  }
}

async function loadCounts() {
  try {
    const [a, b] = await Promise.all([
      request.get('/admin/item-audits', { params: { status: 'PENDING_REVIEW', page: 1, size: 1 }, silent: true }),
      request.get('/admin/realnames', { params: { status: 'PENDING', page: 1, size: 1 }, silent: true })
    ])
    counts.value = { items: a.total || 0, realnames: b.total || 0 }
  } catch {}
}

function load() {
  if (tab.value === 'items') loadItems()
  else loadRealnames()
}

function refreshAll() {
  load()
  loadCounts()
}

watch(
  () => route.query.tab,
  (q) => {
    const target = q === 'realnames' ? 'realnames' : 'items'
    if (tab.value !== target) {
      tab.value = target
      load()
    }
  }
)

load()
loadCounts()

onMounted(() => {
  window.addEventListener('zuzuxia:admin-audit-updated', refreshAll)
})
onBeforeUnmount(() => {
  window.removeEventListener('zuzuxia:admin-audit-updated', refreshAll)
})

async function passItem(row) {
  const key = `item-${row.id}`
  if (actingKey.value) return
  try {
    await ElMessageBox.confirm(`确认通过物品「${row.title}」并立即上架？`, '通过审核', { type: 'info' })
  } catch {
    return
  }
  actingKey.value = key
  try {
    await request.put(`/admin/item-audits/${row.id}`, null, { params: { approved: true } })
    ElMessage.success('已通过审核，物品已上架')
    inspectDialog.value = false
    await Promise.all([loadItems(), loadCounts()])
    emitBadgeRefresh()
  } catch {} finally {
    actingKey.value = ''
  }
}

async function rejectItem(row) {
  const key = `item-${row.id}`
  if (actingKey.value) return
  let value
  try {
    ({ value } = await ElMessageBox.prompt('请填写驳回理由（不少于 5 个字，会通过站内信通知出租人）', '驳回物品', {
      inputValidator: (v) => !!v && v.trim().length >= 5,
      inputErrorMessage: '驳回理由不少于 5 个字'
    }))
  } catch {
    return
  }
  actingKey.value = key
  try {
    await request.put(`/admin/item-audits/${row.id}`, null, { params: { approved: false, reason: value.trim() } })
    ElMessage.success('已驳回并通知出租人')
    inspectDialog.value = false
    await Promise.all([loadItems(), loadCounts()])
    emitBadgeRefresh()
  } catch {} finally {
    actingKey.value = ''
  }
}

async function passReal(row) {
  const key = `real-${row.id}`
  if (actingKey.value) return
  try {
    await ElMessageBox.confirm(`确认通过「${row.realName || row.nickname || row.username}」的实名认证？`, '通过实名', { type: 'info' })
  } catch {
    return
  }
  actingKey.value = key
  try {
    await request.put(`/admin/realnames/${row.id}`, null, { params: { approved: true } })
    ElMessage.success('实名认证已通过')
    await Promise.all([loadRealnames(), loadCounts()])
    emitBadgeRefresh()
  } catch {} finally {
    actingKey.value = ''
  }
}

async function rejectReal(row) {
  const key = `real-${row.id}`
  if (actingKey.value) return
  let value
  try {
    ({ value } = await ElMessageBox.prompt('请填写驳回原因（会通知用户核对重提）', '驳回实名', {
      inputValidator: (v) => !!v && v.trim().length > 0,
      inputErrorMessage: '请填写驳回原因'
    }))
  } catch {
    return
  }
  actingKey.value = key
  try {
    await request.put(`/admin/realnames/${row.id}`, null, { params: { approved: false, reason: value.trim() } })
    ElMessage.success('已驳回并通知用户')
    await Promise.all([loadRealnames(), loadCounts()])
    emitBadgeRefresh()
  } catch {} finally {
    actingKey.value = ''
  }
}

const maskId = (v) => (v && v.length > 8 ? v.slice(0, 4) + '**********' + v.slice(-4) : v || '—')
</script>

<template>
  <div class="admin-page-head">
    <div>
      <div class="admin-page-title-row">
        <h1>审核中心</h1>
        <span v-if="totalPending > 0" class="pending-total-pill">{{ totalPending }} 项待处理</span>
        <span v-else class="clear-total-pill">全部已清空</span>
      </div>
      <p class="admin-page-sub">核验新上架物品合规性与用户实名认证资料，审核结果将实时推送至用户站内通知</p>
    </div>
    <div class="admin-head-actions">
      <el-button :loading="itemsBusy || realBusy" @click="refreshAll">
        <el-icon style="margin-right: 4px"><Refresh /></el-icon>刷新队列
      </el-button>
    </div>
  </div>

  <!-- 双队列切换卡片 -->
  <section class="audit-switchers">
    <button
      type="button"
      class="switcher-card"
      :class="{ 'is-active': tab === 'items' }"
      @click="switchTab('items')"
    >
      <span class="switcher-icon switcher-icon--items"><el-icon :size="20"><Box /></el-icon></span>
      <span class="switcher-body">
        <strong>物品上架审核</strong>
        <span>检查图片清晰度、定价合理性与描述合规</span>
      </span>
      <span class="switcher-stat">
        <strong :class="{ 'has-pending': counts.items > 0 }">{{ counts.items }}</strong>
        <i>待审核</i>
      </span>
    </button>

    <button
      type="button"
      class="switcher-card"
      :class="{ 'is-active': tab === 'realnames' }"
      @click="switchTab('realnames')"
    >
      <span class="switcher-icon switcher-icon--real"><el-icon :size="20"><Postcard /></el-icon></span>
      <span class="switcher-body">
        <strong>用户实名审核</strong>
        <span>核验姓名与证件号格式，通过后开放发布与租借</span>
      </span>
      <span class="switcher-stat">
        <strong :class="{ 'has-pending': counts.realnames > 0 }">{{ counts.realnames }}</strong>
        <i>待审核</i>
      </span>
    </button>
  </section>

  <!-- 物品审核队列 -->
  <el-card v-if="tab === 'items'">
    <div class="toolbar">
      <div class="toolbar-left">
        <div class="seg-pills" role="tablist" aria-label="物品审核状态筛选">
          <button
            v-for="o in itemStatusOptions"
            :key="o.value"
            type="button"
            class="seg-pill"
            :class="{ 'is-active': itemStatus === o.value }"
            @click="setItemStatus(o.value)"
          >{{ o.label }}</button>
        </div>
      </div>
      <div class="toolbar-right">
        <span class="queue-count">共 {{ itemTotal }} 条记录</span>
      </div>
    </div>

    <el-table v-loading="itemsBusy" :data="itemRows" :empty-text="itemEmptyText">
      <el-table-column prop="id" label="ID" width="66">
        <template #default="{ row }"><span class="mono-id">#{{ row.id }}</span></template>
      </el-table-column>

      <el-table-column label="待审物品" min-width="230">
        <template #default="{ row }">
          <div class="item-cell">
            <el-image
              v-if="thumbOf(row)"
              class="item-thumb"
              :src="thumbOf(row)"
              :preview-src-list="[thumbOf(row)]"
              preview-teleported
              fit="cover"
              @error="onThumbError(row.id)"
            />
            <div v-else class="item-thumb item-thumb--empty"><el-icon><Goods /></el-icon></div>
            <div class="item-meta">
              <strong>{{ row.title }}</strong>
              <div class="item-tags">
                <span class="soft-pill">{{ row.categoryName || '未分类' }}</span>
                <span class="soft-pill soft-pill--muted soft-pill--loc" :title="row.city || row.location || '未填地点'">{{ row.city || row.location || '未填地点' }}</span>
              </div>
              <p v-if="row.description" class="item-desc-line">{{ row.description }}</p>
            </div>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="出租人" width="96">
        <template #default="{ row }">
          <span class="owner-name">{{ row.ownerNickname || '—' }}</span>
        </template>
      </el-table-column>

      <el-table-column label="租金 / 押金" width="125">
        <template #default="{ row }">
          <div class="price-cell">
            <strong>¥{{ formatMoney(row.dailyPrice) }}<small>/天</small></strong>
            <span>押金 ¥{{ formatMoney(row.deposit) }}</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="状态" width="105">
        <template #default="{ row }">
          <el-tag class="status-tag" size="small" effect="light" :type="ITEM_STATUS_META[row.status]?.type || 'info'">
            {{ ITEM_STATUS_META[row.status]?.label || row.status }}
          </el-tag>
        </template>
      </el-table-column>

      <el-table-column label="驳回理由" min-width="150">
        <template #default="{ row }">
          <span v-if="row.auditReason" class="reject-text">{{ row.auditReason }}</span>
          <span v-else class="muted-dash">—</span>
        </template>
      </el-table-column>

      <el-table-column label="操作" width="190" align="right">
        <template #default="{ row }">
          <div class="ops">
            <el-button size="small" plain @click="openInspect(row)">预览</el-button>
            <template v-if="row.status === 'PENDING_REVIEW'">
              <el-button size="small" type="success" :loading="actingKey === `item-${row.id}`" :disabled="!!actingKey" @click="passItem(row)">通过</el-button>
              <el-button size="small" type="danger" plain :disabled="!!actingKey" @click="rejectItem(row)">驳回</el-button>
            </template>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-if="itemTotal > 10"
      v-model:current-page="itemPage"
      :page-size="10"
      :total="itemTotal"
      layout="total, prev, pager, next"
      @current-change="loadItems"
    />
  </el-card>

  <!-- 实名审核队列 -->
  <el-card v-else>
    <div class="toolbar">
      <div class="toolbar-left">
        <div class="seg-pills" role="tablist" aria-label="实名审核状态筛选">
          <button
            v-for="o in realStatusOptions"
            :key="o.value"
            type="button"
            class="seg-pill"
            :class="{ 'is-active': realStatus === o.value }"
            @click="setRealStatus(o.value)"
          >{{ o.label }}</button>
        </div>
      </div>
      <div class="toolbar-right">
        <span class="queue-count">共 {{ realTotal }} 条记录</span>
      </div>
    </div>

    <el-table v-loading="realBusy" :data="realRows" :empty-text="realEmptyText">
      <el-table-column prop="id" label="ID" width="66">
        <template #default="{ row }"><span class="mono-id">#{{ row.id }}</span></template>
      </el-table-column>

      <el-table-column label="申请账号" min-width="190">
        <template #default="{ row }">
          <div class="user-cell">
            <img
              class="user-avatar"
              :src="avatarUrl(row.avatar)"
              :alt="row.nickname || row.username"
              @error="onAvatarError"
            />
            <div class="user-meta">
              <strong>{{ row.nickname || row.username }}</strong>
              <span>@{{ row.username }}</span>
            </div>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="实名姓名" width="120">
        <template #default="{ row }">
          <strong class="real-name">{{ row.realName || '—' }}</strong>
        </template>
      </el-table-column>

      <el-table-column label="证件号（脱敏）" min-width="200">
        <template #default="{ row }">
          <span class="idcard-pill">{{ maskId(row.idCard) }}</span>
        </template>
      </el-table-column>

      <el-table-column label="提交时间" width="150">
        <template #default="{ row }">
          <span class="date-cell">{{ formatDateTime(row.realnameAt || row.createdAt) }}</span>
        </template>
      </el-table-column>

      <el-table-column label="状态" width="105">
        <template #default="{ row }">
          <el-tag class="status-tag" size="small" effect="light" :type="REALNAME_STATUS_META[row.realnameStatus]?.type || 'info'">
            {{ REALNAME_STATUS_META[row.realnameStatus]?.label || row.realnameStatus }}
          </el-tag>
        </template>
      </el-table-column>

      <el-table-column label="驳回原因" min-width="150">
        <template #default="{ row }">
          <span v-if="row.realnameReason" class="reject-text">{{ row.realnameReason }}</span>
          <span v-else class="muted-dash">—</span>
        </template>
      </el-table-column>

      <el-table-column label="操作" width="146" align="right">
        <template #default="{ row }">
          <div v-if="row.realnameStatus === 'PENDING'" class="ops">
            <el-button size="small" type="success" :loading="actingKey === `real-${row.id}`" :disabled="!!actingKey" @click="passReal(row)">通过</el-button>
            <el-button size="small" type="danger" plain :disabled="!!actingKey" @click="rejectReal(row)">驳回</el-button>
          </div>
          <span v-else class="muted-dash">—</span>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-if="realTotal > 10"
      v-model:current-page="realPage"
      :page-size="10"
      :total="realTotal"
      layout="total, prev, pager, next"
      @current-change="loadRealnames"
    />
  </el-card>

  <!-- 物品审阅预览弹窗 -->
  <el-dialog v-model="inspectDialog" title="待审物品详情核验" width="min(640px, 95vw)" class="admin-dialog">
    <div v-if="inspectItem" v-loading="inspectLoading" class="inspect-body">
      <div v-if="inspectGallery.length" class="inspect-gallery">
        <el-image
          v-for="(src, idx) in inspectGallery"
          :key="src"
          :src="src"
          :preview-src-list="inspectGallery"
          :initial-index="idx"
          preview-teleported
          fit="cover"
          class="inspect-img"
        />
      </div>

      <div class="inspect-head">
        <h3>{{ inspectItem.title }}</h3>
        <el-tag class="status-tag" size="small" :type="ITEM_STATUS_META[inspectItem.status]?.type || 'info'">
          {{ ITEM_STATUS_META[inspectItem.status]?.label || inspectItem.status }}
        </el-tag>
      </div>

      <div class="inspect-meta-grid">
        <div><label>所属分类</label><span>{{ inspectItem.categoryName || '未分类' }}</span></div>
        <div><label>出租人</label><span>{{ inspectItem.ownerNickname || '—' }}</span></div>
        <div><label>日租金</label><strong>¥{{ formatMoney(inspectItem.dailyPrice) }} / 天</strong></div>
        <div><label>押金</label><strong>¥{{ formatMoney(inspectItem.deposit) }}</strong></div>
        <div class="full"><label>所在地点</label><span>{{ inspectItem.address || inspectItem.location || inspectItem.city || '—' }}</span></div>
        <div class="full"><label>详细描述</label><p>{{ inspectItem.description || '暂无描述' }}</p></div>
      </div>

      <div v-if="inspectItem.status === 'PENDING_REVIEW'" class="inspect-footer">
        <el-button type="danger" plain :disabled="!!actingKey" @click="rejectItem(inspectItem)">驳回申请</el-button>
        <el-button type="success" :loading="actingKey === `item-${inspectItem.id}`" :disabled="!!actingKey" @click="passItem(inspectItem)">通过并立即上架</el-button>
      </div>
    </div>
  </el-dialog>
</template>

<style scoped>
.pending-total-pill {
  display: inline-flex;
  align-items: center;
  height: 24px;
  padding: 0 10px;
  border-radius: 999px;
  background: var(--brand-soft);
  color: var(--brand-deep);
  font-size: 12px;
  font-weight: 700;
}

.clear-total-pill {
  display: inline-flex;
  align-items: center;
  height: 24px;
  padding: 0 10px;
  border-radius: 999px;
  background: var(--tone-emerald-bg);
  color: #059669;
  font-size: 12px;
  font-weight: 700;
}

/* ── 顶部双队列切换卡 ── */
.audit-switchers {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 18px;
}

.switcher-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 18px 20px;
  border-radius: 16px;
  border: 1.5px solid var(--line);
  background: #fff;
  box-shadow: var(--shadow-card);
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.16s ease;
}

.switcher-card:hover {
  border-color: #cbd5e1;
  transform: translateY(-1px);
}

.switcher-card.is-active {
  border-color: var(--brand);
  background: linear-gradient(90deg, #fff6f8 0%, #ffffff 55%);
  box-shadow: 0 6px 20px -6px rgba(254, 18, 81, 0.16);
}

.switcher-icon {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  display: grid;
  place-items: center;
  flex: none;
}

.switcher-icon--items { background: var(--tone-amber-bg); color: #d97706; }
.switcher-icon--real { background: var(--tone-indigo-bg); color: var(--tone-indigo); }

.switcher-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.switcher-body strong {
  font-size: 15px;
  font-weight: 800;
  color: var(--ink);
}

.switcher-body span {
  font-size: 12.5px;
  color: var(--subtle);
}

.switcher-stat {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  flex: none;
}

.switcher-stat strong {
  font-family: var(--font-display);
  font-size: 26px;
  font-weight: 900;
  line-height: 1.1;
  color: var(--subtle);
  font-variant-numeric: tabular-nums;
}

.switcher-stat strong.has-pending {
  color: var(--brand);
}

.switcher-stat i {
  font-style: normal;
  font-size: 11px;
  font-weight: 600;
  color: var(--subtle);
}

.queue-count {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--subtle);
}

.mono-id {
  font-family: var(--font-mono);
  font-size: 12px;
  font-weight: 700;
  color: var(--subtle);
}

.item-cell {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}

.item-thumb {
  width: 56px;
  height: 56px;
  border-radius: 11px;
  border: 1px solid var(--line);
  background: #f4f6f9;
  flex: none;
  overflow: hidden;
}

.item-thumb--empty {
  display: grid;
  place-items: center;
  color: var(--subtle);
}

.item-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.item-meta strong {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink);
}

.item-tags {
  display: flex;
  gap: 5px;
  flex-wrap: wrap;
}

.soft-pill {
  display: inline-flex;
  align-items: center;
  height: 19px;
  padding: 0 7px;
  border-radius: 5px;
  background: var(--brand-soft);
  color: var(--brand-deep);
  font-size: 11px;
  font-weight: 600;
}

.soft-pill--muted {
  background: #f1f4f9;
  color: var(--muted);
}

.soft-pill--loc {
  display: inline-block;
  max-width: 140px;
  line-height: 19px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.item-desc-line {
  margin: 0;
  font-size: 12px;
  color: var(--subtle);
  display: -webkit-box;
  -webkit-line-clamp: 1;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.owner-name {
  font-weight: 600;
  color: var(--ink);
}

.price-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-variant-numeric: tabular-nums;
}

.price-cell strong {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink);
}

.price-cell strong small {
  font-size: 11px;
  font-weight: 500;
  color: var(--subtle);
}

.price-cell span {
  font-size: 11.5px;
  color: var(--subtle);
}

.user-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.user-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  object-fit: cover;
  background: #fff;
  border: 1.5px solid var(--line);
  display: block;
  flex: none;
}

.user-meta {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.user-meta strong {
  font-size: 13.5px;
  color: var(--ink);
}

.user-meta span {
  font-size: 12px;
  color: var(--subtle);
}

.real-name {
  font-size: 13.5px;
  color: var(--ink);
}

.idcard-pill {
  display: inline-flex;
  align-items: center;
  padding: 3px 9px;
  border-radius: 7px;
  background: #f4f6f9;
  border: 1px solid var(--line);
  font-family: var(--font-mono);
  font-size: 12px;
  color: #334155;
}

.date-cell {
  font-size: 12.5px;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
}

.reject-text {
  font-size: 12.5px;
  color: #dc2626;
}

.muted-dash {
  color: #cbd5e1;
}

.ops {
  display: inline-flex;
  gap: 6px;
  justify-content: flex-end;
}

/* ── 审核预览弹窗 ── */
.inspect-gallery {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
  gap: 10px;
  margin-bottom: 16px;
}

.inspect-img {
  width: 100%;
  aspect-ratio: 4 / 3;
  border-radius: 12px;
  border: 1px solid #eaedf2;
  background: #f4f6f9;
  overflow: hidden;
}

.inspect-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 14px;
}

.inspect-head h3 {
  margin: 0;
  font-size: 17px;
  font-weight: 800;
  color: #181c25;
}

.inspect-meta-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px 16px;
  padding: 14px 16px;
  border-radius: 14px;
  background: #f8f9fc;
  border: 1px solid #eaedf2;
}

.inspect-meta-grid > div {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.inspect-meta-grid > div.full {
  grid-column: 1 / -1;
}

.inspect-meta-grid label {
  font-size: 11.5px;
  font-weight: 700;
  color: #8892a6;
}

.inspect-meta-grid span,
.inspect-meta-grid strong {
  font-size: 13.5px;
  color: #181c25;
}

.inspect-meta-grid p {
  margin: 0;
  font-size: 13px;
  color: #475063;
  line-height: 1.65;
  white-space: pre-wrap;
}

.inspect-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid #eaedf2;
}

@media (max-width: 780px) {
  .audit-switchers,
  .inspect-meta-grid {
    grid-template-columns: 1fr;
  }
}
</style>
