<script setup>
/**
 * 统一交易流程确认弹窗（下单确认 / 支付租金 / 确认送达 / 确认归还 / 确认完好 / 登记损坏 / 取消订单）。
 *
 * 替代默认 ElMessageBox，提供清晰的金额明细、取货地址、逾期/提前归还规则提示与交互反馈。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  /** 'create' | 'pay' | 'deliver' | 'return' | 'finish' | 'cancel' | 'dispute' */
  action: { type: String, default: '' },
  /** 订单或下单上下文信息 */
  payload: { type: Object, default: () => ({}) },
  loading: { type: Boolean, default: false }
})

const emit = defineEmits(['update:modelValue', 'confirm', 'cancel'])

const reason = ref('')
const reasonError = ref('')
const thumbFailed = ref(false)

const DAMAGE_PRESETS = [
  '外观明显划伤或磕碰',
  '核心功能异常无法正常使用',
  '随附配件或包装缺失',
  '物品存在严重污损'
]

function close() {
  if (props.loading) return
  emit('update:modelValue', false)
  emit('cancel')
}

function money(v) {
  const n = Number(v || 0)
  return Number.isFinite(n) ? n.toFixed(2) : '0.00'
}

function todayStr() {
  const d = new Date()
  const y = d.getFullYear()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${y}-${m}-${day}`
}

function diffDays(dateA, dateB) {
  if (!dateA || !dateB) return 0
  const a = Date.parse(`${String(dateA).slice(0, 10)}T00:00:00`)
  const b = Date.parse(`${String(dateB).slice(0, 10)}T00:00:00`)
  if (!Number.isFinite(a) || !Number.isFinite(b)) return 0
  return Math.round((b - a) / 86400000)
}

const dueDate = computed(() => props.payload?.effectiveDueDate || props.payload?.endDate || '')
const earlyReturnDays = computed(() => {
  if (props.action !== 'return' || !dueDate.value) return 0
  return Math.max(0, diffDays(todayStr(), dueDate.value))
})
const overdueReturnDays = computed(() => {
  if (props.action !== 'return') return 0
  const live = Number(props.payload?.liveReturnOverdueDays) || 0
  if (live > 0) return live
  if (!dueDate.value) return 0
  return Math.max(0, diffDays(dueDate.value, todayStr()))
})

const thumbUrl = computed(() => {
  const p = props.payload || {}
  if (p.itemThumb) return p.itemThumb
  const stub = {
    id: p.itemId,
    title: p.itemTitle,
    coverImage: p.itemFirstImage || p.coverImage,
    categoryId: p.itemCategoryId,
    categoryName: p.itemCategoryName
  }
  if (!stub.title && !stub.coverImage) return ''
  return thumbFailed.value ? itemFallbackArt(stub) : itemArt(stub) || itemFallbackArt(stub)
})

const headerMeta = computed(() => {
  const p = props.payload || {}
  switch (props.action) {
    case 'create':
      return {
        tone: 'brand',
        icon: 'ShoppingBag',
        title: '确认租用订单',
        subtitle: '核对租期、取货地址与费用后下单，押金由平台冻结托管',
        confirmText: '确认租用并锁定物品',
        cancelText: '再想想'
      }
    case 'pay':
      return {
        tone: 'brand',
        icon: 'Wallet',
        title: '确认支付租金',
        subtitle: '支付完成后电子租赁合同立即生效，并自动通知出租人交付',
        confirmText: `确认支付 ¥${money(p.rentAmount)}`,
        cancelText: '稍后支付'
      }
    case 'deliver':
      return {
        tone: Number(p.liveDeliveryOverdueDays) > 0 ? 'amber' : 'blue',
        icon: 'Van',
        title: '确认物品已送达',
        subtitle: '确认将物品交付给租用人后，订单正式进入「租用中」',
        confirmText: '确认已送达',
        cancelText: '取消'
      }
    case 'return':
      return {
        tone: 'amber',
        icon: 'Box',
        title: '确认物品已归还',
        subtitle: '确认归还后将通知出租方检查物品状态并退还押金',
        confirmText: '确认已归还',
        cancelText: '暂不归还'
      }
    case 'finish':
      return {
        tone: 'emerald',
        icon: 'CircleCheckFilled',
        title: '确认归还物品完好',
        subtitle: '验收通过后将立即结算租金入账，并原额退还租用人押金',
        confirmText: '确认完好并结算',
        cancelText: '取消'
      }
    case 'dispute':
      return {
        tone: 'danger',
        icon: 'WarningFilled',
        title: '登记物品损坏',
        subtitle: '请客观说明损坏或缺失情况，提交后由平台管理员核查仲裁',
        confirmText: '提交损坏登记',
        cancelText: '取消'
      }
    case 'cancel':
      return {
        tone: p.status === 'PAID' ? 'danger' : 'neutral',
        icon: 'CircleCloseFilled',
        title: '确认取消订单',
        subtitle: p.status === 'PAID'
          ? '订单已支付生效，单方取消将退还租金与押金，并扣除 3 分信用分'
          : '待支付阶段取消将原额解冻押金，不会扣除信用分',
        confirmText: '确认取消订单',
        cancelText: '保留订单'
      }
    default:
      return {
        tone: 'brand',
        icon: 'InfoFilled',
        title: '确认操作',
        subtitle: '',
        confirmText: '确认',
        cancelText: '取消'
      }
  }
})

function appendPreset(text) {
  const cur = reason.value.trim()
  if (cur.includes(text)) return
  reason.value = cur ? `${cur}；${text}` : text
  reasonError.value = ''
}

function submit() {
  if (props.loading) return
  if (props.action === 'dispute') {
    const text = reason.value.trim()
    if (!text) {
      reasonError.value = '请填写物品损坏或异常说明'
      return
    }
    if (text.length > 255) {
      reasonError.value = '原因说明请控制在 255 字以内'
      return
    }
    reasonError.value = ''
    emit('confirm', { reason: text })
    return
  }
  emit('confirm', { reason: reason.value.trim() })
}

function onKeydown(e) {
  if (e.key === 'Escape' && props.modelValue) close()
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      reason.value = ''
      reasonError.value = ''
      thumbFailed.value = false
    }
  }
)

onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <Teleport to="body">
    <Transition name="oad-fade">
      <div
        v-if="modelValue"
        class="oad-backdrop"
        role="dialog"
        aria-modal="true"
        :aria-label="headerMeta.title"
        @click.self="close"
      >
        <div class="oad-card">
          <!-- 头部：语义图标 + 标题 + 关闭 -->
          <div class="oad-head">
            <span class="oad-icon" :class="`is-${headerMeta.tone}`" aria-hidden="true">
              <el-icon :size="22"><component :is="headerMeta.icon" /></el-icon>
            </span>
            <div class="oad-head-copy">
              <h3>{{ headerMeta.title }}</h3>
              <p v-if="headerMeta.subtitle">{{ headerMeta.subtitle }}</p>
            </div>
            <button type="button" class="oad-close" aria-label="关闭" :disabled="loading" @click="close">
              <el-icon :size="16"><Close /></el-icon>
            </button>
          </div>

          <div class="oad-body">
            <!-- 物品与租期摘要卡 -->
            <div v-if="payload.itemTitle" class="oad-item-card">
              <img
                v-if="thumbUrl"
                class="oad-thumb"
                :src="thumbUrl"
                :alt="payload.itemTitle"
                @error="thumbFailed = true"
              />
              <div class="oad-item-meta">
                <strong class="oad-item-title">{{ payload.itemTitle }}</strong>
                <div v-if="payload.startDate && payload.endDate" class="oad-item-sub">
                  <span>{{ payload.startDate }} 至 {{ payload.endDate }}</span>
                  <span v-if="payload.days">· 共 {{ payload.days }} 天</span>
                </div>
                <div v-if="payload.peerName" class="oad-item-sub">
                  <span>{{ payload.peerRole || '对方' }}：{{ payload.peerName }}</span>
                </div>
              </div>
            </div>

            <!-- 场景 1：下单确认 -->
            <template v-if="action === 'create'">
              <div class="oad-kv-box">
                <div v-if="payload.addressSummary" class="oad-kv-row">
                  <span>取货地址</span>
                  <strong class="oad-kv-wrap">{{ payload.addressSummary }}</strong>
                </div>
                <div class="oad-kv-row">
                  <span>租金小计</span>
                  <strong class="tabular-nums">¥{{ money(payload.rentAmount) }}</strong>
                </div>
                <div class="oad-kv-row">
                  <span>冻结押金（验收完好原额退还）</span>
                  <strong class="tabular-nums">¥{{ money(payload.depositAmount) }}</strong>
                </div>
                <div class="oad-kv-row is-total">
                  <span>预计合计</span>
                  <strong class="oad-money tabular-nums">¥{{ money(payload.totalAmount) }}</strong>
                </div>
              </div>

              <div class="oad-callout is-amber">
                <el-icon :size="16"><InfoFilled /></el-icon>
                <div>
                  <strong>提醒：提前归还不退租金</strong>
                  <p>租期内提前归还物品仅在验收完好后退还押金，剩余租期对应的已付租金不予退还。下单后请在 2 小时内完成支付。</p>
                </div>
              </div>
            </template>

            <!-- 场景 2：支付租金 -->
            <template v-else-if="action === 'pay'">
              <div class="oad-hero-amount">
                <span class="oad-hero-label">本次需支付租金</span>
                <strong class="oad-hero-value tabular-nums">¥{{ money(payload.rentAmount) }}</strong>
                <span class="oad-hero-sub">
                  押金 ¥{{ money(payload.depositAmount) }} 已冻结托管，验收完好后原额退回钱包
                </span>
              </div>

              <div class="oad-callout is-amber">
                <el-icon :size="16"><InfoFilled /></el-icon>
                <div>
                  <strong>合同生效与提前归还说明</strong>
                  <p>支付成功后电子租赁合同立即生效并提醒出租人及时交付；租期内提前归还不退还剩余租金。</p>
                </div>
              </div>
            </template>

            <!-- 场景 3：确认送达 -->
            <template v-else-if="action === 'deliver'">
              <div v-if="Number(payload.liveDeliveryOverdueDays) > 0" class="oad-callout is-amber">
                <el-icon :size="16"><WarningFilled /></el-icon>
                <div>
                  <strong>已超过约定起租日（{{ payload.startDate }}）{{ payload.liveDeliveryOverdueDays }} 天</strong>
                  <p>
                    确认「已送达」后，租用人起租日期将自动顺延至今日，归还验收结算时将自动退还逾期费用
                    <b class="tabular-nums">¥{{ money(payload.liveDeliveryOverdueRefund) }}</b> 给租用人。
                  </p>
                </div>
              </div>
              <div v-else class="oad-callout is-blue">
                <el-icon :size="16"><InfoFilled /></el-icon>
                <div>
                  <strong>当面清点配件与成色</strong>
                  <p>建议确认双方已当面核对物品状态与随附配件，点击确认后将同步通知租用人并开始计租。</p>
                </div>
              </div>
            </template>

            <!-- 场景 4：确认已归还（强提醒提前归还不退租金） -->
            <template v-else-if="action === 'return'">
              <div v-if="dueDate" class="oad-kv-box">
                <div class="oad-kv-row">
                  <span>约定归还日</span>
                  <strong class="tabular-nums">{{ dueDate }}</strong>
                </div>
                <div class="oad-kv-row">
                  <span>可退托管押金</span>
                  <strong class="tabular-nums">¥{{ money(payload.depositAmount) }}</strong>
                </div>
              </div>

              <div class="oad-callout is-amber">
                <el-icon :size="16"><WarningFilled /></el-icon>
                <div>
                  <strong v-if="earlyReturnDays > 0">
                    您正在提前 {{ earlyReturnDays }} 天归还，提前归还不退还租金
                  </strong>
                  <strong v-else>温馨提醒：提前归还不退还租金</strong>
                  <p>
                    归还并经出租方检查确认物品完好后，平台将原额退还押金 ¥{{ money(payload.depositAmount) }}，已支付租金不予退还。
                  </p>
                </div>
              </div>

              <div v-if="overdueReturnDays > 0" class="oad-callout is-danger">
                <el-icon :size="16"><WarningFilled /></el-icon>
                <div>
                  <strong>当前已逾期 {{ overdueReturnDays }} 天归还</strong>
                  <p>
                    出租方确认物品完好后，系统将自动追加逾期费用
                    <b class="tabular-nums">¥{{ money(payload.liveReturnOverdueFee || payload.returnOverdueFee) }}</b>。
                  </p>
                </div>
              </div>
            </template>

            <!-- 场景 5：出租方确认完好 -->
            <template v-else-if="action === 'finish'">
              <div class="oad-kv-box">
                <div class="oad-kv-row">
                  <span>结算租金入账</span>
                  <strong class="tabular-nums">¥{{ money(payload.rentAmount) }}</strong>
                </div>
                <div class="oad-kv-row">
                  <span>退还租用人押金</span>
                  <strong class="tabular-nums">¥{{ money(payload.depositAmount) }}</strong>
                </div>
                <div v-if="Number(payload.deliveryOverdueRefund) > 0" class="oad-kv-row is-warn">
                  <span>扣除逾期交货退费（{{ payload.deliveryOverdueDays }} 天）</span>
                  <strong class="tabular-nums">-¥{{ money(payload.deliveryOverdueRefund) }}</strong>
                </div>
                <div v-if="Number(payload.returnOverdueFee) > 0" class="oad-kv-row is-up">
                  <span>追加租用人逾期费用（{{ payload.returnOverdueDays }} 天）</span>
                  <strong class="tabular-nums">+¥{{ money(payload.returnOverdueFee) }}</strong>
                </div>
              </div>

              <div class="oad-callout is-emerald">
                <el-icon :size="16"><CircleCheckFilled /></el-icon>
                <div>
                  <strong>请确认已检查物品外观与配件完好</strong>
                  <p>点击确认后资金将即时自动结算，若发现损坏请返回点击「登记损坏」。</p>
                </div>
              </div>
            </template>

            <!-- 场景 6：登记损坏 -->
            <template v-else-if="action === 'dispute'">
              <div class="oad-field">
                <label class="oad-label">快速选择常见情况</label>
                <div class="oad-chips">
                  <button
                    v-for="preset in DAMAGE_PRESETS"
                    :key="preset"
                    type="button"
                    class="oad-chip"
                    @click="appendPreset(preset)"
                  >+ {{ preset }}</button>
                </div>
              </div>

              <div class="oad-field">
                <label class="oad-label" for="oad-dispute-reason">损坏或异常详细说明 <span class="oad-req">*</span></label>
                <el-input
                  id="oad-dispute-reason"
                  v-model="reason"
                  type="textarea"
                  :rows="3"
                  maxlength="255"
                  show-word-limit
                  resize="none"
                  placeholder="请具体描述物品损坏部位、缺件明细或功能故障情况…"
                  @input="reasonError = ''"
                />
                <p v-if="reasonError" class="oad-error">{{ reasonError }}</p>
              </div>

              <div class="oad-callout is-danger">
                <el-icon :size="16"><InfoFilled /></el-icon>
                <div>
                  <strong>提交后押金将继续冻结</strong>
                  <p>订单将进入争议处理状态，请保留好照片/聊天凭证以便平台管理员公平核查仲裁。</p>
                </div>
              </div>
            </template>

            <!-- 场景 7：取消订单 -->
            <template v-else-if="action === 'cancel'">
              <div class="oad-kv-box">
                <div class="oad-kv-row">
                  <span>解冻退回押金</span>
                  <strong class="tabular-nums">¥{{ money(payload.depositAmount) }}</strong>
                </div>
                <div v-if="payload.status === 'PAID'" class="oad-kv-row">
                  <span>全额退回已付租金</span>
                  <strong class="tabular-nums">¥{{ money(payload.rentAmount) }}</strong>
                </div>
                <div class="oad-kv-row" :class="payload.status === 'PAID' ? 'is-warn' : ''">
                  <span>信用分影响</span>
                  <strong>{{ payload.status === 'PAID' ? '-3 分（已生效订单单方取消）' : '0 分（待支付取消不扣分）' }}</strong>
                </div>
              </div>
            </template>
          </div>

          <!-- 底部双胶囊按钮 -->
          <div class="oad-foot">
            <button type="button" class="oad-btn oad-btn--ghost" :disabled="loading" @click="close">
              {{ headerMeta.cancelText }}
            </button>
            <button
              type="button"
              class="oad-btn oad-btn--primary"
              :class="`is-${headerMeta.tone}`"
              :disabled="loading"
              @click="submit"
            >
              <el-icon v-if="loading" class="is-loading" :size="15"><Loading /></el-icon>
              <span>{{ headerMeta.confirmText }}</span>
            </button>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.oad-backdrop {
  position: fixed;
  inset: 0;
  z-index: 2600;
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgba(15, 23, 42, 0.44);
  backdrop-filter: blur(5px);
}

.oad-card {
  width: min(476px, 100%);
  max-height: calc(100vh - 40px);
  overflow-y: auto;
  background: #ffffff;
  border-radius: 22px;
  border: 1px solid rgba(0, 0, 0, 0.06);
  box-shadow:
    0 24px 64px -16px rgba(15, 23, 42, 0.28),
    0 4px 16px rgba(15, 23, 42, 0.06);
  font-family: var(--font-ui, 'Inter', 'PingFang SC', system-ui, sans-serif);
}

.oad-head {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 22px 22px 14px;
}

.oad-icon {
  width: 44px;
  height: 44px;
  border-radius: 14px;
  display: grid;
  place-items: center;
  flex: none;
}

.oad-icon.is-brand {
  background: #fff0f4;
  color: #fe1251;
}

.oad-icon.is-amber {
  background: #fff7e6;
  color: #d97706;
}

.oad-icon.is-blue {
  background: #eff6ff;
  color: #2563eb;
}

.oad-icon.is-emerald {
  background: #ecfdf5;
  color: #059669;
}

.oad-icon.is-danger {
  background: #fef2f2;
  color: #dc2626;
}

.oad-icon.is-neutral {
  background: #f4f4f5;
  color: #52525b;
}

.oad-head-copy {
  flex: 1;
  min-width: 0;
  padding-top: 1px;
}

.oad-head-copy h3 {
  margin: 0;
  font-size: 18px;
  font-weight: 800;
  letter-spacing: -0.02em;
  color: #18181b;
  line-height: 1.3;
}

.oad-head-copy p {
  margin: 4px 0 0;
  font-size: 12.5px;
  line-height: 1.5;
  color: #71717a;
}

.oad-close {
  width: 30px;
  height: 30px;
  border: 0;
  border-radius: 50%;
  background: #f5f5f7;
  color: #71717a;
  display: grid;
  place-items: center;
  cursor: pointer;
  flex: none;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.oad-close:hover:not(:disabled) {
  background: #e9e9ee;
  color: #18181b;
}

.oad-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 4px 22px 18px;
}

.oad-item-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 13px;
  border-radius: 14px;
  background: #fafafa;
  border: 1px solid #f0f0f2;
}

.oad-thumb {
  width: 52px;
  height: 52px;
  border-radius: 10px;
  object-fit: cover;
  flex: none;
  background: #f2f2f5;
  border: 1px solid #ececef;
}

.oad-item-meta {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.oad-item-title {
  font-size: 14px;
  font-weight: 700;
  color: #18181b;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.oad-item-sub {
  font-size: 12px;
  color: #71717a;
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}

.oad-hero-amount {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 4px;
  padding: 16px 14px;
  border-radius: 16px;
  background: linear-gradient(180deg, #fff5f8 0%, #fffafb 100%);
  border: 1px solid #ffd8e3;
}

.oad-hero-label {
  font-size: 12px;
  font-weight: 600;
  color: #71717a;
}

.oad-hero-value {
  font-size: 32px;
  font-weight: 900;
  letter-spacing: -0.03em;
  color: #fe1251;
  line-height: 1.15;
}

.oad-hero-sub {
  font-size: 12px;
  color: #6b7280;
}

.oad-kv-box {
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding: 13px 15px;
  border-radius: 14px;
  background: #fafafa;
  border: 1px solid #f0f0f2;
}

.oad-kv-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 14px;
  font-size: 13px;
  color: #52525b;
}

.oad-kv-row strong {
  color: #18181b;
  font-weight: 700;
  text-align: right;
}

.oad-kv-wrap {
  max-width: 66%;
  line-height: 1.45;
  font-weight: 600 !important;
}

.oad-kv-row.is-total {
  padding-top: 9px;
  border-top: 1px dashed #e4e4e7;
  font-weight: 700;
  color: #18181b;
}

.oad-money {
  font-size: 20px;
  font-weight: 800;
  color: #fe1251 !important;
}

.oad-kv-row.is-warn strong {
  color: #dc2626;
}

.oad-kv-row.is-up strong {
  color: #059669;
}

.oad-callout {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 12px 14px;
  border-radius: 14px;
  font-size: 12.5px;
  line-height: 1.55;
}

.oad-callout .el-icon {
  margin-top: 2px;
  flex: none;
}

.oad-callout strong {
  display: block;
  font-size: 13px;
  font-weight: 700;
  margin-bottom: 2px;
}

.oad-callout p {
  margin: 0;
}

.oad-callout.is-amber {
  background: #fffbeb;
  border: 1px solid #fde68a;
  color: #92400e;
}

.oad-callout.is-blue {
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  color: #1e40af;
}

.oad-callout.is-emerald {
  background: #ecfdf5;
  border: 1px solid #a7f3d0;
  color: #065f46;
}

.oad-callout.is-danger {
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #991b1b;
}

.oad-field {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.oad-label {
  font-size: 12.5px;
  font-weight: 700;
  color: #27272a;
}

.oad-req {
  color: #fe1251;
}

.oad-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
}

.oad-chip {
  height: 28px;
  padding: 0 11px;
  border-radius: 999px;
  border: 1px solid #e4e4e7;
  background: #fafafa;
  color: #52525b;
  font: inherit;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.14s ease;
}

.oad-chip:hover {
  border-color: #ffd3de;
  background: #fff0f4;
  color: #fe1251;
}

.oad-error {
  margin: 0;
  font-size: 12px;
  font-weight: 600;
  color: #dc2626;
}

.oad-foot {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  padding: 14px 22px 20px;
  border-top: 1px solid #f4f4f5;
}

.oad-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 42px;
  padding: 0 22px;
  border-radius: 999px;
  font: inherit;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.16s ease;
}

.oad-btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.oad-btn--ghost {
  border: 1px solid #e4e4e7;
  background: #ffffff;
  color: #52525b;
}

.oad-btn--ghost:hover:not(:disabled) {
  background: #f4f4f5;
  color: #18181b;
}

.oad-btn--primary {
  border: 0;
  color: #ffffff;
  background: #fe1251;
  box-shadow: 0 6px 18px -6px rgba(254, 18, 81, 0.5);
}

.oad-btn--primary:hover:not(:disabled) {
  background: #e00d46;
  transform: translateY(-1px);
}

.oad-btn--primary.is-emerald {
  background: #10b981;
  box-shadow: 0 6px 18px -6px rgba(16, 185, 129, 0.45);
}

.oad-btn--primary.is-emerald:hover:not(:disabled) {
  background: #059669;
}

.oad-btn--primary.is-blue {
  background: #2563eb;
  box-shadow: 0 6px 18px -6px rgba(37, 99, 235, 0.45);
}

.oad-btn--primary.is-blue:hover:not(:disabled) {
  background: #1d4ed8;
}

.oad-btn--primary.is-amber {
  background: #f59e0b;
  box-shadow: 0 6px 18px -6px rgba(245, 158, 11, 0.45);
}

.oad-btn--primary.is-amber:hover:not(:disabled) {
  background: #d97706;
}

.oad-btn--primary.is-danger {
  background: #dc2626;
  box-shadow: 0 6px 18px -6px rgba(220, 38, 38, 0.45);
}

.oad-btn--primary.is-danger:hover:not(:disabled) {
  background: #b91c1c;
}

.oad-btn--primary.is-neutral {
  background: #18181b;
  box-shadow: 0 6px 18px -6px rgba(24, 24, 27, 0.35);
}

.oad-btn--primary.is-neutral:hover:not(:disabled) {
  background: #27272a;
}

/* 弹簧质感进出场动画 */
.oad-fade-enter-active,
.oad-fade-leave-active {
  transition: opacity 0.2s ease;
}

.oad-fade-enter-active .oad-card,
.oad-fade-leave-active .oad-card {
  transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.2s ease;
}

.oad-fade-enter-from,
.oad-fade-leave-to {
  opacity: 0;
}

.oad-fade-enter-from .oad-card,
.oad-fade-leave-to .oad-card {
  opacity: 0;
  transform: translateY(10px) scale(0.96);
}

@media (max-width: 520px) {
  .oad-foot {
    flex-direction: column-reverse;
  }
  .oad-btn {
    width: 100%;
  }
}
</style>
