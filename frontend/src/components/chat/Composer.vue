<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'

const props = defineProps({
  disabled: { type: Boolean, default: false },
  conversation: { type: Object, default: null },
  reeditActive: { type: Boolean, default: false },
})

const emit = defineEmits(['send', 'send-structured', 'open-drawer', 'cancel-reedit'])

const text = ref('')
const inputEl = ref(null)
const composerEl = ref(null)
const popover = ref(null)
const emojiTab = ref(0)
const drafts = new Map()
let keepPopoverOnFocus = false

const EMOJI_GROUPS = [
  {
    name: '常用',
    emojis: ['😀', '😄', '😊', '🥰', '😍', '😉', '😎', '🤔', '😅', '😂', '🥲', '😭', '😤', '😴', '🤗', '🙏', '👍', '❤️', '🎉', '👌'],
  },
  {
    name: '手势',
    emojis: ['👍', '👎', '👌', '✌️', '🤞', '🤟', '🤘', '🤙', '👈', '👉', '👆', '👇', '☝️', '✋', '🤚', '🖐️', '🖖', '👋', '🤝', '🙏', '💪', '👏', '🙌', '🤲'],
  },
  {
    name: '租赁',
    emojis: ['📷', '🎥', '🎒', '🏕️', '🔋', '🎧', '💻', '🚲', '🎤', '💡', '📦', '🚚', '🔑', '🗓️', '⏰', '💰', '✅', '⚠️', '🛠️', '📋'],
  },
]

const quickGroups = computed(() => {
  const ctx = props.conversation?.context
  const priceText =
    ctx?.productPrice != null
      ? `该物品日租 ¥${ctx.productPrice}/天${ctx.productDeposit != null ? `，押金 ¥${ctx.productDeposit}` : ''}，具体租期可直接在详情页下单。`
      : '租金按实际租用天数计算，押金由平台托管，验收通过后原路退回。'
  return [
    {
      group: '租前咨询',
      items: [
        { label: '档期查询', text: '您好，方便告知具体使用日期吗？我帮您确认一下可租档期～' },
        { label: '押金说明', text: '押金在归还验收通过后原路退回钱包，正常使用磨损不扣费。' },
        { label: '租金说明', text: priceText },
        { label: '取件方式', text: '支持当面自提验收，下单后可按约定时间与取件地点交接。' },
      ],
    },
    {
      group: '租后服务',
      items: [
        { label: '归还流程', text: '归还时请带齐物品与配件，当面检查无误后确认归还即可退押。' },
        { label: '押金退还', text: '验收确认归还后，押金会自动原额退回您的平台钱包。' },
        { label: '续租协商', text: '如需续租请提前告诉我，我帮您核对后续档期是否空闲。' },
        { label: '异常处理', text: '轻微使用痕迹不扣费；如有损坏或争议，可按平台规则协商处理。' },
      ],
    },
  ]
})

const canSend = computed(() => text.value.trim().length > 0 && !props.disabled)
const currentEmojis = computed(() => EMOJI_GROUPS[emojiTab.value]?.emojis || [])

function autoGrow() {
  const el = inputEl.value
  if (!el) return
  el.style.height = 'auto'
  el.style.height = `${Math.min(el.scrollHeight, 110)}px`
}

function toggle(name) {
  popover.value = popover.value === name ? null : name
}

function closePopover() {
  popover.value = null
}

function onInputFocus() {
  if (keepPopoverOnFocus) {
    keepPopoverOnFocus = false
    return
  }
  closePopover()
}

watch(
  () => props.conversation?.id,
  (nextId, prevId) => {
    if (prevId) drafts.set(prevId, text.value)
    text.value = nextId ? drafts.get(nextId) || '' : ''
    closePopover()
    nextTick(autoGrow)
  }
)

function submit() {
  if (!canSend.value) return
  emit('send', text.value)
  text.value = ''
  if (props.conversation?.id) drafts.delete(props.conversation.id)
  closePopover()
  nextTick(() => {
    autoGrow()
    inputEl.value?.focus()
  })
}

function onKeydown(e) {
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault()
    submit()
  }
}

function insertEmoji(emoji) {
  const el = inputEl.value
  const start = el?.selectionStart ?? text.value.length
  const end = el?.selectionEnd ?? text.value.length
  text.value = text.value.slice(0, start) + emoji + text.value.slice(end)
  nextTick(() => {
    keepPopoverOnFocus = true
    el?.focus()
    el?.setSelectionRange(start + emoji.length, start + emoji.length)
    autoGrow()
  })
}

function useQuick(item) {
  text.value = item.text
  closePopover()
  nextTick(() => {
    autoGrow()
    inputEl.value?.focus()
  })
}

const contextProduct = computed(() => {
  const ctx = props.conversation?.context
  if (!ctx?.productId) return null
  return {
    productId: ctx.productId,
    title: ctx.productTitle || '关联物品',
    price: ctx.productPrice,
    priceUnit: '天',
    deposit: ctx.productDeposit,
    cover: ctx.productCover || '',
    tags: ctx.categoryName ? [ctx.categoryName] : [],
  }
})

