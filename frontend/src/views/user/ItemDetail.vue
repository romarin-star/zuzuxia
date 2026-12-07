<script setup>
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import request from '@/api/request'
import { getItem, resubmitItem } from '@/api/item'
import { chatApi } from '@/api/chat'
import { useUserStore } from '@/stores/user'
import { useAuthModalStore } from '@/stores/authModal'
import { useFavoritesStore } from '@/stores/favorites'
import { useFollowsStore } from '@/stores/follows'
import { ElMessage, ElMessageBox } from 'element-plus'
import { rentalTotal, availableDate, isDateRangeAvailable } from '@/utils/rental'
import { itemArt, itemFallbackArt } from '@/utils/storefront'
import MiniMap from '@/components/MiniMap.vue'
import OrderActionDialog from '@/components/OrderActionDialog.vue'
import { ITEM_STATUS_META, avatarUrl, formatFullAddress } from '@/utils/constants'

const favorites = useFavoritesStore()
const follows = useFollowsStore()
const route = useRoute()
const router = useRouter()
const user = useUserStore()
const authModal = useAuthModalStore()
const item = ref(null)
const dates = ref([])
const remark = ref('')
const reviews = ref([])
const busy = ref(false)
const rentDialogOpen = ref(false)
const rentDialogPayload = ref({})
const contactBusy = ref(false)
const loading = ref(false)
const resubmitting = ref(false)
const error = ref('')

async function handleResubmit() {
  if (!item.value || resubmitting.value) return
  try {
    await ElMessageBox.confirm(`确认将「${item.value.title}」重新发起上架审核？`, '重新发起审核', {
      type: 'warning',
      confirmButtonText: '确认提交',
      cancelButtonText: '取消'
    })
    resubmitting.value = true
    const updated = await resubmitItem(item.value.id)
    if (updated) item.value = { ...item.value, ...updated }
    ElMessage.success('已重新发起审核，管理员审核通过后将自动上架')
    window.dispatchEvent(new CustomEvent('zuzuxia:notifications-updated'))
  } catch {} finally {
    resubmitting.value = false
  }
}
let loadSeq = 0
const rentPanelRef = ref(null)

function resetPanelScroll() {
  const root = rentPanelRef.value?.$el
  const body = root?.querySelector?.('.el-card__body') || root
  if (body) body.scrollTop = 0
}

const total = computed(() => item.value ? rentalTotal(item.value.dailyPrice, item.value.deposit, dates.value) : null)
const art = computed(() => itemArt(item.value))
const fallbackArt = computed(() => itemFallbackArt(item.value))
const isOwner = computed(() => Number(item.value?.ownerId) === Number(user.userInfo?.id))
const realnameStatus = computed(() => String(user.userInfo?.realnameStatus || 'NONE').toUpperCase())
const needsRealname = computed(() => user.isLogin && !isOwner.value && realnameStatus.value !== 'APPROVED')

function goRealname() {
  router.push({ path: '/profile', hash: '#realname' })
}
const ownerFollowed = computed(() => !isOwner.value && follows.isFollowing(item.value?.ownerId, item.value?.ownerFollowed))
const followPending = computed(() => follows.state.pending.has(Number(item.value?.ownerId)))
const isRented = computed(() => !!item.value?.rented)
const isAllTimeRentable = computed(() => Boolean(item.value?.allTimeRentable))
const isOtherCity = computed(() => !isOwner.value && item.value?.sameCity === false)

/** 出租方默认取货地址（由后端优先从出租方地址簿默认地址提取，未设置时回退到物品取件地址） */
const ownerDefaultAddr = computed(() => item.value?.ownerDefaultAddress || null)
const ownerFullAddress = computed(() => {
  if (ownerDefaultAddr.value) {
    return ownerDefaultAddr.value.fullAddress || formatFullAddress(ownerDefaultAddr.value.region, ownerDefaultAddr.value.address)
  }
  return item.value?.address || item.value?.location || ''
})

const today = () => {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}
const rentablePeriods = computed(() => (item.value?.availablePeriods || []).filter((p) => p.endDate >= today()))
const artFailed = ref(false)
const activeImageIndex = ref(0)
const trackIndex = ref(0)
const trackTransition = ref(false)
const trackRef = ref(null)
const thumbsRef = ref(null)
let snapTimer = null
let touchStartX = 0
let touchStartY = 0
let touchTracking = false

const galleryImages = computed(() => {
  const v = item.value
  if (!v) return []
  const urls = []
  const pushValid = (u) => {
    const s = String(u || '').trim()
    if (!s || s.startsWith('/uploads/demo/')) return
    if (!urls.includes(s)) urls.push(s)
  }
  pushValid(v.coverImage)
  if (Array.isArray(v.images)) {
    v.images.forEach(pushValid)
  }
  return urls
})

const displaySlides = computed(() => {
  const imgs = galleryImages.value
  if (imgs.length <= 1) {
    return imgs.map((src, idx) => ({ key: `slide-${idx}-${src}`, src, realIndex: idx }))
  }
  return [
    { key: `clone-last-${imgs[imgs.length - 1]}`, src: imgs[imgs.length - 1], realIndex: imgs.length - 1 },
    ...imgs.map((src, idx) => ({ key: `slide-${idx}-${src}`, src, realIndex: idx })),
    { key: `clone-first-${imgs[0]}`, src: imgs[0], realIndex: 0 }
  ]
})

