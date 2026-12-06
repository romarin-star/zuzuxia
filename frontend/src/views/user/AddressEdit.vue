<script setup>
/**
 * 独立地址编辑页（新建 / 修改收货与取货地址）。
 *
 * 采用左右双栏布局：左侧结构化表单（已移除邮编），右侧常态展开的交互地图；
 * 支持双向同步：点击地图/搜索回填详细地址，填写详细地址也可一键或自动正向定位地图。
 */
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listAddresses, saveAddress, updateAddress } from '@/api/address'
import AddressMapPicker from '@/components/AddressMapPicker.vue'
import { parseSmartAddress } from '@/utils/addressParser'

const route = useRoute()
const router = useRouter()

const editingId = computed(() => {
  const n = Number(route.params.id)
  return Number.isSafeInteger(n) && n > 0 ? n : null
})
const pageTitle = computed(() => (editingId.value ? '修改地址' : '添加地址'))

const formRef = ref(null)
const mapPickerRef = ref(null)
const loading = ref(false)
const saving = ref(false)
const locatingFromText = ref(false)
const loadError = ref('')
const smartPasteText = ref('')
const smartHint = ref('')

let autoLocateTimer = null
let suppressAutoLocate = false

const form = reactive({
  receiverName: '',
  receiverPhone: '',
  region: '',
  address: '',
  location: '',
  isDefault: false,
  latitude: null,
  longitude: null,
  label: '常用地址'
})

const rules = {
  receiverName: [{ required: true, message: '请填写收货人姓名', trigger: 'blur' }],
  receiverPhone: [
    { required: true, message: '请填写电话或手机号', trigger: 'blur' },
    {
      validator: (_rule, value, callback) => {
        const cleaned = String(value || '').replace(/[\s-]/g, '')
        if (/^\+?\d{6,20}$/.test(cleaned)) callback()
        else callback(new Error('请输入 6–20 位数字，可带区号或短横线'))
      },
      trigger: 'blur'
    }
  ],
  address: [{ required: true, message: '请填写详细地址', trigger: 'blur' }]
}

const hasCoord = computed(() => form.latitude != null && form.longitude != null)
const canLocateFromText = computed(() => Boolean(form.region.trim() || form.address.trim()))
const isTrue = (v) => v === 1 || v === true

async function loadExisting() {
  if (!editingId.value) return
  loading.value = true
  loadError.value = ''
  try {
    const list = await listAddresses()
    const target = (Array.isArray(list) ? list : []).find((a) => Number(a.id) === editingId.value)
    if (!target) {
      loadError.value = '未找到该地址，可能已被删除'
      return
    }
    suppressAutoLocate = true
    form.receiverName = target.receiverName || ''
    form.receiverPhone = target.receiverPhone || ''
    form.region = target.region || ''
    form.address = target.address || ''
    form.location = target.location || ''
    form.isDefault = isTrue(target.isDefault)
    form.latitude = target.latitude ?? null
    form.longitude = target.longitude ?? null
    form.label = target.label || '常用地址'
    setTimeout(() => { suppressAutoLocate = false }, 50)
  } catch (e) {
    loadError.value = e?.message || '地址详情加载失败'
  } finally {
    loading.value = false
  }
}

/** 地图点击或搜索选点 → 回填表单 */
function onMapPick(picked) {
  if (!picked) return
  suppressAutoLocate = true
  clearTimeout(autoLocateTimer)
  if (picked.region) form.region = picked.region
  if (picked.address) form.address = picked.address
  if (picked.location) form.location = picked.location
  if (picked.latitude != null && picked.longitude != null) {
    form.latitude = picked.latitude
    form.longitude = picked.longitude
  }
  formRef.value?.clearValidate(['address'])
  setTimeout(() => { suppressAutoLocate = false }, 50)
}