/** 发送当前会话关联的真实物品卡片 */
function sendProduct() {
  if (!contextProduct.value) return
  emit('send-structured', {
    type: 'product',
    payload: { ...contextProduct.value },
  })
}

function onDocClick(e) {
  if (!popover.value) return
  if (composerEl.value && !composerEl.value.contains(e.target)) closePopover()
}

function fillText(value) {
  text.value = value || ''
  closePopover()
  nextTick(() => {
    const el = inputEl.value
    autoGrow()
    if (el) {
      el.focus()
      const len = text.value.length
      el.setSelectionRange(len, len)
    }
  })
}

defineExpose({ fillText })

onMounted(() => document.addEventListener('mousedown', onDocClick))
onBeforeUnmount(() => document.removeEventListener('mousedown', onDocClick))
</script>

<template>
  <div ref="composerEl" class="composer">
    <div class="composer-toolbar">
      <button type="button" class="icon-btn mobile-menu-btn" aria-label="会话列表" @click="emit('open-drawer')">
        <el-icon :size="18"><Menu /></el-icon>
      </button>

      <button
        type="button"
        class="tool-btn"
        :class="{ 'is-active': popover === 'emoji' }"
        aria-label="表情"
        @click="toggle('emoji')"
      >
        <svg class="tool-icon" viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <circle cx="12" cy="12" r="9" />
          <circle cx="9.2" cy="10.2" r="1.15" fill="currentColor" stroke="none" />
          <circle cx="14.8" cy="10.2" r="1.15" fill="currentColor" stroke="none" />
          <path d="M8.5 14.2c.85 1.35 2.05 2.05 3.5 2.05s2.65-.7 3.5-2.05" />
        </svg>
      </button>

      <button
        type="button"
        class="tool-btn"
        :class="{ 'is-active': popover === 'quick' }"
        aria-label="快捷话术"
        @click="toggle('quick')"
      >
        <svg class="tool-icon" viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M8.53 18.32A8.25 7.5 0 1 0 5.48 16.08L4.4 19.4l4.13-1.08Z" />
          <path d="M12.8 7.3L9.1 12.1h2.55l-.45 3.6 3.7-4.8h-2.55l.45-3.6Z" fill="currentColor" stroke="none" />
        </svg>
      </button>

      <button
        v-if="contextProduct"
        type="button"
        class="tool-btn"
        aria-label="发送物品卡片"
        @click="sendProduct"
      >
        <svg class="tool-icon" viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M6.2 8h11.6a1.6 1.6 0 0 1 1.59 1.44l.86 8.6A2 2 0 0 1 18.26 20.25H5.74a2 2 0 0 1-1.99-2.21l.86-8.6A1.6 1.6 0 0 1 6.2 8Z" />
          <path d="M8.75 10.6V7.25a3.25 3.25 0 0 1 6.5 0v3.35" />
        </svg>
      </button>
    </div>

    <div class="composer-input-wrap">
      <textarea
        id="composerInput"
        ref="inputEl"
        v-model="text"
        rows="1"
        placeholder="请输入消息…"
        :disabled="disabled"
        @input="autoGrow"
        @keydown="onKeydown"
        @focus="onInputFocus"
      ></textarea>
    </div>

    <div class="composer-actions">
      <div v-if="reeditActive" class="reedit-hint">
        <span>正在重新编辑已撤回消息</span>
        <button type="button" class="reedit-cancel-btn" @click="emit('cancel-reedit')">取消</button>
      </div>
      <button type="button" class="send-btn" :disabled="!canSend" @click="submit">发送</button>
    </div>

    <!-- 表情面板 -->
    <div v-if="popover === 'emoji'" class="popover is-open" role="dialog" aria-label="选择表情">
      <div class="popover-head">
        <button
          v-for="(g, i) in EMOJI_GROUPS"
          :key="g.name"
          type="button"
          class="pop-tab"
          :class="{ 'is-active': i === emojiTab }"
          @click="emojiTab = i"
        >
          {{ g.name }}
        </button>
      </div>
      <div class="emoji-grid">
        <button
          v-for="e in currentEmojis"
          :key="e"
          type="button"
          class="emoji-cell"
          @click="insertEmoji(e)"
        >
          {{ e }}
        </button>
      </div>
    </div>

    <!-- 快捷话术 -->
    <div v-if="popover === 'quick'" class="popover is-open" role="dialog" aria-label="选择快捷话术">
      <div class="quick-list">
        <template v-for="g in quickGroups" :key="g.group">
          <div class="quick-group-title">{{ g.group }}</div>
          <button
            v-for="it in g.items"
            :key="it.label"
            type="button"
            class="quick-item"
            @click="useQuick(it)"
          >
            <b>{{ it.label }}</b>{{ it.text }}
          </button>
        </template>
      </div>
    </div>
  </div>
</template>