function clearSnapTimer() {
  if (snapTimer != null) {
    clearTimeout(snapTimer)
    snapTimer = null
  }
}

function snapIfAtClone() {
  const len = galleryImages.value.length
  if (len <= 1) return
  let target = null
  if (trackIndex.value === 0) target = len
  else if (trackIndex.value === len + 1) target = 1
  if (target === null) return

  clearSnapTimer()
  trackTransition.value = false
  trackIndex.value = target
  const el = trackRef.value
  if (el) {
    el.style.transition = 'none'
    el.style.transform = `translate3d(-${target * 100}%, 0, 0)`
    void el.offsetWidth
    el.style.transition = ''
  }
}

function scheduleCloneSnap() {
  clearSnapTimer()
  const len = galleryImages.value.length
  if (len <= 1) return
  if (trackIndex.value !== 0 && trackIndex.value !== len + 1) return
  const reduced = typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  snapTimer = setTimeout(snapIfAtClone, reduced ? 0 : 420)
}

function onTrackTransitionEnd(event) {
  if (event.target !== trackRef.value || event.propertyName !== 'transform') return
  snapIfAtClone()
}

function selectImage(idx) {
  const len = galleryImages.value.length
  if (idx < 0 || idx >= len || idx === activeImageIndex.value) return
  snapIfAtClone()
  trackTransition.value = true
  activeImageIndex.value = idx
  trackIndex.value = len > 1 ? idx + 1 : idx
}

function prevImage() {
  const len = galleryImages.value.length
  if (len <= 1) return
  snapIfAtClone()
  trackTransition.value = true
  activeImageIndex.value = (activeImageIndex.value - 1 + len) % len
  trackIndex.value -= 1
  scheduleCloneSnap()
}

function nextImage() {
  const len = galleryImages.value.length
  if (len <= 1) return
  snapIfAtClone()
  trackTransition.value = true
  activeImageIndex.value = (activeImageIndex.value + 1) % len
  trackIndex.value += 1
  scheduleCloneSnap()
}

function onGalleryTouchStart(event) {
  if (galleryImages.value.length <= 1 || event.touches.length !== 1) return
  touchStartX = event.touches[0].clientX
  touchStartY = event.touches[0].clientY
  touchTracking = true
}

function onGalleryTouchEnd(event) {
  if (!touchTracking) return
  touchTracking = false
  const touch = event.changedTouches?.[0]
  if (!touch) return
  const dx = touch.clientX - touchStartX
  const dy = touch.clientY - touchStartY
  if (Math.abs(dx) >= 40 && Math.abs(dx) > Math.abs(dy)) {
    if (dx < 0) nextImage()
    else prevImage()
  }
}

watch(
  () => galleryImages.value.join('|'),
  () => {
    clearSnapTimer()
    const len = galleryImages.value.length
    activeImageIndex.value = 0
    trackTransition.value = false
    trackIndex.value = len > 1 ? 1 : 0
  },
  { immediate: true }
)

watch(activeImageIndex, (idx) => {
  const thumb = thumbsRef.value?.children?.[idx]
  thumb?.scrollIntoView?.({ behavior: 'smooth', block: 'nearest', inline: 'nearest' })
})

const hasCoord = computed(() => item.value?.latitude != null && item.value?.longitude != null)
const formatCoord = (v) => (v == null ? '—' : Number(v).toFixed(6))

