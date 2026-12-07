<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { formatDivider, shortName } from '@/utils/chatFormat'
import { avatarUrl } from '@/utils/constants'
import { isEmojiOnly } from '@/composables/useChat'
import ProductCard from './cards/ProductCard.vue'
import OrderCard from './cards/OrderCard.vue'
import ContractCard from './cards/ContractCard.vue'

const props = defineProps({
  messages: { type: Array, default: () => [] },
  conversation: { type: Object, default: null },
  hasMore: { type: Boolean, default: false },
  loadingMore: { type: Boolean, default: false },
  currentUserId: { type: [Number, String], default: null },
  currentUserAvatar: { type: String, default: '' },
  currentUserName: { type: String, default: '我' },
})

const emit = defineEmits(['load-more', 'action', 'retry', 'recall', 'delete', 'reedit', 'open-profile'])

const scrollEl = ref(null)
let lastFirstId = null
let lastTailId = null
let prevHeight = 0
let prevTop = 0
let prevCount = 0
let suppressLoadMore = false
let suppressTimer = null
let rafId = null

function toEpoch(ts) {
  if (typeof ts === 'number') return ts
  const parsed = Date.parse(ts)
  return Number.isFinite(parsed) ? parsed : 0
}

const peer = computed(() => props.conversation?.peer || {})

/** 从当前会话的电子合同消息中提取已支付订单键（支持历史多笔订单） */
const paidOrderKeys = computed(() => {
  const set = new Set()
  for (const m of props.messages) {
    if (m?.type === 'contract' && m.payload) {
      if (m.payload.contractId) set.add(String(m.payload.contractId))
      if (m.payload.orderDbId != null) set.add(`id:${m.payload.orderDbId}`)
    }
  }
  return set
})

const isMine = (m) => {
  if (m.senderId == null) return false
  if (props.currentUserId != null) {
    return Number(m.senderId) === Number(props.currentUserId)
  }
  if (peer.value?.id != null) {
    return Number(m.senderId) !== Number(peer.value.id)
  }
  return false
}
const isSystem = (m) => m.type === 'system' || m.senderId === 'system'
const PROTECTED_TYPES = new Set(['system', 'order', 'contract'])
const RECALL_WINDOW_MS = 2 * 60 * 1000
const nowMs = ref(Date.now())
const clockTimer = setInterval(() => {
  nowMs.value = Date.now()
}, 5000)

const isRecalledByMe = (m) => {
  if (!m?.recalled) return false
  if (props.currentUserId != null && m.recalledBy != null) {
    return Number(m.recalledBy) === Number(props.currentUserId)
  }
  return isMine(m)
}
const canDelete = (m) =>
  Boolean(m) &&
  isMine(m) &&
  !m.recalled &&
  m.status !== 'sending' &&
  m.status !== 'failed' &&
  !PROTECTED_TYPES.has(m.type)
const canRecall = (m) => {
  if (!canDelete(m)) return false
  const sentAt = toEpoch(m.createdAt)
  if (!sentAt) return false
  return nowMs.value - sentAt <= RECALL_WINDOW_MS
}

/** 插入时间分割线：相邻消息间隔超过 5 分钟才显示 */
const rendered = computed(() => {
  const out = []
  let lastTs = 0
  props.messages.forEach((m) => {
    const curTs = toEpoch(m.createdAt)
    if (!lastTs || (curTs && curTs - lastTs > 5 * 60 * 1000)) {
      out.push({ kind: 'divider', id: `d_${m.id}`, ts: m.createdAt })
    }
    if (curTs) lastTs = curTs
    out.push({ kind: 'msg', id: m.id, message: m })
  })
  return out
})

function onScroll() {
  if (suppressLoadMore) return
  const el = scrollEl.value
  if (el && el.scrollTop < 60) emit('load-more')
}

/** 切换会话：重置锚点，下次填充时直接贴底 */
watch(
  () => props.conversation?.id,
  () => {
    lastFirstId = null
    lastTailId = null
    prevCount = 0
    // 自动贴底过程中 scrollTop 会短暂为 0，屏蔽这段窗口避免误触发上滑加载
    suppressLoadMore = true
    clearTimeout(suppressTimer)
    suppressTimer = setTimeout(() => {
      suppressLoadMore = false
    }, 600)
  }
)

onBeforeUnmount(() => {
  clearInterval(clockTimer)
  clearTimeout(suppressTimer)
  if (rafId != null) cancelAnimationFrame(rafId)
})

/**
 * 消息变化：
 *  - 上滑加载（首条变化且在顶部）→ 补偿 scrollTop，保持视口不动
 *  - 首次填充 / 自己发了新消息 / 原本就在底部 → 贴底
 *  - 用户正在翻看历史 → 不打扰
 */