/** 根据用户填写的详细地址正向定位地图后回写坐标（保留手填详细地址） */
function onMapLocate(located) {
  if (!located) return
  if (located.latitude != null && located.longitude != null) {
    form.latitude = located.latitude
    form.longitude = located.longitude
  }
  if (!form.region.trim() && located.region) {
    form.region = located.region
  }
  if (located.location) {
    form.location = located.location
  }
}

/** 手动点击「在地图上定位」按钮 */
async function locateMapFromAddress() {
  if (locatingFromText.value || !mapPickerRef.value) return
  clearTimeout(autoLocateTimer)
  locatingFromText.value = true
  try {
    await mapPickerRef.value.locateByAddress(form.region, form.address, { silent: false })
  } finally {
    locatingFromText.value = false
  }
}

/** 填写地区/详细地址时防抖自动同步地图中心 */
function scheduleAutoLocate() {
  if (suppressAutoLocate) return
  clearTimeout(autoLocateTimer)
  const combined = [form.region, form.address].filter(Boolean).join(' ').trim()
  if (combined.length < 4) return
  autoLocateTimer = setTimeout(async () => {
    if (!mapPickerRef.value || locatingFromText.value) return
    await mapPickerRef.value.locateByAddress(form.region, form.address, { silent: true })
  }, 950)
}

function clearCoord() {
  form.latitude = null
  form.longitude = null
  form.location = ''
}

/** 智能识别粘贴栏中的姓名、电话、省市区与详细地址，并自动联动右侧地图定位 */
async function recognizeSmartAddress() {
  const raw = smartPasteText.value.trim()
  if (!raw) {
    ElMessage.warning('请先粘贴包含姓名、电话或地址的文本')
    return
  }
  const parsed = parseSmartAddress(raw)
  if (!parsed.recognizedFields.length) {
    smartHint.value = ''
    ElMessage.warning('未识别到有效信息，请检查内容是否包含姓名、电话或省市区地址')
    return
  }

  suppressAutoLocate = true
  clearTimeout(autoLocateTimer)

  const filledProps = []
  if (parsed.receiverName) {
    form.receiverName = parsed.receiverName
    filledProps.push('receiverName')
  }
  if (parsed.receiverPhone) {
    form.receiverPhone = parsed.receiverPhone
    filledProps.push('receiverPhone')
  }
  if (parsed.region) {
    form.region = parsed.region
  }
  if (parsed.address) {
    form.address = parsed.address
    filledProps.push('address')
  }
  if (filledProps.length) {
    formRef.value?.clearValidate(filledProps)
  }

  smartHint.value = `已识别：${parsed.recognizedFields.join('、')}`
  ElMessage.success(`已智能填入：${parsed.recognizedFields.join('、')}`)

  setTimeout(() => { suppressAutoLocate = false }, 50)

  if ((parsed.region || parsed.address) && mapPickerRef.value) {
    locatingFromText.value = true
    try {
      await mapPickerRef.value.locateByAddress(form.region, form.address, { silent: true })
    } finally {
      locatingFromText.value = false
    }
  }
}

async function pasteAndRecognize() {
  if (!navigator.clipboard?.readText) {
    ElMessage.info('当前浏览器不支持一键读取剪贴板，请直接按 Ctrl+V 粘贴到输入框')
    return
  }
  try {
    const text = await navigator.clipboard.readText()
    if (!text || !text.trim()) {
      ElMessage.warning('剪贴板为空，请先复制收货信息')
      return
    }
    smartPasteText.value = text.trim()
    await recognizeSmartAddress()
  } catch {
    ElMessage.info('请直接在下方输入框内按 Ctrl+V 粘贴后点击「识别并填入」')
  }
}

function clearSmartPaste() {
  smartPasteText.value = ''
  smartHint.value = ''
}

