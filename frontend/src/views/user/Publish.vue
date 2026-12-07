<script setup>
import { ref, reactive, onMounted, onBeforeUnmount, watch, computed, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/api/request'
import { uploadItemImage } from '@/api/item'
import { RENTAL_MODE, RENTAL_MODE_META } from '@/utils/constants'

const route = useRoute()
const router = useRouter()
const id = ref(route.query.id)
const busy = ref(false)
const periodBusy = ref(false)
const MAX_IMAGES = 9
const categories = ref([])
const periods = ref([])
const range = ref([])
const gallery = ref([])
const addresses = ref([])
const guess = ref('')
let focusTimer = null
let galleryUidSeq = 0

function makeGalleryUid() {
  return `img_${Date.now()}_${++galleryUidSeq}`
}

function revokeEntryBlob(entry) {
  if (entry?.previewUrl && entry.previewUrl.startsWith('blob:')) {
    URL.revokeObjectURL(entry.previewUrl)
  }
}

function clearGallery() {
  gallery.value.forEach(revokeEntryBlob)
  gallery.value = []
}

function hydrateGallery(v) {
  clearGallery()
  const urls = []
  const pushUnique = (u) => {
    const s = String(u || '').trim()
    if (s && !urls.includes(s)) urls.push(s)
  }
  pushUnique(v?.coverImage)
  if (Array.isArray(v?.images)) {
    v.images.forEach(pushUnique)
  }
  gallery.value = urls.slice(0, MAX_IMAGES).map((url) => ({
    uid: makeGalleryUid(),
    url,
    file: null,
    previewUrl: url
  }))
}

const EMPTY_FORM = () => ({
  title: '',
  categoryId: null,
  description: '',
  location: '',
  address: '',
  latitude: null,
  longitude: null,
  dailyPrice: null,
  deposit: null,
  rentalMode: RENTAL_MODE.LONG_TERM,
  allTimeRentable: false,
  coverImage: '',
  status: '',
  auditReason: ''
})

const form = reactive(EMPTY_FORM())

function resetFormFields() {
  const fresh = EMPTY_FORM()
  Object.keys(form).forEach((k) => {
    if (!(k in fresh)) delete form[k]
  })
  Object.assign(form, fresh)
}

/** 字段 DOM 引用，用于校验失败时自动滚动定位 + 红色闪动两下 */
const fieldRefs = reactive({})
const flashingFields = reactive({})
const flashTimers = new Map()

function setFieldRef(key) {
  return (el) => {
    if (el) fieldRefs[key] = el
  }
}

function triggerFlash(keys) {
  keys.forEach((k) => {
    if (flashTimers.has(k)) clearTimeout(flashTimers.get(k))
    flashingFields[k] = false
  })
  nextTick(() => {
    // 强制重排，确保重复点击也能重新触发两次红闪动画
    void document.body.offsetHeight
    keys.forEach((k) => {
      flashingFields[k] = true
      const timer = setTimeout(() => {
        flashingFields[k] = false
        flashTimers.delete(k)
      }, 950)
      flashTimers.set(k, timer)
    })
  })
}

/** 自动提取地址信息里的默认地址（无默认标记时取第一条） */
const defaultAddr = computed(() => {
  if (!addresses.value.length) return null
  return addresses.value.find((a) => a.isDefault === 1 || a.isDefault === true) || addresses.value[0]
})

const defaultAddrFormatted = computed(() => {
  const a = defaultAddr.value
  if (!a) return ''
  const region = (a.region || '').trim()
  const detail = (a.address || '').trim()
  return region && !detail.startsWith(region) ? `${region} ${detail}` : detail
})

const addrMatchesDefault = computed(
  () => Boolean(defaultAddr.value) && (!form.address || form.address === defaultAddrFormatted.value)
)

function syncAddressFromBook() {
  const a = defaultAddr.value
  if (!a) {
    if (!id.value) {
      form.address = ''
      form.location = ''
      form.latitude = null
      form.longitude = null
    }
    return
  }
  const region = (a.region || '').trim()
  const detail = (a.address || '').trim()
  form.address = region && !detail.startsWith(region) ? `${region} ${detail}` : detail
  form.location = (a.location || region || a.label || detail).slice(0, 100)
  form.latitude = a.latitude != null ? Number(a.latitude) : null
  form.longitude = a.longitude != null ? Number(a.longitude) : null
}

const hasImage = computed(() => gallery.value.length > 0)
const hasPeriod = computed(() => Boolean(form.allTimeRentable) || (Array.isArray(range.value) && range.value.length === 2) || periods.value.length > 0)

/** 禁用今天之前的日期，与租用日历保持一致的直观体验 */
function disabledDate(d) {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return d.getTime() < today.getTime()
}

/** 根据描述自动推荐分类 */
const CATEGORY_HINTS = [
  [/相机|镜头|微单|单反|云台|三脚架|无人机|摄影|闪光灯|稳定器/i, '摄影器材'],
  [/投影|音箱|音响|麦克风|耳机|电视|K歌/i, '影音设备'],
  [/帐篷|天幕|露营|睡袋|折叠椅|野餐|户外/i, '户外露营'],
  [/电钻|电锤|角磨|锯|工具|螺丝刀|水平仪/i, '电动工具'],
  [/除湿|挂烫|空调|冰箱|净化|电饭|吹风|洗衣机/i, '家用电器'],
  [/充电宝|硬盘|键盘|鼠标|扩展坞|显示器|数据线/i, '数码配件'],
  [/吉他|琴|鼓|长笛|二胡|尤克里里|口琴/i, '乐器'],
  [/球拍|篮球|足球|跳绳|健身|哑铃|瑜伽|单车|自行车|山地车|公路车|骑行|跑步机|背包|登山/i, '运动健身']
]

let guessTimer = null
function guessCategory() {
  clearTimeout(guessTimer)
  guessTimer = setTimeout(() => {
    const text = `${form.title} ${form.description}`
    const hit = CATEGORY_HINTS.find(([re]) => re.test(text))
    if (!hit) { guess.value = ''; return }
    const cat = categories.value.find((c) => c.name === hit[1])
    if (!cat) { guess.value = ''; return }
    if (form.categoryId === cat.id) { guess.value = `已识别为「${cat.name}」`; return }
    if (!form.categoryId) {
      form.categoryId = cat.id
      guess.value = `已按描述识别为「${cat.name}」，可手动改`
    } else {
      guess.value = `这条更像「${cat.name}」`
    }
  }, 500)
}

async function loadAddresses() {
  try {
    const data = await request.get('/addresses', { silent: true })
    addresses.value = Array.isArray(data) ? data : []
  } catch {
    addresses.value = []
  }
  syncAddressFromBook()
}

async function refresh() {
  if (!id.value) return
  const v = await request.get('/items/' + id.value)
  form.title = v.title || ''
  form.categoryId = v.categoryId ?? null
  form.description = v.description || ''
  form.location = v.location || ''
  form.address = v.address || ''
  form.latitude = v.latitude ?? null
  form.longitude = v.longitude ?? null
  form.dailyPrice = v.dailyPrice != null ? Number(v.dailyPrice) : null
  form.deposit = v.deposit != null ? Number(v.deposit) : null
  form.rentalMode = v.rentalMode === RENTAL_MODE.ONE_TIME ? RENTAL_MODE.ONE_TIME : RENTAL_MODE.LONG_TERM
  form.allTimeRentable = Boolean(v.allTimeRentable)
  form.coverImage = v.coverImage || ''
  form.status = v.status || ''
  form.auditReason = v.auditReason || ''
  periods.value = v.availablePeriods || []
  hydrateGallery(v)
  if (!form.address) syncAddressFromBook()
}

async function refreshPeriods() {
  if (!id.value) return
  const list = await request.get('/items/' + id.value + '/available-periods')
  periods.value = Array.isArray(list) ? list : []
}

onMounted(async () => {
  try {
    categories.value = await request.get('/categories')
    await loadAddresses()
    await refresh()
  } catch {}
})

onBeforeUnmount(() => {
  clearTimeout(guessTimer)
  clearTimeout(focusTimer)
  flashTimers.forEach((t) => clearTimeout(t))
  flashTimers.clear()
  clearGallery()
})

watch(() => route.query.id, async (next) => {
  if (String(next || '') === String(id.value || '')) return
  id.value = next
  periods.value = []
  range.value = []
  guess.value = ''
  clearGallery()
  resetFormFields()
  syncAddressFromBook()
  try { await refresh() } catch {}
})

function onFiles(e) {
  const picked = Array.from(e.target.files || [])
  e.target.value = ''
  if (!picked.length) return
  const remaining = MAX_IMAGES - gallery.value.length
  if (remaining <= 0) {
    ElMessage.warning(`最多上传 ${MAX_IMAGES} 张图片`)
    return
  }
  let skippedType = 0
  let skippedSize = 0
  let truncated = false
  for (const f of picked) {
    if (gallery.value.length >= MAX_IMAGES) {
      truncated = true
      break
    }
    if (!/^image\/(png|jpeg|webp)$/.test(f.type)) {
      skippedType++
      continue
    }
    if (f.size > 10 * 1024 * 1024) {
      skippedSize++
      continue
    }
    gallery.value.push({
      uid: makeGalleryUid(),
      url: '',
      file: f,
      previewUrl: URL.createObjectURL(f)
    })
  }
  if (skippedType) ElMessage.warning('仅支持 PNG / JPEG / WebP 格式图片，已跳过不支持的文件')
  if (skippedSize) ElMessage.warning('单张图片不能超过 10 MB，已跳过过大文件')
  if (truncated) ElMessage.warning(`最多上传 ${MAX_IMAGES} 张图片，已保留前 ${MAX_IMAGES} 张`)
}

function removeImage(index) {
  const [removed] = gallery.value.splice(index, 1)
  revokeEntryBlob(removed)
}

function setCoverImage(index) {
  if (index <= 0 || index >= gallery.value.length) return
  const [picked] = gallery.value.splice(index, 1)
  gallery.value.unshift(picked)
}

function addLocalPeriod() {
  if (periodBusy.value) return
  if (!Array.isArray(range.value) || range.value.length !== 2) {
    return ElMessage.warning('请先在日历中选择起止日期')
  }
  const [startDate, endDate] = range.value
  const overlap = periods.value.some((p) => p.startDate <= endDate && p.endDate >= startDate)
  if (overlap) return ElMessage.warning('所选租期与已有可租时段重叠，请调整日期')
  if (id.value) {
    addRemotePeriod(startDate, endDate)
  } else {
    periods.value.push({ id: `local_${Date.now()}`, startDate, endDate })
    range.value = []
  }
}

async function addRemotePeriod(startDate, endDate) {
  if (periodBusy.value) return
  periodBusy.value = true
  try {
    await request.post('/items/' + id.value + '/available-periods', { startDate, endDate })
    range.value = []
    await refreshPeriods()
    ElMessage.success('可租时段已添加')
  } catch {} finally {
    periodBusy.value = false
  }
}

async function removePeriod(p) {
  if (periodBusy.value) return
  if (!id.value || String(p.id).startsWith('local_')) {
    periods.value = periods.value.filter((x) => x.id !== p.id)
    return
  }
  try {
    await ElMessageBox.confirm('确认删除此可租时段？', '提示')
  } catch {
    return
  }
  periodBusy.value = true
  try {
    await request.delete(`/items/${id.value}/available-periods/${p.id}`)
    await refreshPeriods()
  } catch {} finally {
    periodBusy.value = false
  }
}

/** 校验全部必填项：点击发布后定位到首个未填项，并触发红色闪动两下 */
function validateAll() {
  const missing = []
  if (!hasImage.value) missing.push({ key: 'image', label: '物品图片' })
  if (!(form.description || '').trim()) missing.push({ key: 'description', label: '物品描述' })
  if (!form.categoryId) missing.push({ key: 'categoryId', label: '分类' })
  if (!(form.title || '').trim()) missing.push({ key: 'title', label: '标题' })
  if (form.dailyPrice == null || !(Number(form.dailyPrice) > 0)) missing.push({ key: 'dailyPrice', label: '日租金' })
  if (form.deposit == null || form.deposit === '' || Number(form.deposit) < 0) missing.push({ key: 'deposit', label: '押金' })
  if (!hasPeriod.value) missing.push({ key: 'periods', label: '可租用日期' })
  if (!(form.address || '').trim()) missing.push({ key: 'address', label: '默认地址' })

  if (!missing.length) return true

  ElMessage.warning(`请完善以下信息：${missing.map((m) => m.label).join('、')}`)
  const firstKey = missing[0].key
  const firstEl = fieldRefs[firstKey]
  if (firstEl) {
    firstEl.scrollIntoView({ behavior: 'smooth', block: 'center' })
    const focusable = firstEl.querySelector?.('input:not([type="file"]), textarea, button')
    if (focusable) {
      clearTimeout(focusTimer)
      focusTimer = setTimeout(() => focusable.focus({ preventScroll: true }), 260)
    }
  }
  triggerFlash(missing.map((m) => m.key))
  return false
}

async function save() {
  if (!validateAll()) return

  // 合并日历框中尚未点“添加”的已选日期，用户只需选完日期直接点发布即可
  const isAllTime = Boolean(form.allTimeRentable)
  const pendingPeriods = isAllTime ? [] : periods.value.map((p) => ({ startDate: p.startDate, endDate: p.endDate }))
  if (!isAllTime && Array.isArray(range.value) && range.value.length === 2) {
    const [startDate, endDate] = range.value
    const overlap = pendingPeriods.some((p) => p.startDate <= endDate && p.endDate >= startDate)
    if (overlap) {
      ElMessage.warning('日历中新选择的租期与已有可租时段重叠，请调整或清空后再保存')
      return
    }
    pendingPeriods.push({ startDate, endDate })
  }

  busy.value = true
  let createdOrUpdatedId = id.value
  try {
    const retainedUrls = gallery.value.filter((g) => g.url && !g.file).map((g) => g.url)
    const basePayload = {
      title: form.title.trim(),
      categoryId: form.categoryId,
      description: form.description.trim(),
      location: form.location,
      address: form.address,
      latitude: form.latitude,
      longitude: form.longitude,
      dailyPrice: Number(form.dailyPrice),
      deposit: Number(form.deposit),
      rentalMode: form.rentalMode || RENTAL_MODE.LONG_TERM,
      allTimeRentable: isAllTime,
      coverImage: retainedUrls[0] || ''
    }
    const wasCreating = !id.value
    const wasResubmit = form.status === 'REJECTED_APPROVAL' || form.status === 'DELISTED'
    const firstPayload = wasCreating
      ? { ...basePayload, availablePeriods: pendingPeriods }
      : { ...basePayload, images: retainedUrls }

    const v = await request[wasCreating ? 'post' : 'put']('/items' + (wasCreating ? '' : '/' + id.value), firstPayload)
    createdOrUpdatedId = v.id
    id.value = v.id

    // 新建成功后立即同步 URL 与远端时段，避免后续图片上传失败导致半创建脏状态
    if (wasCreating) {
      await router.replace('/publish?id=' + id.value)
      await refreshPeriods().catch(() => {})
    }

    // 编辑模式下，若选择指定时段且日历框里选了新租期，一并提交
    if (!wasCreating && !isAllTime && Array.isArray(range.value) && range.value.length === 2) {
      const [startDate, endDate] = range.value
      await request.post('/items/' + id.value + '/available-periods', { startDate, endDate })
      range.value = []
    }

    // 逐张上传新选择的本地图片，上传完成后保留在原槽位以维持顺序
    let uploadedAny = false
    for (const entry of gallery.value) {
      if (!entry.file) continue
      const up = await uploadItemImage(id.value, entry.file)
      if (!up?.url) throw new Error('图片上传失败，请重试')
      revokeEntryBlob(entry)
      entry.url = up.url
      entry.previewUrl = up.url
      entry.file = null
      uploadedAny = true
    }

    // 统一按当前图集顺序同步 coverImage 与 item_image.sort
    const finalUrls = gallery.value.map((g) => g.url).filter(Boolean)
    if (finalUrls.length && (wasCreating || uploadedAny)) {
      await request.put('/items/' + id.value, {
        ...basePayload,
        coverImage: finalUrls[0],
        images: finalUrls
      })
    }
    form.coverImage = finalUrls[0] || ''

    range.value = []
    window.dispatchEvent(new CustomEvent('zuzuxia:notifications-updated'))
    if (wasCreating || wasResubmit) {
      ElMessage.success(v.status === 'PENDING_REVIEW' ? '已提交上架审核，管理员审核通过后将自动上架' : '物品已发布成功')
      await router.push('/items/mine')
      return
    }
    await router.replace('/publish?id=' + id.value)
    await refresh()
    ElMessage.success(v.status === 'PENDING_REVIEW' ? '已提交审核，通过后自动上架' : '修改已保存')
  } catch {
    if (createdOrUpdatedId) {
      await router.replace('/publish?id=' + createdOrUpdatedId).catch(() => {})
    }
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="pub">
    <header class="pub-head">
      <h1>{{ id ? '编辑闲置' : '发布闲置' }}</h1>
      <p class="pub-sub">完善下方所有信息后即可发布，租金、押金与可租日期随时可调整。</p>
    </header>

    <el-alert
      v-if="id && form.status === 'REJECTED_APPROVAL'"
      type="error"
      show-icon
      :closable="false"
      style="margin-bottom: 16px"
      :title="`审核未通过：${form.auditReason || '请核对物品信息后修改'}`"
      description="修改完成后点击下方「保存并重新提交审核」，管理员审核通过后将自动上架。"
    />
    <el-alert
      v-else-if="id && form.status === 'DELISTED'"
      type="error"
      show-icon
      :closable="false"
      style="margin-bottom: 16px"
      title="该物品已被管理员违规下架"
      description="请按平台规范整改物品图文信息，点击下方「保存并重新提交审核」后将重新进入审核队列。"
    />
    <el-alert
      v-else-if="id && form.status === 'PENDING_REVIEW'"
      type="warning"
      show-icon
      :closable="false"
      style="margin-bottom: 16px"
      title="当前物品正在等待平台管理员审核"
      description="审核通过后将自动上架至全部物品页，你可在「我的发布」随时查看最新审核状态。"
    />

    <!-- ① 基础信息 -->
    <section class="block">
      <div class="block-head">
        <h2>基础信息</h2>
        <span class="block-note">图是买家最先看的，尽量拍清楚成色和配件</span>
      </div>

      <div :ref="setFieldRef('image')" class="pic-section" :class="{ 'is-flash-error': flashingFields.image }">
        <div class="pic-section-head">
          <span class="field-label">物品图片（{{ gallery.length }}/{{ MAX_IMAGES }}）</span>
          <span class="pic-section-tip">支持多选上传，首张将作为商品封面，可点击「设为封面」调整顺序</span>
        </div>
        <div class="pic-grid">
          <div v-for="(img, idx) in gallery" :key="img.uid" class="pic-item">
            <img :src="img.previewUrl" :alt="`物品图片 ${idx + 1}`" />
            <span v-if="idx === 0" class="pic-cover-tag">封面</span>
            <button
              type="button"
              class="pic-remove-btn"
              aria-label="删除图片"
              @click="removeImage(idx)"
            >
              <el-icon :size="12"><Close /></el-icon>
            </button>
            <button
              v-if="idx > 0"
              type="button"
              class="pic-set-cover-btn"
              @click="setCoverImage(idx)"
            >设为封面</button>
          </div>

          <label v-if="gallery.length < MAX_IMAGES" class="pic-box">
            <input type="file" multiple accept="image/png,image/jpeg,image/webp" @change="onFiles" />
            <span class="pic-hint">
              <el-icon :size="22"><Plus /></el-icon>
              <em>{{ gallery.length ? '继续添加' : '添加图片' }}</em>
              <i>PNG / JPG / WebP</i>
            </span>
          </label>
        </div>
      </div>

      <div :ref="setFieldRef('description')" class="pic-side" :class="{ 'is-flash-error': flashingFields.description }">
        <span class="field-label">物品描述</span>
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="5"
          maxlength="1500"
          show-word-limit
          placeholder="写清楚：什么型号、几成新、配件齐不齐、有无磕碰。例如：捷安特 ATX 山地车，27.5 寸，车架无磕碰，带车锁和前后灯，适合 170–180cm。"
          @input="guessCategory"
        />
        <div class="guess-line">
          <template v-if="guess">
            <el-icon :size="13"><MagicStick /></el-icon>{{ guess }}
          </template>
          <template v-else>
            <span class="muted">写几句，会自动帮你推荐分类</span>
          </template>
        </div>
      </div>

      <div class="field-row">
        <label :ref="setFieldRef('categoryId')" class="field" :class="{ 'is-flash-error': flashingFields.categoryId }">
          <span class="field-label">分类</span>
          <el-select v-model="form.categoryId" placeholder="选择分类">
            <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </label>
        <label :ref="setFieldRef('title')" class="field" :class="{ 'is-flash-error': flashingFields.title }">
          <span class="field-label">标题</span>
          <el-input v-model="form.title" maxlength="60" placeholder="例如：佳能 EOS R6 微单相机 95新" @input="guessCategory" />
        </label>
      </div>
    </section>

    <!-- ② 价格 -->
    <section class="block">
      <div class="block-head">
        <h2>价格</h2>
        <span class="block-note">押金只是冻结，归还验收通过后原额退回钱包</span>
      </div>
      <div class="field-row">
        <label :ref="setFieldRef('dailyPrice')" class="field" :class="{ 'is-flash-error': flashingFields.dailyPrice }">
          <span class="field-label">日租金（元）</span>
          <el-input-number v-model="form.dailyPrice" :min="0.01" :max="999999" :precision="2" placeholder="输入每日租金" controls-position="right" />
        </label>
        <label :ref="setFieldRef('deposit')" class="field" :class="{ 'is-flash-error': flashingFields.deposit }">
          <span class="field-label">押金（元）</span>
          <el-input-number v-model="form.deposit" :min="0" :max="999999" :precision="2" placeholder="输入押金金额" controls-position="right" />
        </label>
        <p class="price-hint">
          租 3 天预估到手
          <strong>¥{{ ((Number(form.dailyPrice) || 0) * 3).toFixed(0) }}</strong>
          ，另冻结押金 ¥{{ Number(form.deposit) || 0 }}
        </p>
      </div>
    </section>

    <!-- ③ 租期与取货地址 -->
    <section class="block">
      <div class="block-head">
        <h2>租期与取货地址</h2>
        <span class="block-note">设定可租用日期，取货地址将自动提取你的默认地址</span>
      </div>

      <!-- 租赁模式（仅出租方自己可见） -->
      <div class="sub-section">
        <div class="mode-label-row">
          <span class="field-label">租赁模式</span>
          <span class="mode-private-tip">仅自己可见，不会向其他用户展示</span>
        </div>
        <div class="rental-mode-group" role="radiogroup" aria-label="租赁模式">
          <button
            v-for="modeKey in [RENTAL_MODE.LONG_TERM, RENTAL_MODE.ONE_TIME]"
            :key="modeKey"
            type="button"
            role="radio"
            class="rental-mode-btn"
            :class="{ 'is-active': form.rentalMode === modeKey }"
            :aria-checked="form.rentalMode === modeKey"
            @click="form.rentalMode = modeKey"
          >
            <strong>{{ RENTAL_MODE_META[modeKey].label }}</strong>
            <span>{{ RENTAL_MODE_META[modeKey].desc }}</span>
          </button>
        </div>
      </div>

      <!-- 可租用日期：支持指定可租时段或全时段可租 -->
      <div :ref="setFieldRef('periods')" class="sub-section" :class="{ 'is-flash-error': flashingFields.periods }">
        <div class="mode-label-row">
          <span class="field-label">可租用日期（租期）</span>
          <span class="mode-private-tip">可按日历指定可租时段，或设为全时段可租</span>
        </div>
        <div class="rental-mode-group" role="radiogroup" aria-label="可租时段模式">
          <button
            type="button"
            role="radio"
            class="rental-mode-btn"
            :class="{ 'is-active': !form.allTimeRentable }"
            :aria-checked="!form.allTimeRentable"
            @click="form.allTimeRentable = false"
          >
            <strong>指定可租时段</strong>
            <span>自定义一段或多段可出租日期，仅所选日期支持租用</span>
          </button>
          <button
            type="button"
            role="radio"
            class="rental-mode-btn"
            :class="{ 'is-active': form.allTimeRentable }"
            :aria-checked="form.allTimeRentable"
            @click="form.allTimeRentable = true"
          >
            <strong>全时段可租</strong>
            <span>今日起任意日期均可租用，无需手动维护可租时段</span>
          </button>
        </div>

        <template v-if="!form.allTimeRentable">
          <div class="period-input-row">
            <el-date-picker
              v-model="range"
              type="daterange"
              value-format="YYYY-MM-DD"
              range-separator="至"
              start-placeholder="选择可租开始日期"
              end-placeholder="选择可租结束日期"
              :disabled-date="disabledDate"
              class="period-calendar"
            />
            <el-button :loading="periodBusy" @click="addLocalPeriod">添加多个时段</el-button>
          </div>
          <div v-if="periods.length" class="period-tags">
            <el-tag v-for="p in periods" :key="p.id" closable effect="plain" @close="removePeriod(p)">
              {{ p.startDate }} 至 {{ p.endDate }}
            </el-tag>
          </div>
        </template>
        <div v-else class="alltime-tip">
          <el-icon :size="15"><Calendar /></el-icon>
          <span>已设为「全时段可租」：今日起任意未被占用的日期均可被租用。</span>
        </div>
      </div>

      <!-- 自动提取的地址展示（无需手动填写） -->
      <div :ref="setFieldRef('address')" class="sub-section" :class="{ 'is-flash-error': flashingFields.address }">
        <div class="addr-label-row">
          <span class="field-label">取货地址（自动提取自默认地址）</span>
          <router-link class="addr-manage-link" to="/address">管理默认地址 →</router-link>
        </div>
        <div v-if="defaultAddr || form.address" class="addr-auto-card">
          <span class="addr-auto-pin"><el-icon :size="18"><Location /></el-icon></span>
          <div class="addr-auto-body">
            <div class="addr-auto-top">
              <strong>{{ addrMatchesDefault ? (defaultAddr?.receiverName || '当前默认地址') : '已保存取货地址' }}</strong>
              <span v-if="addrMatchesDefault && defaultAddr?.receiverPhone" class="addr-auto-phone">{{ defaultAddr.receiverPhone }}</span>
              <span v-if="addrMatchesDefault" class="addr-auto-badge">默认地址</span>
            </div>
            <p class="addr-auto-detail">{{ form.address || defaultAddr?.address }}</p>
          </div>
        </div>
        <div v-else class="addr-empty-card">
          <span>你还没有设置默认地址，请先前往「地址信息」添加一条地址后再发布。</span>
          <el-button size="small" type="primary" plain @click="router.push('/address')">去添加地址</el-button>
        </div>
      </div>
    </section>

    <!-- 底部操作条 -->
    <div class="pub-bar">
      <p class="bar-hint">请确认所有信息准确无误后发布</p>
      <div class="bar-actions">
        <el-button @click="router.push('/items/mine')">我的发布</el-button>
        <el-button type="primary" size="large" :loading="busy" @click="save">
          {{ id ? (form.status === 'REJECTED_APPROVAL' || form.status === 'DELISTED' ? '保存并重新提交审核' : '保存修改') : '提交上架申请' }}
        </el-button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.pub { max-width: 1040px; margin: 0 auto; padding: 8px 0 96px; }
.pub-head { margin-bottom: 18px; }
.pub-head h1 { margin: 0 0 6px; font-family: var(--font-display); font-size: 30px; font-weight: 800; letter-spacing: -0.025em; color: var(--ink-strong, #1d1d1d); }
.pub-sub { margin: 0; color: var(--muted); font-size: 13.5px; }

.block {
  background: #fff;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: 18px;
  padding: 22px 24px 24px;
  margin-bottom: 16px;
}
.block-head { display: flex; align-items: baseline; gap: 12px; margin-bottom: 16px; flex-wrap: wrap; }
.block-head h2 { margin: 0; font-size: 16px; letter-spacing: -0.01em; }
.block-note { color: var(--subtle); font-size: 12.5px; }

.pic-section {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 2px;
  border-radius: 14px;
  margin-bottom: 16px;
}
.pic-section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.pic-section-tip { font-size: 12px; color: var(--subtle); }
.pic-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(116px, 1fr));
  gap: 12px;
}
.pic-item {
  position: relative;
  aspect-ratio: 1 / 1;
  border-radius: 14px;
  overflow: hidden;
  border: 1px solid var(--line-strong, #e2e2e2);
  background: var(--surface, #f7f7f7);
}
.pic-item img { width: 100%; height: 100%; object-fit: cover; display: block; }
.pic-cover-tag {
  position: absolute;
  top: 7px;
  left: 7px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--brand, #fe1251);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  line-height: 1.4;
}
.pic-remove-btn {
  position: absolute;
  top: 6px;
  right: 6px;
  width: 24px;
  height: 24px;
  border: none;
  border-radius: 50%;
  background: rgba(20, 20, 20, 0.62);
  color: #fff;
  display: grid;
  place-items: center;
  cursor: pointer;
  transition: background-color 0.15s ease;
}
.pic-remove-btn:hover { background: rgba(229, 57, 53, 0.92); }
.pic-set-cover-btn {
  position: absolute;
  left: 6px;
  right: 6px;
  bottom: 6px;
  padding: 4px 0;
  border: none;
  border-radius: 8px;
  background: rgba(20, 20, 20, 0.62);
  color: #fff;
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  opacity: 0;
  transition: opacity 0.15s ease, background-color 0.15s ease;
}
.pic-item:hover .pic-set-cover-btn,
.pic-set-cover-btn:focus-visible { opacity: 1; }
.pic-set-cover-btn:hover { background: var(--brand, #fe1251); }

.pic-box {
  position: relative;
  aspect-ratio: 1 / 1;
  border: 1.5px dashed var(--line-strong, #e2e2e2);
  border-radius: 14px;
  background: var(--surface, #f7f7f7);
  display: grid;
  place-items: center;
  overflow: hidden;
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}
.pic-box:hover { border-color: var(--brand); background: var(--brand-soft, #fff0f4); }
.pic-box input { position: absolute; inset: 0; opacity: 0; cursor: pointer; }
.pic-hint { display: flex; flex-direction: column; align-items: center; gap: 4px; color: var(--subtle); text-align: center; padding: 8px; }
.pic-hint em { font-style: normal; font-size: 12.5px; font-weight: 600; color: var(--ink); }
.pic-hint i { font-style: normal; font-size: 10.5px; }

.pic-side { display: flex; flex-direction: column; gap: 6px; border-radius: 12px; }
.pic-side :deep(.el-textarea__inner) { border-radius: 12px; font-size: 13.5px; line-height: 1.7; }
.guess-line { display: flex; align-items: center; gap: 6px; font-size: 12.5px; color: var(--brand); min-height: 18px; }

.field-row { display: flex; gap: 16px; flex-wrap: wrap; margin-top: 16px; }
.field { display: flex; flex-direction: column; gap: 6px; flex: 1; min-width: 220px; border-radius: 10px; }
.field-label { font-size: 13px; font-weight: 600; color: var(--ink); }
.field :deep(.el-input-number) { width: 100%; }
.field :deep(.el-input__inner) { text-align: left; }
.price-hint { flex: 1 0 100%; margin: 0; font-size: 12.5px; color: var(--subtle); }
.price-hint strong { color: var(--brand); font-size: 15px; }

.sub-section { display: flex; flex-direction: column; gap: 10px; border-radius: 14px; padding: 2px; }
.sub-section + .sub-section { margin-top: 20px; padding-top: 20px; border-top: 1px dashed var(--line, #f1f1f1); }

/* 租赁模式选择 */
.mode-label-row { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.mode-private-tip { font-size: 12px; color: var(--subtle); }
.rental-mode-group { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.rental-mode-btn {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  padding: 13px 16px;
  border-radius: 14px;
  border: 1.5px solid var(--line-strong, #e2e2e2);
  background: #fff;
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: border-color 0.16s ease, background-color 0.16s ease, box-shadow 0.16s ease;
}
.rental-mode-btn strong { font-size: 14px; font-weight: 700; color: var(--ink-strong, #1d1d1d); }
.rental-mode-btn span { font-size: 12px; color: var(--muted, #6b6b6b); line-height: 1.45; }
.rental-mode-btn:hover { border-color: var(--brand-line, #ffd3de); background: var(--surface-2, #fbfbfb); }
.rental-mode-btn.is-active {
  border-color: var(--brand, #fe1251);
  background: var(--brand-soft, #fff0f4);
  box-shadow: 0 0 0 3px rgba(254, 18, 81, 0.08);
}
.rental-mode-btn.is-active strong { color: var(--brand, #fe1251); }

/* 可租日期 */
.period-input-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.period-calendar { flex: 1; min-width: 280px; max-width: 440px; }
.period-tags { display: flex; gap: 8px; flex-wrap: wrap; }
.alltime-tip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 12px 14px;
  border-radius: 12px;
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand-deep, #cf0d40);
  font-size: 13px;
  font-weight: 600;
}

/* 自动提取的地址卡片 */
.addr-label-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.addr-manage-link { font-size: 12.5px; font-weight: 600; color: var(--brand); text-decoration: none; }
.addr-manage-link:hover { text-decoration: underline; }
.addr-auto-card {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 14px 16px;
  border-radius: 14px;
  border: 1px solid var(--line-strong, #e7e7e7);
  background: var(--surface, #fafafa);
}
.addr-auto-pin {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: var(--brand-soft, #fff0f4);
  color: var(--brand);
  display: grid;
  place-items: center;
  flex: none;
}
.addr-auto-body { flex: 1; min-width: 0; }
.addr-auto-top { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.addr-auto-top strong { font-size: 14px; color: var(--ink-strong, #222); }
.addr-auto-phone { font-size: 12.5px; color: var(--muted); font-variant-numeric: tabular-nums; }
.addr-auto-badge {
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  color: var(--brand);
  font-size: 11px;
  font-weight: 700;
}
.addr-auto-detail { margin: 5px 0 0; font-size: 13px; color: var(--muted); line-height: 1.5; }
.addr-empty-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 16px;
  border-radius: 14px;
  border: 1px dashed var(--line-strong, #dcdcdc);
  background: #fafafa;
  font-size: 13px;
  color: var(--muted);
}

/* ── 未填项红框闪动两下 ── */
@keyframes errorFlashTwice {
  0%, 100% {
    box-shadow: 0 0 0 0 rgba(229, 57, 53, 0);
    border-color: inherit;
    background-color: transparent;
  }
  50% {
    box-shadow: 0 0 0 4px rgba(229, 57, 53, 0.28);
    border-color: #e53935;
    background-color: #fff2f2;
  }
}

.pic-section.is-flash-error .pic-box {
  animation: errorFlashTwice 0.42s ease-in-out 2;
  border-color: #e53935;
}
.is-flash-error :deep(.el-input__wrapper),
.is-flash-error :deep(.el-textarea__inner),
.is-flash-error :deep(.el-select__wrapper),
.is-flash-error :deep(.el-date-editor.el-input__wrapper) {
  animation: errorFlashTwice 0.42s ease-in-out 2;
  box-shadow: 0 0 0 1.5px #e53935 inset !important;
}
.sub-section.is-flash-error .addr-empty-card,
.sub-section.is-flash-error .addr-auto-card {
  animation: errorFlashTwice 0.42s ease-in-out 2;
  border-color: #e53935;
}

.pub-bar {
  position: sticky;
  bottom: 12px;
  z-index: 5;
  box-shadow: 0 12px 28px rgba(0, 0, 0, 0.08);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-top: 10px;
  padding: 14px 22px;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(10px);
  border: 1px solid var(--line, #f1f1f1);
  border-radius: 18px;
}
.bar-hint { margin: 0; font-size: 13px; color: var(--muted); }
.bar-actions { display: flex; gap: 10px; }
.bar-actions :deep(.el-button--primary) { min-width: 132px; border-radius: 999px; }

@media (max-width: 680px) {
  .pic-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .pic-set-cover-btn { opacity: 1; }
  .rental-mode-group { grid-template-columns: 1fr; }
}
</style>