watch(
  () => props.messages,
  async (list) => {
    const el = scrollEl.value
    if (!el) return
    if (!list.length) {
      lastFirstId = null
      lastTailId = null
      prevCount = 0
      return
    }

    const firstId = list[0].id
    const tail = list[list.length - 1]
    const tailChanged = tail.id !== lastTailId
    const sentByMe = tailChanged && isMine(tail)
    const prepending = lastFirstId !== null && firstId !== lastFirstId && el.scrollTop < 120
    const wasEmpty = prevCount === 0
    const nearBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 150

    prevHeight = el.scrollHeight
    prevTop = el.scrollTop
    lastFirstId = firstId
    lastTailId = tail.id
    prevCount = list.length

    await nextTick()
    if (rafId != null) cancelAnimationFrame(rafId)
    rafId = requestAnimationFrame(() => {
      rafId = null
      if (!scrollEl.value) return
      if (prepending) {
        scrollEl.value.scrollTop = prevTop + (scrollEl.value.scrollHeight - prevHeight)
      } else if (wasEmpty || sentByMe || nearBottom) {
        scrollEl.value.scrollTop = scrollEl.value.scrollHeight
      }
    })
  }
)
</script>

<template>
  <div ref="scrollEl" class="msg-scroll" @scroll.passive="onScroll">
    <div class="msg-list">
      <div v-if="hasMore" class="msg-more-hint">
        {{ loadingMore ? '加载中…' : '上滑加载更早的消息' }}
      </div>

      <div v-if="!conversation" class="empty-state">
        <div class="es-icon"><el-icon :size="44"><ChatDotRound /></el-icon></div>
        <h4>请选择对话</h4>
      </div>

      <template v-for="item in rendered" :key="item.id">
        <div v-if="item.kind === 'divider'" class="time-divider">
          {{ formatDivider(item.ts) }}
        </div>

        <div v-else-if="isSystem(item.message)" class="sys-msg">
          {{ item.message.text }}
        </div>

        <div v-else-if="item.message.recalled" class="recall-msg">
          <span>
            {{ isRecalledByMe(item.message) ? '你撤回了一条消息' : `${shortName(item.message.recalledByName || peer.name) || '对方'} 撤回了一条消息` }}
          </span>
          <button
            v-if="isRecalledByMe(item.message) && item.message.reeditText"
            type="button"
            class="recall-reedit-btn"
            @click="emit('reedit', item.message)"
          >
            重新编辑
          </button>
        </div>

        <div v-else class="msg-row" :class="{ mine: isMine(item.message) }">
          <button
            v-if="!isMine(item.message) && peer.id"
            type="button"
            class="avatar a-md avatar--link"
            :title="`查看 ${peer.name || '对方'} 的主页`"
            :aria-label="`查看 ${peer.name || '对方'} 的主页`"
            @click="emit('open-profile', peer.id)"
          >
            <img :src="avatarUrl(peer.avatar)" :alt="peer.name" />
          </button>
          <div v-else class="avatar a-md">
            <img
              :src="avatarUrl(isMine(item.message) ? currentUserAvatar : peer.avatar)"
              :alt="isMine(item.message) ? (currentUserName || '我') : peer.name"
            />
          </div>

          <div class="msg-col">
            <div v-if="!isMine(item.message)" class="msg-meta">
              <span class="msg-sender">{{ shortName(peer.name) }}</span>
            </div>

            <div class="msg-body-wrap">
              <div v-if="canDelete(item.message)" class="msg-actions">
                <button
                  v-if="canRecall(item.message)"
                  type="button"
                  class="msg-action-btn"
                  @click="emit('recall', item.message)"
                >
                  撤回
                </button>
                <button
                  type="button"
                  class="msg-action-btn is-danger"
                  @click="emit('delete', item.message)"
                >
                  删除
                </button>
              </div>

              <ProductCard
                v-if="item.message.type === 'product'"
                :payload="item.message.payload || {}"
                @click="emit('action', 'product', item.message)"
              />

              <OrderCard
                v-else-if="item.message.type === 'order'"
                :payload="item.message.payload || {}"
                :context="conversation?.context || null"
                :paid-orders="paidOrderKeys"
                :is-mine="isMine(item.message)"
                :current-user-id="currentUserId"
                @action="(a) => emit('action', 'order', a)"
              />

              <ContractCard
                v-else-if="item.message.type === 'contract'"
                :payload="item.message.payload || {}"
                @action="(a) => emit('action', 'contract', a)"
              />

              <div v-else-if="item.message.type === 'image'" class="img-msg">
                <el-image
                  v-if="item.message.payload?.url"
                  :src="item.message.payload.url"
                  :preview-src-list="[item.message.payload.url]"
                  preview-teleported
                  fit="cover"
                />
              </div>

              <div
                v-else
                class="bubble"
                :class="{ 'is-emoji': item.message.type === 'emoji' || isEmojiOnly(item.message.text) }"
              >
                {{ item.message.text }}
              </div>
            </div>

            <div
              v-if="isMine(item.message)"
              class="msg-status"
              :class="{ 'is-failed': item.message.status === 'failed' }"
            >
              <template v-if="item.message.status === 'sending'">
                <span class="spin"></span>发送中
              </template>
              <template v-else-if="item.message.status === 'failed'">
                <button type="button" class="msg-retry-btn" @click="emit('retry', item.message)">发送失败 · 点击重试</button>
              </template>
              <template v-else-if="item.message.status === 'read'">已读</template>
            </div>
          </div>
        </div>
      </template>
    </div>
  </div>
</template>
