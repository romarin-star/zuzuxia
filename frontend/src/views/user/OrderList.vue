<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import request from '@/api/request'
import { chatApi } from '@/api/chat'
import { toggleShelf, updateRentalMode } from '@/api/item'
import { createStream } from '@/api/stream'
import { useUserStore } from '@/stores/user'
import { useFollowsStore } from '@/stores/follows'
import {
  ORDER_STATUS_META,
  ORDER_ACTION_LABEL,
  RENTAL_MODE,
  RENTAL_MODE_META,
  orderTone,
  avatarUrl,
  formatFullAddress
} from '@/utils/constants'
import { orderActions } from '@/utils/rental'
import { itemArt, itemFallbackArt } from '@/utils/storefront'
import OrderActionDialog from '@/components/OrderActionDialog.vue'
import { ElMessage, ElMessageBox } from 'element-plus'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const follows = useFollowsStore()

const rows = ref([])
const total = ref(0)
const myItems = ref([])
const listingBusyId = ref(null)
const busy = ref(false)
const loadError = ref('')
const acting = ref(false)
const actionDialog = reactive({
  open: false,
  action: '',
  row: null,
  payload: {}
})
const contactBusyId = ref(null)
const failedThumbs = ref(new Set())
let loadSeq = 0
let unmounted = false

const summary = reactive({
  all: 0,
  counts: {},
  rentedTotal: 0,
  lentTotal: 0,
  disputeTotal: 0
})

const query = reactive({
  type: route.query.type === 'lent' ? 'lent' : 'rented',
  status: '',
  keyword: '',
  page: 1,
  size: 10
})

/** 我发布且当前已上架/待审核、尚未被租出的物品（上架即显示在「我出租的」） */
const listedItems = computed(() =>
  myItems.value.filter(
    (it) => (it.status === 'ON_SHELF' || it.status === 'PENDING_REVIEW') && !it.rented
  )
)

const filteredListedItems = computed(() => {
  const kw = String(query.keyword || '').trim().toLowerCase()
  if (!kw) return listedItems.value
  return listedItems.value.filter((it) =>
    [it.title, it.location, it.address, it.categoryName]
      .filter(Boolean)
      .some((v) => String(v).toLowerCase().includes(kw))
  )
})

const visibleListedItems = computed(() => {
  if (query.type !== 'lent') return []
  // 待出租物品仅在「待出租」专属标签页展示，避免订单取消恢复上架后在「全部」订单里凭空多出一张卡片
  if (query.status === 'LISTING') return filteredListedItems.value
  return []
})

const visibleOrders = computed(() => {
  if (query.type === 'lent' && query.status === 'LISTING') return []
  return rows.value
})

const lentBadgeTotal = computed(() => summary.lentTotal || 0)

/** 状态导航栏（与数据库 orders.status 一一对应；我出租的额外提供「待出租」展示已上架物品） */
const statusTabs = computed(() => {
  const c = summary.counts || {}
  const sum = (...keys) => keys.reduce((acc, k) => acc + (Number(c[k]) || 0), 0)
  const listingCount = listedItems.value.length
  const base = [
    { key: '', label: '全部', count: summary.all || 0 }
  ]
  if (query.type === 'lent') {
    base.push({ key: 'LISTING', label: '待出租', count: listingCount })
  }
  return [
    ...base,
    { key: 'RESERVED', label: '待支付', count: sum('RESERVED') },
    { key: 'PAID', label: '待送达', count: sum('PAID') },
    { key: 'RENTING', label: '租用中', count: sum('RENTING') },
    { key: 'RETURNING', label: '待验收', count: sum('RETURNING') },
    { key: 'FINISHED', label: '已完成', count: sum('FINISHED') },
    { key: 'DISPUTE_ALL', label: '争议仲裁', count: Number(summary.disputeTotal) || sum('DISPUTED') },
    { key: 'OVERDUE', label: '已逾期', count: sum('OVERDUE') },
    { key: 'CANCELLED,REJECTED', label: '已关闭', count: sum('CANCELLED', 'REJECTED') }
  ]
})

const PRIMARY_ACTIONS = new Set(['pay', 'deliver', 'return', 'finish'])

const ACTION_SUCCESS_TEXT = {
  pay: '支付成功，电子租赁合同已发送，等待出租人及时交付',
  deliver: '已确认送达，订单进入「租用中」',
  return: '已确认归还，等待出租方检查物品状态',
  finish: '已确认物品完好，费用与押金已自动结算',
  cancel: '订单已取消',
  dispute: '已登记损坏争议，等待平台介入处理'
}