async function submit() {
  try {
    await formRef.value?.validate()
  } catch {
    return
  }
  saving.value = true
  const payload = {
    receiverName: form.receiverName.trim(),
    receiverPhone: form.receiverPhone.replace(/[\s-]/g, ''),
    region: form.region.trim(),
    address: form.address.trim(),
    location: form.location.trim(),
    postalCode: '',
    label: form.label,
    latitude: form.latitude,
    longitude: form.longitude,
    isDefault: form.isDefault
  }
  try {
    if (editingId.value) {
      await updateAddress(editingId.value, payload)
      ElMessage.success('地址已更新')
    } else {
      await saveAddress(payload)
      ElMessage.success('地址已添加')
    }
    window.dispatchEvent(new CustomEvent('zuzuxia:address-updated'))
    router.push('/address')
  } catch {
    /* 接口层已提示 */
  } finally {
    saving.value = false
  }
}

onMounted(loadExisting)
onBeforeUnmount(() => clearTimeout(autoLocateTimer))
</script>

<template>
  <div class="addr-edit-page">
    <nav class="page-crumb" aria-label="返回导航">
      <button type="button" class="crumb-back" @click="router.push('/address')">
        <el-icon :size="14"><ArrowLeft /></el-icon>
        <span>返回地址信息</span>
      </button>
    </nav>

    <header class="page-head addr-edit-head">
      <div>
        <h1>{{ pageTitle }}</h1>
        <p class="page-sub">填写收货人与详细地址，右侧地图实时联动——既可点选地图填充地址，也可用详细地址直接定位地图。</p>
      </div>
    </header>

    <el-alert v-if="loadError" :title="loadError" type="error" show-icon :closable="false" style="margin-bottom: 18px">
      <template #default>
        <el-button link type="primary" size="small" @click="router.push('/address')">返回地址列表</el-button>
      </template>
    </el-alert>

    <div v-else v-loading="loading" class="addr-split">
      <!-- 左侧：结构化表单 -->
      <section class="addr-panel addr-form-card">
        <div class="panel-head">
          <h2>收货与取货信息</h2>
          <span v-if="hasCoord" class="coord-badge">
            <el-icon :size="12"><LocationFilled /></el-icon>
            <span>已关联地图位置</span>
          </span>
        </div>

        <!-- 仿电商智能粘贴识别栏 -->
        <div class="smart-paste-box">
          <div class="smart-paste-head">
            <div class="smart-paste-title">
              <el-icon :size="14"><MagicStick /></el-icon>
              <strong>智能识别地址</strong>
              <span v-if="smartHint" class="smart-paste-ok">{{ smartHint }}</span>
            </div>
            <button type="button" class="smart-clip-btn" @click="pasteAndRecognize">
              粘贴并识别
            </button>
          </div>
          <el-input
            v-model="smartPasteText"
            type="textarea"
            :rows="2"
            resize="none"
            class="smart-paste-input"
            placeholder="粘贴收货信息，如：张三 13800138000 四川省凉山州西昌市航天大道一段20号（支持淘宝/京东/微信格式）"
            @keydown.ctrl.enter.prevent="recognizeSmartAddress"
          />
          <div class="smart-paste-foot">
            <span class="smart-paste-tip">自动拆分收货人、电话、地区与详细地址，并同步地图定位</span>
            <div class="smart-paste-actions">
              <button
                v-if="smartPasteText.trim()"
                type="button"
                class="smart-clear-btn"
                @click="clearSmartPaste"
              >
                清空
              </button>
              <button
                type="button"
                class="smart-parse-btn"
                :disabled="!smartPasteText.trim()"
                @click="recognizeSmartAddress"
              >
                识别并填入
              </button>
            </div>
          </div>
        </div>

        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="addr-form">
          <div class="form-two-col">
            <el-form-item label="收货人" prop="receiverName">
              <el-input v-model="form.receiverName" maxlength="30" placeholder="请填写收货人姓名" />
            </el-form-item>
            <el-form-item label="电话 / 手机" prop="receiverPhone">
              <el-input v-model="form.receiverPhone" maxlength="20" placeholder="手机号或固定电话" />
            </el-form-item>
          </div>

          <el-form-item label="所在地区">
            <el-input
              v-model="form.region"
              maxlength="100"
              placeholder="例如：四川省 凉山彝族自治州 西昌市（也可在右侧地图选点）"
              @input="scheduleAutoLocate"
            />
          </el-form-item>

          <el-form-item prop="address">
            <template #label>
              <div class="addr-field-label">
                <span>详细地址</span>
                <button
                  type="button"
                  class="locate-text-btn"
                  :disabled="!canLocateFromText || locatingFromText"
                  @click="locateMapFromAddress"
                >
                  <el-icon :size="13"><Location /></el-icon>
                  <span>{{ locatingFromText ? '定位中…' : '用此地址定位地图' }}</span>
                </button>
              </div>
            </template>
            <el-input
              v-model="form.address"
              type="textarea"
              :rows="3"
              maxlength="200"
              show-word-limit
              placeholder="街道、小区名称、门牌号、楼栋单元等，填完可点击上方按钮直接定位地图"
              @input="scheduleAutoLocate"
            />
          </el-form-item>

          <div class="default-box">
            <div class="default-copy">
              <strong>设为默认地址</strong>
              <span>发布闲置与同城取货时优先使用该地址</span>
            </div>
            <el-switch v-model="form.isDefault" />
          </div>

          <div v-if="hasCoord" class="coord-row">
            <span class="coord-row-text">地图位置已关联，物品详情与订单交接页将自动展示位置</span>
            <button type="button" class="coord-clear-btn" @click="clearCoord">清除定位</button>
          </div>
        </el-form>

        <div class="form-foot">
          <el-button size="large" @click="router.push('/address')">取消</el-button>
          <el-button type="primary" size="large" :loading="saving" @click="submit">
            {{ editingId ? '保存修改' : '保存地址' }}
          </el-button>
        </div>
      </section>

      <!-- 右侧：常态展开的交互地图 -->
      <section class="addr-panel addr-map-card">
        <div class="panel-head">
          <div>
            <h2>地图选点</h2>
            <p class="panel-sub">支持搜索地标、点击地图落点，或由左侧详细地址反向定位</p>
          </div>
        </div>

        <AddressMapPicker
          ref="mapPickerRef"
          :latitude="form.latitude"
          :longitude="form.longitude"
          :region="form.region"
          :address="form.address"
          :height="440"
          @pick="onMapPick"
          @locate="onMapLocate"
        />
      </section>
    </div>
  </div>
