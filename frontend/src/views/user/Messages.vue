<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useChat } from '@/composables/useChat'
import ConversationList from '@/components/chat/ConversationList.vue'
import ChatHeader from '@/components/chat/ChatHeader.vue'
import ContextBar from '@/components/chat/ContextBar.vue'
import MessageList from '@/components/chat/MessageList.vue'
import Composer from '@/components/chat/Composer.vue'
import '@/styles/chat.css'

const {
  conversations,
  activeId,
  activeConversation,
  messages,
  hasMore,
  loadingMore,
  connection,
  currentUserId,
  currentUserAvatar,
  currentUserName,
  openConversation,
  deleteConversation,
  loadMore,
  send,
  sendText,
  retrySend,
  deleteMessage,
  recallMessage,
  startReedit,
  cancelReedit,
  reeditTarget,
  toggleFollow,
  clearAllUnread,
} = useChat()

const drawerOpen = ref(false)
const composerRef = ref(null)
const router = useRouter()

/** 卡片与上下文栏上的业务按钮：
 *  - 商品卡片 / 商品上下文条：跳转物品详情页
 *  - 租赁信息卡片 / 电子租赁合同卡片 / 订单上下文条：直接跳转独立订单详情页 /orders/:id
 */
function handleAction(source, payload) {
  if (source === 'product') {
    const productId = payload?.payload?.productId || activeConversation.value?.context?.productId
    if (productId) router.push(`/items/${productId}`)
    return
  }

  const orderDbId = payload?.orderDbId || payload?.context?.orderDbId || activeConversation.value?.context?.orderDbId

  if (source === 'contract' || source === 'order') {
    if (orderDbId) {
      router.push(`/orders/${orderDbId}`)
      return
    }
    router.push('/orders')
    return
  }

  if (source === 'context') {
    if (orderDbId) {
      router.push(`/orders/${orderDbId}`)
      return
    }
    const productId = payload?.context?.productId || activeConversation.value?.context?.productId
    if (productId) {
      router.push(`/items/${productId}`)
      return
    }
  }

  router.push('/orders')
}

function handleSelect(id) {
  drawerOpen.value = false
  openConversation(id)
}

async function handleDeleteConversation(conv) {
  if (!conv?.id) return
  const peerName = conv.peer?.name || '该联系人'
  try {
    await ElMessageBox.confirm(
      `确定将与「${peerName}」的会话从消息列表中移除吗？历史对话记录将会保留，收到新消息或再次发起沟通时会自动恢复。`,
      '删除会话',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  await deleteConversation(conv.id)
}

async function handleDeleteMessage(msg) {
  if (!msg?.id) return
  try {
    await ElMessageBox.confirm(
      '删除后该消息仅不在你的聊天界面显示，对方仍可查看。确定删除吗？',
      '删除消息',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  await deleteMessage(msg)
}

function openUserProfile(userId) {
  const id = Number(userId)
  if (Number.isSafeInteger(id) && id > 0) {
    router.push(`/credit/${id}`)
  }
}

function handleReedit(msg) {
  const original = startReedit(msg)
  composerRef.value?.fillText(original)
}
</script>

<template>
  <div class="messages-page">
    <div class="messages-header">
      <div class="messages-heading">
        <h1 class="messages-title">消息</h1>
      </div>
    </div>
    <div class="chat-frame">
    <div class="chat-app">
    <ConversationList
      @clear-unread="clearAllUnread"
      :conversations="conversations"
      :active-id="activeId"
      :current-user-id="currentUserId"
      :open="drawerOpen"
      @select="handleSelect"
      @delete="handleDeleteConversation"
      @open-profile="openUserProfile"
    />

    <main class="chat-panel">
      <ChatHeader
        :conversation="activeConversation"
        :connection="connection"
        @follow="toggleFollow"
        @back="drawerOpen = true"
        @open-profile="openUserProfile"
      />

      <ContextBar :conversation="activeConversation" @action="(p) => handleAction('context', p)" />

      <MessageList
        :messages="messages"
        :conversation="activeConversation"
        :has-more="hasMore"
        :loading-more="loadingMore"
        :current-user-id="currentUserId"
        :current-user-avatar="currentUserAvatar"
        :current-user-name="currentUserName"
        @load-more="loadMore"
        @action="(src, p) => handleAction(src, p)"
        @retry="retrySend"
        @recall="recallMessage"
        @delete="handleDeleteMessage"
        @reedit="handleReedit"
        @open-profile="openUserProfile"
      />

      <Composer
        v-if="activeConversation"
        ref="composerRef"
        :disabled="!activeConversation"
        :conversation="activeConversation"
        :reedit-active="Boolean(reeditTarget && reeditTarget.conversationId === activeId)"
        @send="sendText"
        @send-structured="send"
        @cancel-reedit="cancelReedit"
        @open-drawer="drawerOpen = true"
      />
    </main>

    <div class="drawer-mask" :class="{ 'is-show': drawerOpen }" @click="drawerOpen = false"></div>
    </div>
    </div>
  </div>
</template>

<style scoped>
.messages-page {
  flex: 1;
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.messages-header {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 0 18px;
}
.messages-title {
  margin: 0;
  font-family: var(--font-display);
  font-size: 28px;
  font-weight: 800;
  letter-spacing: -0.025em;
  color: var(--ink-strong, #1d1d1d);
  line-height: 1.2;
}

.chat-frame {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: 18px;
  overflow: hidden;
  background: #fff;
  box-shadow: none;
}

@media (max-width: 680px) {
  .messages-header {
    padding: 0 2px 8px;
  }
}
</style>