function statusHint(row) {
  const isOwner = Number(row.ownerId) === Number(user.userInfo?.id)
  switch (row.status) {
    case 'RESERVED': return isOwner ? '对方已下单并冻结押金，等待对方支付租金后准备交付' : '押金已冻结，请在 2 小时内完成支付（支付后自动发送电子租赁合同）'
    case 'PAID':
      if (Number(row.liveDeliveryOverdueDays) > 0) {
        return isOwner
          ? `已逾期交货 ${row.liveDeliveryOverdueDays} 天，请尽快送达并点击「已送达」`
          : `出租方已逾期 ${row.liveDeliveryOverdueDays} 天未送达，平台已发送警告`
      }
      return isOwner ? '对方已支付，电子合同已生效，请及时交付并点击「已送达」' : '已支付，电子合同已生效，等待出租人及时交付'
    case 'RENTING': return isOwner ? '物品租用中，归还后等待租用人点击「已归还」' : '物品使用中，归还物品后请点击「已归还」（提前归还不退租金）'
    case 'RETURNING':
      if (Number(row.returnOverdueDays) > 0) {
        return isOwner
          ? `对方已确认逾期 ${row.returnOverdueDays} 天归还，请检查物品状态；点击「确认完好」后将自动追加逾期费用 ¥${Number(row.returnOverdueFee || 0).toFixed(2)}`
          : `您已确认逾期 ${row.returnOverdueDays} 天归还，出租方确认物品完好后将自动追加费用 ¥${Number(row.returnOverdueFee || 0).toFixed(2)}`
      }
      return isOwner ? '租用人已确认归还，请检查物品状态后点击「确认完好」或「登记损坏」' : '您已确认归还，等待出租方检查物品状态并退还押金'
    case 'OVERDUE': return isOwner ? '已超过约定归还日期，请提醒对方尽快归还' : '已超过约定归还日期，请尽快归还并点击「已归还」'
    case 'DISPUTED': {
      const ded = Number(row.deductedAmount || 0)
      return ded > 0
        ? `平台争议仲裁中，已累计定损扣赔押金 ¥${ded.toFixed(2)}，等待最终结单`
        : '订单争议仲裁处理中，平台管理员正在核查并向双方同步进展'
    }
    case 'FINISHED':
      if (row.disputeReason) {
        return row.finishRemark ? `平台已仲裁结单：${row.finishRemark}` : '平台已完成争议仲裁结单，可查看详情了解赔付与退押明细'
      }
      return row.reviewed ? '交易已完成，双方可随时查看记录' : '交易已完成，快给对方写一条评价吧'
    case 'REJECTED': return row.rejectReason ? `关闭原因：${row.rejectReason}` : '订单已关闭'
    case 'CANCELLED': return row.cancelReason ? `取消原因：${row.cancelReason}` : '订单已取消'
    default: return ''
  }
}

function counterpart(row) {
  const myId = Number(user.userInfo?.id)
  const isOwner = myId > 0 ? Number(row.ownerId) === myId : query.type === 'lent'
  return {
    id: isOwner ? row.renterId : row.ownerId,
    name: isOwner ? row.renterNickname : row.ownerNickname,
    avatar: avatarUrl(isOwner ? row.renterAvatar : row.ownerAvatar),
    roleLabel: isOwner ? '租用人' : '出租人'
  }
}

function thumbOf(row) {
  const stub = {
    id: row.itemId,
    title: row.itemTitle,
    coverImage: row.itemFirstImage || row.coverImage,
    categoryId: row.itemCategoryId,
    categoryName: row.itemCategoryName
  }
  if (failedThumbs.value.has(row.id)) return itemFallbackArt(stub)
  return itemArt(stub) || itemFallbackArt(stub)
}

function listingThumbOf(item) {
  const key = `item-${item.id}`
  if (failedThumbs.value.has(key)) return itemFallbackArt(item)
  return itemArt(item) || itemFallbackArt(item)
}

function onThumbError(id) {
  if (failedThumbs.value.has(id)) return
  const next = new Set(failedThumbs.value)
  next.add(id)
  failedThumbs.value = next
}

function formatTime(raw) {
  if (!raw) return ''
  return String(raw).slice(0, 16).replace('T', ' ')
}

function orderAddressText(row) {
  if (!row) return ''
  return (
    row.deliveryFullAddress ||
    formatFullAddress(row.deliveryRegion, row.deliveryAddress) ||
    row.itemAddress ||
    row.itemLocation ||
    ''
  )
}