async function copyCoord() {
  const text = `${formatCoord(item.value.latitude)}, ${formatCoord(item.value.longitude)}`
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('坐标已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

async function load({ keepScroll = false } = {}) {
  const itemId = route.params.id
  if (!itemId) return
  const seq = ++loadSeq
  loading.value = true
  try {
    error.value = ''
    artFailed.value = false
    const detail = await getItem(itemId)
    if (seq !== loadSeq) return
    item.value = detail
    if (activeImageIndex.value >= galleryImages.value.length) {
      activeImageIndex.value = 0
    }
    if (!keepScroll) resetPanelScroll()
    const reviewRes = await request.get('/reviews/item/' + itemId, { silent: true }).catch(() => null)
    if (seq !== loadSeq) return
    reviews.value = reviewRes?.list || []
  } catch (e) {
    if (seq === loadSeq) error.value = e.message || '加载失败'
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

function disabledDate(d) {
  const str = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
  if (str < today()) return true
  return !availableDate(str, item.value?.availablePeriods || [], item.value?.occupiedPeriods || [], isAllTimeRentable.value)
}

async function rent() {
  if (!user.isLogin) {
    authModal.open({ reason: '请先登录后再租用物品' })
    return
  }
  if (isOwner.value) return ElMessage.warning('不能租用自己发布的物品')
  if (realnameStatus.value !== 'APPROVED') {
    const latestMe = await user.fetchMe().catch(() => null)
    const st = String(latestMe?.realnameStatus || realnameStatus.value || 'NONE').toUpperCase()
    if (st !== 'APPROVED') {
      ElMessage.warning(
        st === 'PENDING'
          ? '您的实名认证正在审核中，审核通过后即可租用物品'
          : '租用物品前请先完成实名认证，正在为您跳转到认证页面'
      )
      goRealname()
      return
    }
  }
  if (isOtherCity.value) return ElMessage.warning(`该物品位于${item.value.city || '其他城市'}，与您当前所在城市不一致，暂不可租借`)
  if (isRented.value) return ElMessage.warning('该物品当前已被租用，暂不可下单')
  if (total.value === null) return ElMessage.warning('请选择有效租期')
  if (
    !isDateRangeAvailable(
      dates.value[0],
      dates.value[1],
      item.value?.availablePeriods || [],
      item.value?.occupiedPeriods || [],
      today(),
      isAllTimeRentable.value
    )
  ) {
    return ElMessage.warning('所选租期包含不可租或已被占用的日期，请重新选择')
  }

  const addrSummary = [
    ownerDefaultAddr.value?.receiverName || item.value.ownerNickname,
    ownerDefaultAddr.value?.receiverPhone,
    ownerFullAddress.value || '地点协商'
  ].filter(Boolean).join(' · ')

  const days = Math.round((Date.parse(dates.value[1]) - Date.parse(dates.value[0])) / 86400000) + 1
  const depositNum = Number(item.value.deposit || 0)
  const rentAmount = Math.max(0, Number(total.value) - depositNum)

  rentDialogPayload.value = {
    itemId: item.value.id,
    itemTitle: item.value.title,
    itemThumb: galleryImages.value[0] || art.value || '',
    itemCategoryId: item.value.categoryId,
    itemCategoryName: item.value.categoryName,
    startDate: dates.value[0],
    endDate: dates.value[1],
    days,
    rentAmount,
    depositAmount: depositNum,
    totalAmount: total.value,
    addressSummary: addrSummary,
    peerName: item.value.ownerNickname,
    peerRole: '出租人'
  }
  rentDialogOpen.value = true
}

async function confirmRentOrder() {
  if (busy.value || !item.value) return
  busy.value = true
  try {
    await request.post('/orders', {
      itemId: item.value.id,
      startDate: dates.value[0],
      endDate: dates.value[1],
      applyRemark: remark.value
    })
    rentDialogOpen.value = false
    ElMessage.success('订单已生成，请在 2 小时内完成支付')
    user.fetchMe().catch(() => {})
    router.push('/orders')
  } catch (e) {
    if (String(e?.message || '').includes('实名')) {
      rentDialogOpen.value = false
      goRealname()
    }
  } finally {
    busy.value = false
  }
}

async function contactOwner() {
  if (contactBusy.value) return
  if (!user.isLogin) {
    authModal.open({
      reason: '请先登录后再联系出租人',
      onSuccess: () => {
        if (!isOwner.value) contactOwner()
      }
    })
    return
  }
  if (isOwner.value || !item.value) return
  contactBusy.value = true
  try {
    const conv = await chatApi.openConversation(item.value.ownerId, item.value.id)
    router.push({ path: '/messages', query: { convId: conv.id } })
  } catch {} finally {
    contactBusy.value = false
  }
}

async function favorite() {
  if (!user.isLogin) {
    authModal.open({ reason: '请先登录后再收藏物品' })
    return
  }
  try {
    const added = await favorites.toggle(item.value.id)
    if (typeof added === 'boolean') ElMessage.success(added ? '已加入收藏' : '已取消收藏')
  } catch {}
}

async function toggleFollowOwner() {
  if (!user.isLogin) {
    authModal.open({ reason: '请先登录后再关注出租人' })
    return
  }
  if (isOwner.value || !item.value?.ownerId) return
  try {
    const res = await follows.toggle(item.value.ownerId, item.value.ownerFollowed)
    if (res) {
      item.value.ownerFollowed = Boolean(res.following)
      ElMessage.success(res.following ? '已关注，可在关注列表中查看' : '已取消关注')
    }
  } catch {}
}

watch(
  () => route.params.id,
  () => {
    dates.value = []
    remark.value = ''
    item.value = null
    reviews.value = []
    activeImageIndex.value = 0
    load()
  },
  { immediate: true }
)
watch(() => user.token, () => load({ keepScroll: true }))
const reloadKeepScroll = () => load({ keepScroll: true })
const reloadOnAudit = (event) => {
  const detail = event?.detail
  if (!detail?.itemId || Number(detail.itemId) === Number(route.params.id)) {
    load({ keepScroll: true })
  }
}
onMounted(() => {
  window.addEventListener('zuzuxia:address-updated', reloadKeepScroll)
  window.addEventListener('zuzuxia:item-audit-updated', reloadOnAudit)
})
onBeforeUnmount(() => {
  clearSnapTimer()
  window.removeEventListener('zuzuxia:address-updated', reloadKeepScroll)
  window.removeEventListener('zuzuxia:item-audit-updated', reloadOnAudit)
})
</script>

<template>
  <el-alert v-if="error" :title="error" type="error" :closable="false" style="margin-bottom:16px">
    <template #default>
      <div style="display:flex;gap:12px;align-items:center;margin-top:6px">
        <el-button link type="primary" size="small" @click="router.push('/items')">返回全部物品</el-button>
        <el-button link size="small" @click="load()">重试</el-button>
      </div>
    </template>
  </el-alert>
  <el-skeleton v-if="loading && !item" :rows="8" animated style="padding: 24px" />
  <div v-else-if="item" class="detail-grid item-detail-grid">
    <!-- Left: Item info (natural full-page flow) -->
    <el-card class="detail-main">
      <div
        class="detail-image-wrap"
        :tabindex="galleryImages.length > 1 ? 0 : undefined"
        @keydown.left.prevent="prevImage"
        @keydown.right.prevent="nextImage"
        @touchstart.passive="onGalleryTouchStart"
        @touchend.passive="onGalleryTouchEnd"
      >
        <div v-if="displaySlides.length" class="gallery-stage">
          <div
            ref="trackRef"
            class="gallery-track"
            :class="{ 'is-animating': trackTransition }"
            :style="{ transform: `translate3d(-${trackIndex * 100}%, 0, 0)` }"
            @transitionend="onTrackTransitionEnd"
          >
            <div v-for="slide in displaySlides" :key="slide.key" class="gallery-slide">
              <el-image
                :src="slide.src"
                :preview-src-list="galleryImages"
                :initial-index="slide.realIndex"
                preview-teleported
                fit="cover"
                class="detail-image"
              >
                <template #error>
                  <img
                    v-if="fallbackArt && !artFailed"
                    :src="fallbackArt"
                    :alt="item.title"
                    class="detail-image detail-image--art"
                    @error="artFailed = true"
                  />
                  <div v-else class="item-placeholder large">
                    <el-icon :size="80"><Goods /></el-icon>
                    <span>{{ item.categoryName }}</span>
                  </div>
                </template>
              </el-image>
            </div>
          </div>
        </div>
        <img
          v-else-if="(art || fallbackArt) && !artFailed"
          :src="art || fallbackArt"
          :alt="item.title"
          class="detail-image detail-image--art"
          @error="artFailed = true"
        />
        <div v-else class="item-placeholder large">
          <el-icon :size="80"><Goods /></el-icon>
          <span>{{ item.categoryName }}</span>
        </div>
        <span class="detail-badge">{{ item.categoryName }}</span>
        <template v-if="galleryImages.length > 1">
          <button type="button" class="gallery-nav gallery-nav--prev" aria-label="上一张图片" @click.stop="prevImage">
            <el-icon :size="18"><ArrowLeft /></el-icon>
          </button>
          <button type="button" class="gallery-nav gallery-nav--next" aria-label="下一张图片" @click.stop="nextImage">
            <el-icon :size="18"><ArrowRight /></el-icon>
          </button>
          <span class="gallery-counter">{{ activeImageIndex + 1 }} / {{ galleryImages.length }}</span>
        </template>
      </div>

      <div v-if="galleryImages.length > 1" ref="thumbsRef" class="detail-thumbs" role="tablist" aria-label="商品图片列表">
        <button
          v-for="(src, idx) in galleryImages"
          :key="src"
          type="button"
          class="detail-thumb"
          :class="{ 'is-active': idx === activeImageIndex }"
          :aria-selected="idx === activeImageIndex"
          :aria-label="`查看第 ${idx + 1} 张图片`"
          @click="selectImage(idx)"
        >
          <img :src="src" :alt="`${item.title} 图 ${idx + 1}`" />
        </button>
      </div>

      <div class="detail-info">
        <h1>{{ item.title }}</h1>
        <div class="detail-meta-row">
          <span class="muted">{{ item.categoryName }} · {{ item.location || item.city || '地点协商' }}</span>
          <el-tag v-if="isRented" size="small" type="info" effect="dark">已出租</el-tag>
        </div>
        <p class="description">{{ item.description || '暂无详细描述' }}</p>

        <div v-if="!isOwner" class="detail-actions-row">
          <el-button
            class="fav-btn"
            :loading="favorites.state.pending.has(Number(item.id))"
            :disabled="favorites.state.loading"
            :aria-pressed="favorites.state.ids.has(Number(item.id))"
            @click="favorite"
          >
            <span
              class="fav-star"
              :class="{ 'is-saved': favorites.state.ids.has(Number(item.id)) }"
            >{{ favorites.state.ids.has(Number(item.id)) ? '★' : '☆' }}</span>
            {{ favorites.state.ids.has(Number(item.id)) ? '取消收藏' : '收藏物品' }}
          </el-button>
          <el-button class="fav-btn" :loading="contactBusy" @click="contactOwner">联系出租人</el-button>
        </div>
      </div>

      <div class="detail-section">
        <h3>取货地点</h3>
        <div class="pickup-owner-box">
          <div class="pickup-owner-head">
            <span class="pickup-owner-tag">{{ ownerDefaultAddr?.fromDefault ? '出租方默认取货地址' : '取货地点' }}</span>
            <span v-if="ownerDefaultAddr?.receiverName" class="pickup-owner-contact">
              {{ ownerDefaultAddr.receiverName }}
              <template v-if="ownerDefaultAddr.receiverPhone"> · {{ ownerDefaultAddr.receiverPhone }}</template>
            </span>
          </div>
          <p class="pickup-place">{{ ownerFullAddress || item.location || '地点协商' }}</p>
          <p v-if="item.location && ownerFullAddress && ownerFullAddress !== item.location" class="muted pickup-address">
            地标参考：{{ item.location }}
          </p>
        </div>
        <MiniMap
          v-if="hasCoord"
          :latitude="item.latitude"
          :longitude="item.longitude"
          :name="item.location || item.title"
        />
        <p v-if="hasCoord" class="pickup-coord">
          坐标 {{ formatCoord(item.latitude) }}, {{ formatCoord(item.longitude) }}
          <span class="muted">（GCJ-02 火星坐标系）</span>
          <el-button link type="primary" @click="copyCoord">复制</el-button>
        </p>
        <p v-else class="muted">该物品未设置地图坐标，交接地点以文字为准。</p>
      </div>

      <div class="detail-section">
        <h3>出租人</h3>
        <div class="owner-row">
          <div class="owner-avatar">
            <img :src="avatarUrl(item.ownerAvatar)" :alt="item.ownerNickname" />
          </div>
          <div class="owner-info">
            <p class="owner-name">
              <span>{{ item.ownerNickname }}</span>
              <span v-if="ownerFollowed" class="followed-badge">已关注</span>
            </p>
            <el-button v-if="user.isLogin" link type="primary" @click="router.push('/credit/' + item.ownerId)">{{ isOwner ? '我的主页' : 'TA 的主页' }}</el-button>
          </div>
          <button
            v-if="!isOwner"
            type="button"
            class="owner-follow-btn"
            :class="{ 'is-following': ownerFollowed }"
            :disabled="followPending"
            @click="toggleFollowOwner"
          >
            <template v-if="ownerFollowed">
              <span class="label-following">
                <el-icon :size="12"><Check /></el-icon>
                已关注
              </span>
              <span class="label-unfollow">取消关注</span>
            </template>
            <template v-else>
              <el-icon :size="12"><Plus /></el-icon>
              <span>关注出租人</span>
            </template>
          </button>
        </div>
      </div>

      <div class="detail-section">
        <h3>用户评价</h3>
        <el-empty v-if="!reviews.length" description="暂无评价" />
        <div v-for="r in reviews" :key="r.id" class="review-item">
          <p class="review-meta">{{ r.reviewerNickname }} · {{ r.score }} 分</p>
          <p class="review-content">{{ r.content }}</p>
          <el-divider />
        </div>
      </div>
    </el-card>

    <!-- Right: 主人看是管理卡，其他人看是下单面板（随页面滚动吸顶） -->
    <el-card
      ref="rentPanelRef"
      class="rent-panel"
    >
      <p class="eyebrow">{{ isOwner ? '我的物品' : '按天租赁' }}</p>
      <h2 class="price rent-price">¥{{ item.dailyPrice }} <small>/ 天</small></h2>
      <p class="rent-deposit">押金 ¥{{ item.deposit }}，完成归还后退还</p>

      <div class="rent-section">
        <h3>可租时段</h3>
        <div v-if="isAllTimeRentable" class="period-pill period-pill--alltime">全时段可租（今日起任意日期均可租用）</div>
        <template v-else>
          <div v-for="p in rentablePeriods" :key="p.id" class="period-pill">{{ p.startDate }} 至 {{ p.endDate }}</div>
          <el-empty v-if="!rentablePeriods.length" description="近期暂无可租时段" :image-size="60" />
        </template>
      </div>

      <div v-if="isOwner" class="owner-mgmt">
        <p class="owner-mgmt-row">
          <span class="muted">当前状态</span>
          <el-tag size="small" :type="ITEM_STATUS_META[item.status]?.type || 'info'">{{ ITEM_STATUS_META[item.status]?.label || item.status }}</el-tag>
        </p>
        <el-alert
          v-if="item.status === 'REJECTED_APPROVAL'"
          type="error"
          show-icon
          :closable="false"
          :title="`驳回原因：${item.auditReason || '请核对物品信息后修改'}`"
          description="点击下方「修改并重新提交」调整信息后会自动重新送审。"
        />
        <el-alert
          v-else-if="item.status === 'DELISTED'"
          type="error"
          show-icon
          :closable="false"
          title="该物品已被管理员违规下架"
          description="整改信息后可点击「修改并重新提交」，或直接点击「重新发起审核」再次送审。"
        />
        <el-alert
          v-else-if="item.status === 'PENDING_REVIEW'"
          type="warning"
          show-icon
          :closable="false"
          title="平台审核中，审核通过后将自动上架"
        />
        <p class="muted owner-mgmt-tip">
          点「{{ item.status === 'REJECTED_APPROVAL' || item.status === 'DELISTED' ? '修改并重新提交' : '编辑信息' }}」修改价格、押金、图片与可租时段；想暂停出租，可在「我的发布」里下架。
        </p>
        <el-button type="primary" size="large" class="owner-mgmt-btn" @click="router.push('/publish?id=' + item.id)">
          {{ item.status === 'REJECTED_APPROVAL' || item.status === 'DELISTED' ? '修改并重新提交' : '编辑信息' }}
        </el-button>
        <el-button
          v-if="item.status === 'DELISTED'"
          type="warning"
          plain
          size="large"
          class="owner-mgmt-btn"
          :loading="resubmitting"
          @click="handleResubmit"
        >重新发起审核</el-button>
        <el-button size="large" class="owner-mgmt-btn" @click="router.push('/items/mine')">去我的发布</el-button>
      </div>

      <template v-else>
        <div v-if="needsRealname" class="realname-gate-banner">
          <div class="realname-gate-copy">
            <strong>{{ realnameStatus === 'PENDING' ? '实名认证审核中' : '租用前需先完成实名认证' }}</strong>
            <span>{{ realnameStatus === 'PENDING' ? '管理员核验通过后即可立即下单租用' : '提交实名认证并通过审核后即可租用物品' }}</span>
          </div>
          <el-button type="primary" size="small" round @click="goRealname">
            {{ realnameStatus === 'PENDING' ? '查看认证状态' : '去实名认证' }}
          </el-button>
        </div>

        <el-alert
          v-if="isOtherCity"
          :title="`该物品位于${item.city || '其他城市'}，与您当前所在城市（${item.viewerCity || '未知'}）不一致，暂不可租借`"
          type="warning"
          :closable="false"
          show-icon
          style="margin-top: 16px"
        />
        <el-alert
          v-else-if="isRented"
          title="该物品当前已出租，暂不支持重复下单"
          type="warning"
          :closable="false"
          show-icon
          style="margin-top: 16px"
        />

        <el-form label-position="top" class="rent-form">
          <el-form-item label="取货地址">
            <div class="apply-addr-card">
              <div class="apply-addr-head">
                <span class="apply-addr-label">出租方默认取货地址</span>
                <span v-if="ownerDefaultAddr?.fromDefault" class="apply-addr-badge">默认地址</span>
              </div>
              <div class="apply-addr-meta">
                <strong>{{ ownerDefaultAddr?.receiverName || item.ownerNickname || '出租方' }}</strong>
                <span v-if="ownerDefaultAddr?.receiverPhone" class="apply-addr-phone">{{ ownerDefaultAddr.receiverPhone }}</span>
              </div>
              <p class="apply-addr-detail">{{ ownerFullAddress || '地点协商' }}</p>
              <p class="apply-addr-note">下单后将按出租方默认地址取货，可在订单信息栏随时查看。</p>
            </div>
          </el-form-item>

          <el-form-item label="租借起止日期（含首尾两天）">
            <el-date-picker
              v-model="dates"
              type="daterange"
              value-format="YYYY-MM-DD"
              :disabled="isRented || isOtherCity"
              :disabled-date="disabledDate"
              style="width:100%"
            />
          </el-form-item>
          <el-form-item label="给出租人留言">
            <el-input
              v-model="remark"
              class="remark-input"
              type="textarea"
              resize="none"
              :autosize="{ minRows: 2, maxRows: 5 }"
              maxlength="255"
              placeholder="请输入留言…"
              :disabled="isRented || isOtherCity"
              show-word-limit
            />
          </el-form-item>
        </el-form>

        <div class="rent-total">
          <span>预计合计</span>
          <strong v-if="total !== null" class="price">¥{{ total.toFixed(2) }}</strong>
          <span v-else class="rent-empty muted">选定租期后显示</span>
        </div>
        <p v-if="total === null" class="muted rent-placeholder">选定租期后计算 · 押金 ¥{{ item.deposit }} 可退</p>
        <p class="muted rent-hint">
          含租金与可退押金，下单直接冻结押金并锁定物品，请在 2 小时内完成支付（支付后电子租赁合同立即生效并通知出租人交付）。<strong class="rent-early-tip">提前归还仅退押金，不退还剩余租金。</strong>
        </p>
        <el-button
          type="primary"
          size="large"
          class="rent-submit"
          :loading="busy"
          :disabled="item.status !== 'ON_SHELF' || (!isAllTimeRentable && !rentablePeriods.length) || isRented || isOtherCity"
          @click="rent"
        >{{ isOtherCity ? '非当前城市不可租' : (isRented ? '当前已出租' : '立即租用') }}</el-button>
      </template>
    </el-card>

    <OrderActionDialog
      v-model="rentDialogOpen"
      action="create"
      :payload="rentDialogPayload"
      :loading="busy"
      @confirm="confirmRentOrder"
    />
  </div>
</template>

<style scoped>
.item-detail-grid{margin-top:0;align-items:start}
.realname-gate-banner{margin-top:16px;padding:12px 14px;border-radius:14px;background:var(--brand-soft,#fff0f4);border:1px solid var(--brand-line,#ffd3de);display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}
.realname-gate-copy{display:flex;flex-direction:column;gap:2px;min-width:0;flex:1}
.realname-gate-copy strong{font-size:13px;font-weight:700;color:var(--ink-strong,#1d1d1d)}
.realname-gate-copy span{font-size:12px;color:var(--muted,#595959);line-height:1.45}
.detail-image-wrap{position:relative;border-radius:14px;overflow:hidden;background:var(--grover-surface,#f5f5f5);margin:-20px -20px 0;outline:none}
.gallery-stage{position:relative;width:100%;aspect-ratio:16/9;overflow:hidden;background:var(--grover-surface,#f5f5f5)}
.gallery-track{display:flex;width:100%;height:100%;will-change:transform}
.gallery-track.is-animating{transition:transform .38s cubic-bezier(.22,1,.36,1)}
.gallery-slide{flex:0 0 100%;width:100%;height:100%}
.gallery-slide .detail-image{width:100%;height:100%;aspect-ratio:auto}
.detail-image--art{object-fit:contain;padding:28px;background:#fff}
.detail-image{width:100%;aspect-ratio:16/9;display:block}
.detail-badge{position:absolute;top:14px;left:14px;z-index:2;background:rgba(255,255,255,.92);backdrop-filter:blur(6px);border-radius:999px;padding:5px 16px;font-size:12px;font-weight:600;color:var(--grover-ink,#282828)}
.gallery-nav{position:absolute;top:50%;z-index:2;transform:translateY(-50%);width:36px;height:36px;border:none;border-radius:50%;background:rgba(20,20,20,.45);color:#fff;display:grid;place-items:center;cursor:pointer;backdrop-filter:blur(4px);transition:background-color .15s ease,transform .15s ease}
.gallery-nav:hover{background:rgba(20,20,20,.72)}
.gallery-nav:active{transform:translateY(-50%) scale(.92)}
.gallery-nav--prev{left:12px}
.gallery-nav--next{right:12px}
.gallery-counter{position:absolute;right:14px;bottom:12px;z-index:2;padding:3px 10px;border-radius:999px;background:rgba(20,20,20,.58);color:#fff;font-size:12px;font-weight:600;font-variant-numeric:tabular-nums;backdrop-filter:blur(4px)}
.detail-thumbs{display:flex;gap:10px;padding:12px 0 2px;overflow-x:auto;scrollbar-width:thin}
.detail-thumb{flex:0 0 72px;height:56px;padding:0;border:2px solid transparent;border-radius:10px;overflow:hidden;background:var(--grover-surface,#f5f5f5);cursor:pointer;opacity:.72;transition:border-color .15s ease,opacity .15s ease,transform .15s ease}
.detail-thumb:hover{opacity:1}
.detail-thumb.is-active{border-color:var(--brand,#fe1251);opacity:1}
.detail-thumb img{width:100%;height:100%;object-fit:cover;display:block}
.detail-info{padding-top:20px}
.detail-info h1{font-size:26px;font-weight:700;color:var(--grover-ink,#282828);margin:0 0 8px;letter-spacing:-0.01em}
.detail-meta-row{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin:0 0 14px}
.detail-actions-row{display:flex;gap:10px;flex-wrap:wrap;margin-top:18px}
.fav-btn{margin:0}
.fav-btn .fav-star{margin-right:5px;line-height:1}
.fav-btn .fav-star.is-saved{color:var(--star,#ffb300)}

.pickup-owner-box{margin-bottom:10px}
.pickup-owner-head{display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin-bottom:6px}
.pickup-owner-tag{display:inline-flex;align-items:center;padding:2px 9px;border-radius:999px;background:var(--brand-soft,#fff0f4);border:1px solid var(--brand-line,#ffd3de);color:var(--brand,#fe1251);font-size:11.5px;font-weight:700}
.pickup-owner-contact{font-size:12.5px;color:var(--grover-muted,#545454);font-variant-numeric:tabular-nums}
.pickup-place{margin:0 0 6px;font-size:15px;font-weight:600}
.pickup-address{margin:0 0 10px;font-size:13px}
.pickup-coord{margin:0;font-size:13px;font-variant-numeric:tabular-nums;display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.description{line-height:1.9;white-space:pre-wrap;overflow-wrap:anywhere;color:var(--grover-muted,#545454)}

.apply-addr-card{width:100%;padding:12px 14px;border-radius:14px;border:1px solid var(--line-strong,#e2e2e2);background:var(--surface-2,#fbfbfb);line-height:1.5}
.apply-addr-head{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:5px}
.apply-addr-label{font-size:12px;font-weight:700;color:var(--ink-strong,#1d1d1d)}
.apply-addr-meta{display:flex;align-items:center;gap:7px;flex-wrap:wrap;font-size:13px;color:var(--ink-strong,#1d1d1d);margin-bottom:3px}
.apply-addr-phone{font-size:12.5px;color:var(--muted,#595959);font-variant-numeric:tabular-nums}
.apply-addr-badge{display:inline-flex;align-items:center;padding:0 8px;height:20px;border-radius:999px;background:var(--brand-soft,#fff0f4);border:1px solid var(--brand-line,#ffd3de);color:var(--brand,#fe1251);font-size:11px;font-weight:700}
.apply-addr-detail{margin:0;font-size:12.5px;color:var(--ink,#333);word-break:break-all}
.apply-addr-note{margin:5px 0 0;font-size:11.5px;color:var(--subtle,#6f6f6f);line-height:1.45}

.detail-section{margin-top:28px;padding-top:24px;border-top:1px solid var(--grover-border-light,#efefef)}
.detail-section h3{font-size:15px;font-weight:700;color:var(--grover-ink,#282828);margin:0 0 14px}
.owner-row{display:flex;align-items:center;gap:14px;flex-wrap:wrap}
.owner-info{min-width:0;flex:1}
.owner-mgmt{display:flex;flex-direction:column;gap:10px;margin:16px 0 4px}
.owner-mgmt-row{display:flex;align-items:center;gap:10px;margin:0;font-size:13px}
.owner-mgmt-tip{margin:0;font-size:13px;line-height:1.6}
.owner-mgmt-btn{width:100%;margin:0 !important;display:flex;justify-content:center}
.owner-mgmt-btn + .owner-mgmt-btn{margin-top:8px !important}
.owner-avatar{width:42px;height:42px;border-radius:999px;background:#fff;border:1px solid var(--line,#ececec);display:flex;align-items:center;justify-content:center;overflow:hidden;flex:none}
.owner-avatar img{width:100%;height:100%;object-fit:cover;display:block}
.owner-name{display:flex;align-items:center;gap:8px;flex-wrap:wrap;font-weight:600;margin:0 0 2px;color:var(--grover-ink,#282828)}
.followed-badge{display:inline-flex;align-items:center;padding:1px 7px;border-radius:999px;background:var(--brand-soft,#fff0f4);border:1px solid var(--brand-line,#ffd3de);color:var(--brand,#fe1251);font-size:11px;font-weight:600;line-height:1.5}
.owner-follow-btn{display:inline-flex;align-items:center;justify-content:center;gap:5px;min-width:96px;height:34px;padding:0 14px;border-radius:999px;border:1.5px solid var(--brand,#fe1251);background:#fff;color:var(--brand,#fe1251);font:inherit;font-size:13px;font-weight:600;cursor:pointer;transition:all .16s ease}
.owner-follow-btn:hover{background:var(--brand,#fe1251);color:#fff}
.owner-follow-btn.is-following{border-color:var(--brand-line,#ffd3de);background:var(--brand-soft,#fff0f4);color:var(--brand,#fe1251)}
.owner-follow-btn.is-following .label-following{display:inline-flex;align-items:center;gap:4px}
.owner-follow-btn.is-following .label-unfollow{display:none}
.owner-follow-btn.is-following:hover{border-color:var(--line-strong,#e2e2e2);background:var(--surface,#f7f7f7);color:var(--muted,#6b6b6b)}
.owner-follow-btn.is-following:hover .label-following{display:none}
.owner-follow-btn.is-following:hover .label-unfollow{display:inline}
.owner-follow-btn:disabled{opacity:.55;cursor:wait}

.review-item{margin-bottom:4px}
.review-meta{font-size:13px;color:var(--grover-muted,#545454);margin:0 0 4px}
.review-content{color:var(--grover-ink,#282828);margin:0}

.rent-panel{position:sticky;top:96px;align-self:start;max-height:calc(100vh - 116px);max-height:calc(100dvh - 116px);display:flex;flex-direction:column;overflow:hidden}
.rent-panel :deep(.el-card__body){min-height:0;overflow-x:hidden;overflow-y:auto;scrollbar-width:thin;scrollbar-color:rgba(0,0,0,.16) transparent}
.rent-panel :deep(.el-card__body)::-webkit-scrollbar{width:5px}
.rent-panel :deep(.el-card__body)::-webkit-scrollbar-thumb{background:rgba(0,0,0,.15);border-radius:999px}
.rent-price{font-size:34px;margin:8px 0 4px}
.rent-price small{font-size:16px;color:var(--grover-muted,#545454);font-weight:400}
.rent-deposit{color:var(--grover-muted,#545454);font-size:13px;margin:0 0 12px}
.rent-section{margin-top:20px;padding-top:18px;border-top:1px solid var(--grover-border-light,#efefef)}
.rent-section h3{font-size:14px;font-weight:700;margin:0 0 10px;color:var(--grover-ink,#282828)}
.period-pill{display:inline-block;background:var(--grover-surface,#f5f5f5);border-radius:999px;padding:5px 16px;font-size:13px;margin:0 8px 8px 0;color:var(--grover-muted,#545454)}
.period-pill--alltime{background:var(--brand-soft,#fff0f4);border:1px solid var(--brand-line,#ffd3de);color:var(--brand-deep,#cf0d40);font-weight:600}
.rent-form{margin-top:20px}
.remark-input{width:100%;display:flex;flex-direction:column;border:1px solid var(--line-strong,#e2e2e2);border-radius:14px;background:#fff;padding:10px 14px 8px;box-shadow:0 2px 10px rgba(0,0,0,.025);transition:border-color .16s ease,box-shadow .16s ease,background-color .16s ease}
.remark-input:hover:not(.is-disabled){border-color:#d0d0d0}
.remark-input:focus-within:not(.is-disabled){background:#fff;border-color:var(--brand-line,#ffd3de);box-shadow:0 0 0 3px rgba(254,18,81,.12)}
.remark-input.is-disabled{background:var(--surface,#f7f7f7);border-color:var(--line,#f1f1f1);box-shadow:none;cursor:not-allowed}
.remark-input :deep(.el-textarea__inner){display:block;width:100%;min-height:42px !important;max-height:132px;padding:0;border:none;border-radius:0;outline:none;resize:none;box-shadow:none !important;background:transparent;font-size:13px;line-height:1.5;color:var(--ink,#333);overflow-y:auto}
.remark-input :deep(.el-textarea__inner::placeholder){color:var(--subtle,#6f6f6f)}
.remark-input :deep(.el-textarea__inner:hover),
.remark-input :deep(.el-textarea__inner:focus){box-shadow:none !important}
.remark-input :deep(.el-textarea__inner::-webkit-scrollbar){width:7px}
.remark-input :deep(.el-textarea__inner::-webkit-scrollbar-thumb){background:#dcdcdc;border-radius:4px;border:2px solid transparent;background-clip:content-box}
.remark-input :deep(.el-textarea__inner::-webkit-scrollbar-thumb:hover){background:#bdbdbd;background-clip:content-box}
.remark-input :deep(.el-input__count){position:static;align-self:flex-end;margin-top:4px;padding:0;background:transparent;font-size:11.5px;line-height:1.2;color:var(--subtle,#6f6f6f);font-variant-numeric:tabular-nums}
.rent-total{display:flex;justify-content:space-between;align-items:center;padding:16px 0;border-top:1px solid var(--grover-border-light,#efefef);margin-top:4px}
.rent-total span{color:var(--grover-muted,#545454);font-size:14px}
.rent-total strong{font-size:24px}
.rent-hint{font-size:12px;margin:4px 0 18px;line-height:1.6}
.rent-early-tip{color:#b45309;font-weight:700}
.rent-submit{width:100%;font-size:16px}
.large{height:280px;border-radius:14px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:12px;font-size:16px}

@media (max-width: 850px) {
  .rent-panel {
    position: static;
    max-height: none;
    overflow: visible;
  }
  .rent-panel :deep(.el-card__body) {
    overflow-y: visible;
  }
}
</style>