</template>

<style scoped>
.addr-edit-page {
  max-width: 1180px;
  margin-inline: auto;
  padding-bottom: 44px;
}

.page-crumb {
  margin: 4px 0 8px;
}

.crumb-back {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px 6px 8px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--muted, #595959);
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.crumb-back:hover {
  background: var(--surface, #f7f7f7);
  color: var(--brand, #fe1251);
}

.addr-edit-head {
  padding-top: 2px;
}

.addr-split {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.18fr);
  gap: 22px;
  align-items: start;
}

.addr-panel {
  background: #fff;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: 18px;
  padding: 24px;
}

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}

.panel-head h2 {
  margin: 0;
  font-family: var(--font-display);
  font-size: 17px;
  font-weight: 800;
  letter-spacing: -0.015em;
  color: var(--ink-strong, #1d1d1d);
}

.panel-sub {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: var(--subtle, #6f6f6f);
}

.coord-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 10px;
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand, #fe1251);
  font-size: 11.5px;
  font-weight: 600;
}

.smart-paste-box {
  margin-bottom: 18px;
  padding: 13px 14px 12px;
  border-radius: 14px;
  background: linear-gradient(180deg, #fff7f9 0%, #fbfbfb 100%);
  border: 1px solid var(--brand-line, #ffd3de);
}

.smart-paste-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 8px;
}

.smart-paste-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  color: var(--brand, #fe1251);
}

.smart-paste-title strong {
  font-size: 13px;
  font-weight: 700;
  color: var(--ink-strong, #1d1d1d);
}

.smart-paste-ok {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--brand, #fe1251);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.smart-clip-btn {
  border: 0;
  background: none;
  padding: 2px 4px;
  font: inherit;
  font-size: 12px;
  font-weight: 600;
  color: var(--brand, #fe1251);
  cursor: pointer;
  flex: none;
}

.smart-clip-btn:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}

.smart-paste-input :deep(.el-textarea__inner) {
  background: #fff;
  border-radius: 10px;
  font-size: 13px;
  line-height: 1.55;
  padding: 8px 11px;
}

.smart-paste-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 9px;
}

.smart-paste-tip {
  font-size: 11.5px;
  color: var(--subtle, #7a7a7a);
  line-height: 1.4;
}

.smart-paste-actions {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  flex: none;
}

.smart-clear-btn {
  border: 0;
  background: none;
  padding: 0 2px;
  font: inherit;
  font-size: 12px;
  font-weight: 600;
  color: var(--subtle, #6f6f6f);
  cursor: pointer;
}

.smart-clear-btn:hover {
  color: var(--ink-strong, #1d1d1d);
}

.smart-parse-btn {
  height: 28px;
  padding: 0 14px;
  border: 0;
  border-radius: 999px;
  background: var(--brand, #fe1251);
  color: #fff;
  font: inherit;
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
  transition: background-color 0.15s ease, opacity 0.15s ease;
}

.smart-parse-btn:hover:not(:disabled) {
  background: var(--brand-deep, #e00d46);
}

.smart-parse-btn:disabled {
  opacity: 0.42;
  cursor: not-allowed;
}

.form-two-col {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.addr-field-label {
  display: inline-flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
}

.addr-form :deep(.el-form-item__label) {
  width: 100%;
  display: flex;
  align-items: center;
  font-weight: 600;
  color: var(--ink, #333);
}

.locate-text-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 26px;
  padding: 0 11px;
  border: 1px solid var(--brand-line, #ffd3de);
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
  font: inherit;
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, border-color 0.15s ease;
}

.locate-text-btn:hover:not(:disabled) {
  background: var(--brand, #fe1251);
  border-color: var(--brand, #fe1251);
  color: #fff;
}

.locate-text-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.default-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 16px;
  border-radius: 14px;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line, #f1f1f1);
  margin-top: 6px;
}

.default-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.default-copy strong {
  font-size: 13.5px;
  color: var(--ink-strong, #1d1d1d);
}

.default-copy span {
  font-size: 12px;
  color: var(--subtle, #6f6f6f);
}

.coord-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 12px;
  padding: 0 2px;
}

.coord-row-text {
  font-size: 12px;
  color: var(--subtle, #6f6f6f);
}

.coord-clear-btn {
  border: 0;
  background: none;
  padding: 0;
  font: inherit;
  font-size: 12px;
  font-weight: 600;
  color: var(--subtle, #6f6f6f);
  cursor: pointer;
  flex: none;
}

.coord-clear-btn:hover {
  color: var(--brand, #fe1251);
  text-decoration: underline;
}

.form-foot {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 22px;
  padding-top: 18px;
  border-top: 1px solid var(--line, #f1f1f1);
}

.form-foot :deep(.el-button--primary) {
  min-width: 128px;
}

@media (max-width: 960px) {
  .addr-split {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 600px) {
  .addr-panel {
    padding: 18px;
  }
  .form-two-col {
    grid-template-columns: 1fr;
    gap: 0;
  }
  .smart-paste-foot {
    flex-direction: column;
    align-items: stretch;
  }
  .smart-paste-actions {
    justify-content: flex-end;
  }
}
</style>