async function copyOrderAddress(row) {
  const parts = [
    row.deliveryReceiver || row.ownerNickname,
    row.deliveryPhone,
    orderAddressText(row)
  ].filter(Boolean)
  const text = parts.join(' ')
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('地址已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

function shortNo(no) {
  if (!no) return ''
  return no.length > 14 ? `${no.slice(0, 6)}…${no.slice(-6)}` : no
}

async function loadSummary(seq) {
  try {
    const data = await request.get('/orders/summary', { params: { type: query.type }, silent: true })
    if (seq !== loadSeq) return
    if (data) {
      summary.all = data.all || 0
      summary.counts = data.counts || {}
      summary.rentedTotal = data.rentedTotal || 0
      summary.lentTotal = data.lentTotal || 0
      summary.disputeTotal = data.disputeTotal || 0
    }
  } catch {}
}

async function loadMyItems(seq) {
  try {
    const data = await request.get('/items/mine', { params: { page: 1, size: 100 }, silent: true })
    if (seq !== loadSeq) return
    myItems.value = Array.isArray(data?.list) ? data.list : []
  } catch {}
}

async function load({ silent = false } = {}) {
  const seq = ++loadSeq
  if (!silent) {
    busy.value = true
    loadError.value = ''
  }
  const listingOnly = query.type === 'lent' && query.status === 'LISTING'
  const reqParams = { ...query }
  if (reqParams.status === 'DISPUTE_ALL') {
    delete reqParams.status
    reqParams.disputedOnly = 'true'
  }
  try {
    const [listRes] = await Promise.all([
      listingOnly ? Promise.resolve({ list: [], total: 0 }) : request.get('/orders', { params: reqParams, silent }),
      loadSummary(seq),
      loadMyItems(seq)
    ])
    if (seq !== loadSeq) return
    rows.value = listRes?.list || []
    total.value = listRes?.total || 0
    loadError.value = ''
  } catch (e) {
    if (seq === loadSeq && !silent) {
      loadError.value = e?.message || '订单加载失败，请重试'
    }
  } finally {
    if (seq === loadSeq && !silent) busy.value = false
  }
}

async function toggleListingRentalMode(item) {
  if (listingBusyId.value === item.id) return
  const nextMode = item.rentalMode === RENTAL_MODE.ONE_TIME ? RENTAL_MODE.LONG_TERM : RENTAL_MODE.ONE_TIME
  listingBusyId.value = item.id
  try {
    await updateRentalMode(item.id, nextMode)
    item.rentalMode = nextMode
    ElMessage.success(
      nextMode === RENTAL_MODE.ONE_TIME
        ? '已切换为一次租赁（租用归还后将自动下架）'
        : '已切换为长期租赁（租用归还后将恢复待出租）'
    )
  } catch {} finally {
    listingBusyId.value = null
  }
}

async function offShelfListing(item) {
  if (listingBusyId.value === item.id) return
  try {
    await ElMessageBox.confirm(`确认下架「${item.title}」？下架后将不再在物品大厅展示，随时可在「我的发布」重新上架。`, '下架物品', {
      confirmButtonText: '确认下架',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  listingBusyId.value = item.id
  try {
    await toggleShelf(item.id, false)
    ElMessage.success('物品已下架')
    await load()
  } catch {} finally {
    listingBusyId.value = null
  }
}

function switchRole(nextType) {
  if (query.type === nextType) return
  query.type = nextType
  query.status = ''
  query.page = 1
  load()
}

function switchTab(statusKey) {
  query.status = statusKey
  query.page = 1
  load()
}

function submitSearch() {
  query.page = 1
  load()
}

function act(row, action) {
  if (acting.value) return
  const peer = counterpart(row)
  actionDialog.row = row
  actionDialog.action = action
  actionDialog.payload = {
    ...row,
    itemThumb: thumbOf(row),
    peerName: peer.name,
    peerRole: peer.roleLabel
  }
  actionDialog.open = true
}

async function confirmOrderAction({ reason = '' } = {}) {
  const row = actionDialog.row
  const action = actionDialog.action
  if (!row || !action || acting.value) return
  acting.value = true
  try {
    await request.put(`/orders/${row.id}/${action}`, null, { params: { reason } })
    actionDialog.open = false
    ElMessage.success(ACTION_SUCCESS_TEXT[action] || '操作成功')
    // 交易/状态变更后立即同步刷新列表、角标计数与钱包余额
    await Promise.all([load(), user.fetchMe().catch(() => {})])
  } catch {} finally {
    acting.value = false
  }
}

function goDetail(row, { focusReview = false } = {}) {
  if (!row?.id) return
  router.push(focusReview ? { path: `/orders/${row.id}`, hash: '#review' } : `/orders/${row.id}`)
}

async function contactPeer(row) {
  if (contactBusyId.value != null) return
  const peer = counterpart(row)
  if (!peer.id || Number(peer.id) === Number(user.userInfo?.id)) return
  contactBusyId.value = row.id
  try {
    const conv = await chatApi.openConversation(peer.id, row.itemId)
    router.push({ path: '/messages', query: { convId: conv.id } })
  } catch {} finally {
    contactBusyId.value = null
  }
}

/** 兼容旧链接 /orders?orderId=123，直接跳转独立订单详情页 */
function redirectLegacyOrderQuery() {
  const oid = Number(route.query.orderId)
  if (oid > 0) {
    router.replace(`/orders/${oid}`)
    return true
  }
  return false
}

let stream = null
function onFocusRefresh() {
  load({ silent: true })
  user.fetchMe().catch(() => {})
}
function onVisibilityChange() {
  if (!document.hidden) onFocusRefresh()
}

onMounted(async () => {
  if (redirectLegacyOrderQuery()) return
  await load()
  if (unmounted) return

  // 订阅 SSE：任意一方完成支付、送达、归还、验收或物品上架状态变动，订单中心立即自动刷新
  stream = createStream({
    onEvent(name, data) {
      if (name !== 'order' && name !== 'item_audit') return
      const uid = Number(user.userInfo?.id)
      if (!uid || Number(data?.ownerId) === uid || Number(data?.renterId) === uid) {
        load({ silent: true })
        user.fetchMe().catch(() => {})
      }
    }
  })

  window.addEventListener('focus', onFocusRefresh)
  document.addEventListener('visibilitychange', onVisibilityChange)
})

onBeforeUnmount(() => {
  unmounted = true
  if (stream) {
    stream.close()
    stream = null
  }
  window.removeEventListener('focus', onFocusRefresh)
  document.removeEventListener('visibilitychange', onVisibilityChange)
})

watch(() => route.query.orderId, () => {
  redirectLegacyOrderQuery()
})

watch(() => route.query.type, (next) => {
  const target = next === 'lent' ? 'lent' : next === 'rented' ? 'rented' : null
  if (target && target !== query.type) {
    switchRole(target)
  }
})
</script>

<template>
  <div class="xy-orders">
    <!-- 顶部栏：角色切换 + 搜索 -->
    <header class="xy-head">
      <div class="xy-head-left">
        <h1>订单中心</h1>
        <div class="xy-role-switch" role="tablist" aria-label="订单身份">
          <button
            type="button"
            role="tab"
            :aria-selected="query.type === 'rented'"
            class="xy-role-btn"
            :class="{ 'is-active': query.type === 'rented' }"
            @click="switchRole('rented')"
          >
            我租到的
            <span class="xy-role-num">{{ summary.rentedTotal }}</span>
          </button>
          <button
            type="button"
            role="tab"
            :aria-selected="query.type === 'lent'"
            class="xy-role-btn"
            :class="{ 'is-active': query.type === 'lent' }"
            @click="switchRole('lent')"
          >
            我出租的
            <span class="xy-role-num">{{ lentBadgeTotal }}</span>
          </button>
        </div>
      </div>

      <form class="xy-search" @submit.prevent="submitSearch">
        <el-input
          v-model="query.keyword"
          placeholder="搜索物品名称或订单号"
          clearable
          @clear="submitSearch"
        >
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button type="primary" native-type="submit">搜索</el-button>
        <el-button :loading="busy" @click="load()">刷新</el-button>
      </form>
    </header>

    <!-- 闲鱼风格状态标签条 -->
    <nav class="xy-tabs" aria-label="订单状态筛选">
      <button
        v-for="tab in statusTabs"
        :key="tab.key"
        type="button"
        class="xy-tab"
        :class="{ 'is-active': query.status === tab.key }"
        @click="switchTab(tab.key)"
      >
        <span>{{ tab.label }}</span>
        <span v-if="tab.count > 0" class="xy-tab-count">{{ tab.count > 99 ? '99+' : tab.count }}</span>
      </button>
    </nav>

    <!-- 订单卡片列表 -->
    <el-alert v-if="loadError" :title="loadError" type="error" :closable="false" style="margin-bottom: 12px">
      <template #default>
        <el-button link type="primary" size="small" @click="load()">重试</el-button>
      </template>
    </el-alert>
    <div v-loading="busy" class="xy-list">
      <div v-if="!busy && !visibleOrders.length && !visibleListedItems.length && !loadError" class="xy-empty">
        <el-empty :description="query.type === 'lent' && query.status === 'LISTING' ? '暂时没有待出租的上架物品' : '当前分类下还没有记录'">
          <el-button v-if="query.status || query.keyword" @click="query.status = ''; query.keyword = ''; query.page = 1; load()">查看全部</el-button>
          <el-button v-else-if="query.type === 'lent'" type="primary" @click="router.push('/publish')">我要出租</el-button>
          <el-button v-else type="primary" @click="router.push('/items')">去逛逛好物</el-button>
        </el-empty>
      </div>

      <!-- 我出租的：上架待出租物品卡片（发布上架后立即显示，被租用后自动转为下方订单卡片） -->
      <article v-for="item in visibleListedItems" :key="'listing-' + item.id" class="xy-card is-listing">
        <div class="xy-card-top">
          <div class="xy-peer">
            <span class="xy-listing-tag">我的上架物品</span>
            <span class="xy-peer-role">
              {{ RENTAL_MODE_META[item.rentalMode === RENTAL_MODE.ONE_TIME ? RENTAL_MODE.ONE_TIME : RENTAL_MODE.LONG_TERM].label }}
            </span>
            <span class="xy-order-meta">
              {{ formatTime(item.createdAt) ? `上架于 ${formatTime(item.createdAt)}` : '已上架' }} · {{ item.viewCount || 0 }} 次浏览
            </span>
          </div>
          <span class="xy-status" :class="item.status === 'PENDING_REVIEW' ? 'tone-amber' : 'tone-green'">
            {{ item.status === 'PENDING_REVIEW' ? '待审核' : '上架待出租' }}
          </span>
        </div>

        <div class="xy-card-main">
          <router-link
            class="xy-thumb-link"
            :to="'/items/' + item.id"
            target="_blank"
            rel="noopener noreferrer"
            title="在新标签页打开物品详情"
          >
            <img :src="listingThumbOf(item)" :alt="item.title" @error="onThumbError('item-' + item.id)" />
          </router-link>

          <div class="xy-item-info">
            <router-link
              class="xy-item-title"
              :to="'/items/' + item.id"
              target="_blank"
              rel="noopener noreferrer"
              title="在新标签页打开物品详情"
            >{{ item.title }}</router-link>

            <div class="xy-item-tags">
              <span v-if="item.categoryName" class="xy-chip is-period">{{ item.categoryName }}</span>
              <span class="xy-chip is-muted">{{ item.allTimeRentable ? '全时段可租' : '指定可租时段' }}</span>
              <span v-if="item.location || item.address" class="xy-chip is-muted">{{ item.location || item.address }}</span>
            </div>
          </div>

          <div class="xy-price-col">
            <div class="xy-price-total">
              <small>日租</small>
              <strong>¥{{ Number(item.dailyPrice || 0).toFixed(2) }}</strong>
            </div>
            <div class="xy-price-sub">押金 ¥{{ Number(item.deposit || 0).toFixed(2) }}</div>
          </div>
        </div>

        <div class="xy-card-foot">
          <div class="xy-foot-left">
            <span class="xy-hint">
              {{ item.status === 'PENDING_REVIEW' ? '已提交审核，审核通过后将在物品大厅展示' : '已上架展示中，等待租用人下单（有人下单后自动转为进行中订单）' }}
            </span>
          </div>
          <div class="xy-foot-actions">
            <button type="button" class="xy-btn xy-btn--ghost" @click="router.push('/items/' + item.id)">查看物品</button>
            <button type="button" class="xy-btn xy-btn--ghost" @click="router.push('/publish?id=' + item.id)">编辑</button>
            <button
              type="button"
              class="xy-btn xy-btn--subtle"
              :disabled="listingBusyId === item.id"
              :title="item.rentalMode === RENTAL_MODE.ONE_TIME ? '当前为一次租赁，点击切换为长期租赁' : '当前为长期租赁，点击切换为一次租赁'"
              @click="toggleListingRentalMode(item)"
            >
              {{ RENTAL_MODE_META[item.rentalMode === RENTAL_MODE.ONE_TIME ? RENTAL_MODE.ONE_TIME : RENTAL_MODE.LONG_TERM].shortLabel }}
            </button>
            <button
              v-if="item.status === 'ON_SHELF'"
              type="button"
              class="xy-btn xy-btn--subtle"
              :disabled="listingBusyId === item.id"
              @click="offShelfListing(item)"
            >下架</button>
          </div>
        </div>
      </article>

      <article v-for="row in visibleOrders" :key="row.id" class="xy-card">
        <!-- 卡片顶栏：对方信息 + 订单号 + 状态 -->
        <div class="xy-card-top">
          <div class="xy-peer">
            <button
              v-if="counterpart(row).id"
              type="button"
              class="xy-peer-link"
              title="查看 TA 的主页"
              @click="router.push('/credit/' + counterpart(row).id)"
            >
              <img class="xy-peer-avatar" :src="counterpart(row).avatar" :alt="counterpart(row).name" />
              <span class="xy-peer-name">{{ counterpart(row).name || '租租侠用户' }}</span>
            </button>
            <template v-else>
              <img class="xy-peer-avatar" :src="counterpart(row).avatar" :alt="counterpart(row).name" />
              <span class="xy-peer-name">{{ counterpart(row).name || '租租侠用户' }}</span>
            </template>
            <span v-if="follows.isFollowing(counterpart(row).id)" class="followed-badge">已关注</span>
            <span class="xy-peer-role">{{ counterpart(row).roleLabel }}</span>
            <span class="xy-order-meta">订单 {{ shortNo(row.orderNo) }} · {{ formatTime(row.createdAt) }}</span>
          </div>
          <div class="xy-status-group">
            <span v-if="row.status === 'FINISHED' && row.disputeReason" class="xy-arb-tag">平台已仲裁</span>
            <span class="xy-status" :class="'tone-' + orderTone(row.status)">
              {{ ORDER_STATUS_META[row.status]?.label || row.status }}
            </span>
          </div>
        </div>

        <!-- 卡片主体：首图 + 物品与租期 + 费用 -->
        <div class="xy-card-main">
          <router-link
            class="xy-thumb-link"
            :to="'/items/' + row.itemId"
            target="_blank"
            rel="noopener noreferrer"
            title="在新标签页打开物品详情"
          >
            <img :src="thumbOf(row)" :alt="row.itemTitle" @error="onThumbError(row.id)" />
          </router-link>

          <div class="xy-item-info">
            <router-link
              class="xy-item-title"
              :to="'/items/' + row.itemId"
              target="_blank"
              rel="noopener noreferrer"
              title="在新标签页打开物品详情"
            >{{ row.itemTitle }}</router-link>

            <div class="xy-item-tags">
              <span class="xy-chip is-period">
                {{ row.startDate }} 至 {{ row.endDate }} · 共 {{ row.days }} 天
              </span>
              <span v-if="row.actualStartDate && row.actualStartDate !== row.startDate" class="xy-chip is-warn">
                起租已顺延至 {{ row.actualStartDate }}
              </span>
              <span v-if="row.itemLocation" class="xy-chip is-muted">{{ row.itemLocation }}</span>
            </div>
          </div>

          <div class="xy-price-col">
            <div class="xy-price-total">
              <small>合计</small>
              <strong>¥{{ Number(row.totalAmount).toFixed(2) }}</strong>
            </div>
            <div class="xy-price-sub">租金 ¥{{ Number(row.rentAmount).toFixed(2) }}</div>
            <div class="xy-price-sub">含押金 ¥{{ Number(row.depositAmount).toFixed(2) }}（可退）</div>
            <div v-if="Number(row.deductedAmount) > 0" class="xy-price-sub is-overdue">
              仲裁扣赔 ¥{{ Number(row.deductedAmount).toFixed(2) }}
            </div>
            <div v-if="Number(row.liveDeliveryOverdueRefund || row.deliveryOverdueRefund) > 0" class="xy-price-sub is-refund">
              逾期交货退 ¥{{ Number(row.status === 'PAID' ? row.liveDeliveryOverdueRefund : row.deliveryOverdueRefund).toFixed(2) }}
            </div>
            <div v-if="Number(row.liveReturnOverdueFee || row.returnOverdueFee) > 0" class="xy-price-sub is-overdue">
              逾期归还加 ¥{{ Number(row.status === 'RENTING' || row.status === 'OVERDUE' ? row.liveReturnOverdueFee : row.returnOverdueFee).toFixed(2) }}
            </div>
          </div>
        </div>

        <!-- 平台双向逾期警告条：出租方逾期交货 / 租用人逾期归还 -->
        <div
          v-if="row.status === 'PAID' && Number(row.liveDeliveryOverdueDays) > 0"
          class="xy-warn-bar is-danger"
        >
          <strong>【平台逾期交货警告】</strong>
          <span>
            出租方已超过约定起租日（{{ row.startDate }}）{{ row.liveDeliveryOverdueDays }} 天仍未送达。
            送达后将自动顺延租用人起租日，并在归还验收后自动退还逾期费用 ¥{{ Number(row.liveDeliveryOverdueRefund).toFixed(2) }} 至租用人钱包。
          </span>
        </div>
        <div
          v-else-if="Number(row.deliveryOverdueDays) > 0"
          class="xy-warn-bar is-amber"
        >
          <strong>【逾期交货费用调整】</strong>
          <span>
            出租方逾期交货 {{ row.deliveryOverdueDays }} 天，起租日已顺延至 {{ row.actualStartDate || row.startDate }}，
            {{ row.status === 'FINISHED' ? '已自动退还' : '归还结算后将自动退还' }}逾期费用 ¥{{ Number(row.deliveryOverdueRefund).toFixed(2) }} 至租用人钱包。
          </span>
        </div>

        <div
          v-if="(row.status === 'RENTING' || row.status === 'OVERDUE') && Number(row.liveReturnOverdueDays) > 0"
          class="xy-warn-bar is-danger"
        >
          <strong>【平台逾期归还警告】</strong>
          <span>
            已超过约定归还日（{{ row.effectiveDueDate || row.endDate }}）{{ row.liveReturnOverdueDays }} 天未归还，
            当前累计追加逾期费用 ¥{{ Number(row.liveReturnOverdueFee).toFixed(2) }}，出租方确认物品完好后将自动追加扣收。
          </span>
        </div>
        <div
          v-else-if="Number(row.returnOverdueDays) > 0"
          class="xy-warn-bar is-danger"
        >
          <strong>【逾期归还追加费用】</strong>
          <span>
            租用人逾期归还 {{ row.returnOverdueDays }} 天，
            {{ row.status === 'FINISHED' ? '已自动追加逾期费用' : '出租方确认物品完好后将自动追加费用' }} ¥{{ Number(row.returnOverdueFee).toFixed(2) }}。
          </span>
        </div>

        <!-- 争议仲裁状态 / 结单结果横条 -->
        <div v-if="row.status === 'DISPUTED'" class="xy-warn-bar is-danger xy-arb-bar">
          <div>
            <strong>【争议仲裁中】</strong>
            <span>{{ row.disputeReason || '出租方已登记物品损坏，等待平台管理员核查仲裁' }}</span>
            <span v-if="Number(row.deductedAmount) > 0">
              （已定损扣赔押金 ¥{{ Number(row.deductedAmount).toFixed(2) }}）
            </span>
          </div>
          <button type="button" class="xy-arb-link" @click="goDetail(row)">查看仲裁进度 →</button>
        </div>
        <div v-else-if="row.status === 'FINISHED' && row.disputeReason" class="xy-warn-bar is-resolved xy-arb-bar">
          <div>
            <strong>【平台仲裁结单】</strong>
            <span>{{ row.finishRemark || '管理员已完成争议仲裁结单' }}</span>
            <span>
              · {{ Number(row.deductedAmount) > 0 ? `押金扣赔 ¥${Number(row.deductedAmount).toFixed(2)}，退还剩余押金 ¥${Math.max(0, Number(row.depositAmount || 0) - Number(row.deductedAmount || 0)).toFixed(2)}` : `无押金扣款，全额退还押金 ¥${Number(row.depositAmount || 0).toFixed(2)}` }}
            </span>
          </div>
          <button type="button" class="xy-arb-link is-ok" @click="goDetail(row)">查看裁决详情 →</button>
        </div>

        <!-- 订单信息栏：显示出租方默认取货地址 -->
        <div class="xy-delivery-bar">
          <div class="xy-delivery-bar-main">
            <span class="xy-delivery-badge">
              <el-icon :size="13"><Location /></el-icon>
              取货地址（出租方默认地址）
            </span>
            <span class="xy-delivery-contact">
              <strong>{{ row.deliveryReceiver || row.ownerNickname || '联系人' }}</strong>
              <span v-if="row.deliveryPhone" class="xy-delivery-phone">{{ row.deliveryPhone }}</span>
            </span>
            <span class="xy-delivery-addr">
              {{ orderAddressText(row) || '地点协商' }}
            </span>
          </div>
          <button
            v-if="orderAddressText(row)"
            type="button"
            class="xy-delivery-copy"
            @click="copyOrderAddress(row)"
          >复制地址</button>
        </div>

        <!-- 卡片底栏：状态提示 + 联系对方 + 操作按钮 -->
        <div class="xy-card-foot">
          <div class="xy-foot-left">
            <span class="xy-hint">{{ statusHint(row) }}</span>
          </div>

          <div class="xy-foot-actions">
            <button type="button" class="xy-btn xy-btn--ghost" @click="contactPeer(row)">
              <el-icon :size="14"><ChatDotRound /></el-icon>
              联系对方
            </button>
            <button type="button" class="xy-btn xy-btn--ghost" @click="goDetail(row)">订单详情</button>
            <button
              v-if="row.status === 'FINISHED' && !row.reviewed"
              type="button"
              class="xy-btn xy-btn--primary"
              @click="goDetail(row, { focusReview: true })"
            >去评价</button>
            <button
              v-for="a in orderActions(row, user.userInfo?.id)"
              :key="a"
              type="button"
              class="xy-btn"
              :class="PRIMARY_ACTIONS.has(a) ? 'xy-btn--primary' : 'xy-btn--subtle'"
              :disabled="acting"
              @click="act(row, a)"
            >{{ ORDER_ACTION_LABEL[a] }}</button>
          </div>
        </div>
      </article>
    </div>

    <div v-if="!(query.type === 'lent' && query.status === 'LISTING') && total > query.size" class="xy-pager">
      <el-pagination
        v-model:current-page="query.page"
        :page-size="query.size"
        :total="total"
        layout="prev,pager,next,total"
        @current-change="load()"
      />
    </div>

    <OrderActionDialog
      v-model="actionDialog.open"
      :action="actionDialog.action"
      :payload="actionDialog.payload"
      :loading="acting"
      @confirm="confirmOrderAction"
    />
  </div>
</template>

<style scoped>
.xy-orders {
  width: 100%;
  padding-bottom: 36px;
}

.xy-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding-top: 8px;
  margin-bottom: 18px;
}

.xy-head-left {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
}

.xy-head h1 {
  margin: 0;
  font-family: var(--font-display);
  font-size: 30px;
  font-weight: 800;
  letter-spacing: -0.025em;
  color: var(--ink-strong, #1d1d1d);
}

.xy-role-switch {
  display: inline-flex;
  padding: 4px;
  border-radius: 999px;
  background: var(--surface, #f5f5f5);
  border: 1px solid var(--line, #eee);
}

.xy-role-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 16px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  font: inherit;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--muted, #666);
  cursor: pointer;
  transition: all 0.16s ease;
}

.xy-role-btn.is-active {
  background: #fff;
  color: var(--ink-strong, #111);
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
}

.xy-role-num {
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--surface, #f2f2f2);
  font-size: 11px;
  font-weight: 700;
  color: var(--muted, #666);
  font-variant-numeric: tabular-nums;
}

.xy-role-btn.is-active .xy-role-num {
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
}

.xy-search {
  display: flex;
  align-items: center;
  gap: 8px;
  width: min(380px, 100%);
}

/* 状态标签条 */
.xy-tabs {
  display: flex;
  align-items: center;
  gap: 6px;
  overflow-x: auto;
  padding: 8px 10px;
  margin-bottom: 16px;
  background: #fff;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: 18px;
  scrollbar-width: none;
}
.xy-tabs::-webkit-scrollbar { display: none; }

.xy-tab {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex: none;
  height: 36px;
  padding: 0 14px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  font: inherit;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--muted, #555);
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;
}

.xy-tab:hover {
  background: var(--surface, #f6f6f6);
  color: var(--ink-strong, #222);
}

.xy-tab.is-active {
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
  font-weight: 700;
}

.xy-tab-count {
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: #f2f3f5;
  color: #666;
  font-size: 11px;
  font-weight: 700;
  display: inline-grid;
  place-items: center;
  font-variant-numeric: tabular-nums;
}

.xy-tab.is-active .xy-tab-count {
  background: var(--brand, #fe1251);
  color: #fff;
}

/* 订单卡片 */
.xy-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-height: 220px;
}

.xy-empty {
  background: #fff;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: 18px;
  padding: 36px 20px;
}

.xy-card {
  background: #fff;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: 18px;
  overflow: hidden;
  animation: zzx-fade-up 0.32s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)) both;
  transition:
    transform 0.26s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)),
    border-color 0.18s ease,
    box-shadow 0.26s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1));
}

.xy-card:hover {
  transform: translateY(-2px);
  border-color: #dfdfdf;
  box-shadow: 0 12px 28px -16px rgba(15, 23, 42, 0.16);
}

.xy-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 20px;
  background: #fafafa;
  border-bottom: 1px solid #f2f2f2;
}

.xy-peer {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
  flex-wrap: wrap;
}

.xy-peer-link {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 0;
  border: 0;
  background: transparent;
  font: inherit;
  cursor: pointer;
}

.xy-peer-link:hover .xy-peer-name {
  color: var(--brand, #fe1251);
}

.xy-listing-tag {
  display: inline-flex;
  align-items: center;
  padding: 2px 9px;
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
  font-size: 11.5px;
  font-weight: 700;
}

.xy-card.is-listing {
  border-color: #ffe0e9;
}

.xy-card.is-listing .xy-card-top {
  background: #fff9fb;
}

.xy-peer-avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  object-fit: cover;
  background: #fff;
  border: 1px solid #eaeaea;
  flex: none;
}

.xy-peer-name {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink-strong, #222);
}

.xy-peer-role {
  padding: 1px 7px;
  border-radius: 4px;
  background: #f0f2f5;
  color: #666;
  font-size: 11px;
  font-weight: 600;
}

.followed-badge {
  display: inline-flex;
  align-items: center;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
  font-size: 11px;
  font-weight: 600;
  line-height: 1.4;
}

.xy-order-meta {
  font-size: 12px;
  color: #999;
  font-variant-numeric: tabular-nums;
}

.xy-status {
  flex: none;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
}
.xy-status.tone-amber { background: #fff5e6; color: #c77100; }
.xy-status.tone-blue { background: #ebf4ff; color: #1d6ce0; }
.xy-status.tone-green { background: #ebf9f1; color: #1d8a4b; }
.xy-status.tone-red { background: #fff0f1; color: #d92d38; }
.xy-status.tone-gray { background: #f2f3f5; color: #7a828f; }

.xy-card-main {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 16px 20px;
}

.xy-thumb-link {
  flex: none;
  width: 88px;
  height: 88px;
  border-radius: 12px;
  background: #f6f7f9;
  border: 1px solid #efefef;
  overflow: hidden;
  display: block;
}

.xy-thumb-link img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.xy-item-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.xy-item-title {
  font-size: 15.5px;
  font-weight: 700;
  color: var(--ink-strong, #222);
  text-decoration: none;
  line-height: 1.4;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.xy-item-title:hover {
  color: var(--brand, #fe1251);
}

.xy-item-tags {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.xy-chip {
  display: inline-flex;
  align-items: center;
  padding: 2px 9px;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 600;
}
.xy-chip.is-period { background: #f5f7fa; color: #444; font-variant-numeric: tabular-nums; }
.xy-chip.is-warn { background: #fff5e6; color: #c77100; }
.xy-chip.is-muted { background: #fff; border: 1px solid #ececec; color: #777; font-weight: 500; }

.xy-price-col {
  flex: none;
  text-align: right;
  min-width: 132px;
}

.xy-price-total {
  display: flex;
  align-items: baseline;
  justify-content: flex-end;
  gap: 4px;
}
.xy-price-total small { font-size: 12px; color: #777; }
.xy-price-total strong {
  font-size: 20px;
  font-weight: 800;
  color: var(--brand, #fe1251);
  font-variant-numeric: tabular-nums;
}

.xy-price-sub {
  margin-top: 2px;
  font-size: 12px;
  color: #888;
  font-variant-numeric: tabular-nums;
}
.xy-price-sub.is-refund { color: #1d8a4b; font-weight: 600; }
.xy-price-sub.is-overdue { color: #d92d38; font-weight: 600; }

.xy-warn-bar {
  display: flex;
  align-items: baseline;
  gap: 6px;
  margin: 0 20px 12px;
  padding: 9px 14px;
  border-radius: 10px;
  font-size: 12.5px;
  line-height: 1.5;
  flex-wrap: wrap;
}
.xy-warn-bar.is-danger {
  background: #fff2f3;
  border: 1px solid #ffc9ce;
  color: #b4232d;
}
.xy-warn-bar.is-amber {
  background: #fff7e8;
  border: 1px solid #f7d9a4;
  color: #9b5b00;
}

.xy-delivery-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 0 20px 14px;
  padding: 10px 14px;
  border-radius: 12px;
  font-size: 12.5px;
  line-height: 1.5;
  flex-wrap: wrap;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line-strong, #e2e2e2);
  color: var(--ink, #333);
}
.xy-delivery-bar-main {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  min-width: 0;
  flex: 1;
}
.xy-delivery-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 9px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 700;
  flex: none;
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
}
.xy-delivery-contact {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--ink-strong, #1d1d1d);
}
.xy-delivery-phone {
  color: var(--muted, #595959);
  font-variant-numeric: tabular-nums;
}
.xy-delivery-addr {
  color: var(--ink, #333);
  word-break: break-all;
}
.xy-delivery-copy {
  flex: none;
  padding: 3px 11px;
  border-radius: 999px;
  border: 1px solid var(--line-strong, #e2e2e2);
  background: #fff;
  color: var(--muted, #595959);
  font: inherit;
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  transition: border-color 0.15s ease, color 0.15s ease, background-color 0.15s ease;
}
.xy-delivery-copy:hover {
  border-color: var(--brand, #fe1251);
  color: var(--brand, #fe1251);
  background: var(--brand-soft, #fff0f4);
}
.pickup-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}
.pickup-name {
  margin: 0 0 4px;
  font-weight: 600;
  color: #222;
}
.pickup-addr {
  margin: 0 0 8px;
  color: #444;
  word-break: break-all;
}

.xy-card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 12px 20px;
  border-top: 1px dashed #efefef;
  flex-wrap: wrap;
}

.xy-foot-left { flex: 1; min-width: 200px; }
.xy-hint { font-size: 12.5px; color: #777; }

.xy-foot-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.xy-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  height: 32px;
  padding: 0 15px;
  border-radius: 999px;
  font: inherit;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s ease;
}

.xy-btn:disabled { opacity: 0.55; cursor: not-allowed; }

.xy-btn--ghost {
  border: 1px solid #e2e4e8;
  background: #fff;
  color: #444;
}
.xy-btn--ghost:hover:not(:disabled) {
  border-color: var(--brand, #fe1251);
  color: var(--brand, #fe1251);
  background: #fff5f8;
}

.xy-btn--subtle {
  border: 1px solid #e6e6e6;
  background: #f7f8fa;
  color: #555;
}
.xy-btn--subtle:hover:not(:disabled) {
  border-color: #d0d4dc;
  background: #eef0f4;
}

.xy-btn--primary {
  border: 1px solid var(--brand, #fe1251);
  background: var(--brand, #fe1251);
  color: #fff;
}
.xy-btn--primary:hover:not(:disabled) {
  background: #df0e47;
  border-color: #df0e47;
}

.xy-pager {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}

/* 弹窗评价区 */
.detail-reviews { margin-top: 16px; }
.detail-reviews h4 { margin: 0 0 10px; font-size: 14px; }
.detail-review-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  background: #f9fafb;
  margin-bottom: 8px;
}
.review-avatar {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  object-fit: cover;
  background: #fff;
  border: 1px solid #ececec;
  flex: none;
}
.review-head { margin: 0 0 3px; font-size: 12.5px; font-weight: 600; color: #333; }
.review-body { margin: 0; font-size: 13px; color: #555; }
.review-form { margin-top: 16px; padding-top: 14px; border-top: 1px solid #efefef; }

.xy-status-group {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.xy-arb-tag {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border-radius: 999px;
  background: #ecfdf5;
  border: 1px solid #a7f3d0;
  color: #059669;
  font-size: 11px;
  font-weight: 700;
}

.xy-arb-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.xy-warn-bar.is-resolved {
  background: #ecfdf5;
  border-color: #a7f3d0;
  color: #065f46;
}

.xy-arb-link {
  border: none;
  background: transparent;
  padding: 0;
  color: #dc2626;
  font-family: inherit;
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
  white-space: nowrap;
}

.xy-arb-link.is-ok {
  color: #059669;
}

.xy-arb-link:hover {
  text-decoration: underline;
}

@media (max-width: 720px) {
  .xy-card-main { flex-direction: column; align-items: flex-start; }
  .xy-price-col { width: 100%; text-align: left; }
  .xy-price-total { justify-content: flex-start; }
}
</style>
