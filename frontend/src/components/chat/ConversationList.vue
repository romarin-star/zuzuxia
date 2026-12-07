<script setup>
import { ref, computed } from 'vue'
import { formatConvTime, previewOf } from '@/utils/chatFormat'
import { avatarUrl } from '@/utils/constants'
import { itemArt, itemFallbackArt } from '@/utils/storefront'

const props = defineProps({
  conversations: { type: Array, default: () => [] },
  activeId: { type: String, default: null },
  currentUserId: { type: [Number, String], default: null },
  open: { type: Boolean, default: false },
})

const emit = defineEmits(['select', 'clear-unread', 'delete', 'open-profile'])

const filter = ref('all')
const failedThumbs = ref(new Set())

const filteredConversations = computed(() => {
  if (filter.value !== 'unread') return props.conversations
  return props.conversations.filter((c) => c.unreadCount > 0)
})

function bizTone(text, type) {
  const t = text || ''
  if (/生效|租赁中|租用中|进行中|已确认|已支付|待送达|已完成/.test(t)) return 'active'
  if (/归还|验收/.test(t)) return 'returning'
  if (/待确认|待处理|待审核|申请|待支付|逾期|争议/.test(t)) return 'pending'
  return type === 'success' ? 'active' : 'closed'
}

function orderThumb(c) {
  const ctx = c?.context
  if (!ctx || (!ctx.productCover && !ctx.productId && !ctx.orderId)) return ''
  const stub = {
    id: ctx.productId,
    title: ctx.productTitle,
    coverImage: ctx.productCover,
    categoryId: ctx.categoryId,
    categoryName: ctx.categoryName,
  }
  if (failedThumbs.value.has(c.id)) return itemFallbackArt(stub) || ''
  return itemArt(stub) || itemFallbackArt(stub) || ''
}

function onThumbError(convId) {
  if (failedThumbs.value.has(convId)) return
  const next = new Set(failedThumbs.value)
  next.add(convId)
  failedThumbs.value = next
}
</script>

<template>
  <aside class="conv-panel" :class="{ 'is-open': open, 'is-empty-active': !activeId }">
    <div class="conv-toolbar">
      <div class="conv-filter">
        <span class="filter-thumb" :class="{ 'is-unread': filter === 'unread' }"></span>
        <button type="button" :class="{ 'is-active': filter === 'all' }" @click="filter = 'all'">全部</button>
        <button type="button" :class="{ 'is-active': filter === 'unread' }" @click="filter = 'unread'">未读</button>
      </div>
      <button type="button" class="clear-unread-btn" aria-label="清除全部未读" @click="emit('clear-unread')"><el-icon :size="15"><Brush /></el-icon></button>
    </div>
    <div class="conv-list">
      <div v-if="!filteredConversations.length" class="empty-state" style="padding: 32px 16px">
        <h4>{{ filter === 'unread' ? '暂无未读会话' : '还没有会话' }}</h4>
      </div>

      <div
        v-for="c in filteredConversations"
        :key="c.id"
        class="conv-item"
        :class="{ 'is-active': c.id === activeId }"
        role="button"
        tabindex="0"
        @click="emit('select', c.id)"
        @keydown.enter.prevent="emit('select', c.id)"
        @keydown.space.prevent="emit('select', c.id)"
      >
        <div class="avatar-wrap">
          <button
            v-if="c.peer?.id"
            type="button"
            class="avatar a-md avatar--link"
            :title="`查看 ${c.peer?.name || '对方'} 的主页`"
            :aria-label="`查看 ${c.peer?.name || '对方'} 的主页`"
            @click.stop="emit('open-profile', c.peer.id)"
          >
            <img :src="avatarUrl(c.peer?.avatar)" :alt="c.peer?.name || '用户头像'" />
          </button>
          <div v-else class="avatar a-md">
            <img :src="avatarUrl(c.peer?.avatar)" :alt="c.peer?.name || '用户头像'" />
          </div>
          <span v-if="c.unreadCount" class="badge badge-avatar">{{ c.unreadCount > 99 ? '99+' : c.unreadCount }}</span>
        </div>

        <div class="conv-body">
          <div class="conv-row1">
            <span class="conv-name">{{ c.peer?.name || '未知会话' }}</span>
            <span
              v-if="c.bizStatus?.text"
              class="biz-tag"
              :class="bizTone(c.bizStatus.text, c.bizStatus.type)"
            >{{ c.bizStatus.text }}</span>
          </div>
          <div class="conv-preview">
            <span v-if="previewOf(c.lastMessage, currentUserId).tag" class="tag-inline">{{ previewOf(c.lastMessage, currentUserId).tag }}</span>{{ previewOf(c.lastMessage, currentUserId).text }}
          </div>
          <div class="conv-time">{{ formatConvTime(c.updatedAt || c.lastMessage?.createdAt) }}</div>
        </div>

        <div v-if="orderThumb(c)" class="conv-thumb">
          <img :src="orderThumb(c)" :alt="c.context?.productTitle || '订单首图'" @error="onThumbError(c.id)" />
        </div>

        <button
          type="button"
          class="conv-del-btn"
          aria-label="删除会话"
          @click.stop="emit('delete', c)"
        >
          <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M3 6h18" />
            <path d="M8 6V4.5A1.5 1.5 0 0 1 9.5 3h5A1.5 1.5 0 0 1 16 4.5V6" />
            <path d="M6.5 6l.85 12.7A2 2 0 0 0 9.35 20.5h5.3a2 2 0 0 0 2-1.8L17.5 6" />
            <path d="M10 10.5v5.5" />
            <path d="M14 10.5v5.5" />
          </svg>
        </button>
      </div>
    </div>
  </aside>
</template>
