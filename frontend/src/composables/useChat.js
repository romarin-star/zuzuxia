import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { chatApi as api } from '@/api/chat'
import { createStream } from '@/api/stream'
import { useUserStore } from '@/stores/user'
import { useFollowsStore } from '@/stores/follows'

/** 判断整段文本是否仅为表情，用于决定消息类型与渲染方式 */
const EMOJI_ONLY = /^(?:\p{Extended_Pictographic}|\p{Emoji_Component}|\u200D|\uFE0F|\s){1,16}$/u

export function isEmojiOnly(text) {
  if (!text) return false
  const t = text.trim()
  if (!t || !/\p{Extended_Pictographic}/u.test(t)) return false
  return EMOJI_ONLY.test(t)
}

function toTimestamp(v) {
  if (typeof v === 'number') return v
  const t = Date.parse(v)
  return Number.isFinite(t) ? t : 0
}

export function useChat() {
  const route = useRoute()
  const userStore = useUserStore()
  const followsStore = useFollowsStore()

  /** 当前登录用户 id：优先使用后端会话确认的 viewerId，再兜底本地 userInfo */
  const verifiedUserId = ref(null)
  const currentUserId = computed(() => verifiedUserId.value ?? userStore.userInfo?.id ?? null)
  const currentUserAvatar = computed(() => userStore.userInfo?.avatar || '')
  const currentUserName = computed(() => userStore.userInfo?.nickname || userStore.userInfo?.username || '我')

  const conversations = ref([])
  const activeId = ref(null)
  const messages = ref([])
  const hasMore = ref(false)
  const loadingMore = ref(false)
  const connection = ref('connecting')
  /** 正在重新编辑的已撤回消息（修改并重新发出后隐藏其撤回提示） */
  const reeditTarget = ref(null)

  let stream = null
  let fallbackPollTimer = null
  let unmounted = false
  let openSeq = 0
  let pendingActiveRead = false

  const activeConversation = computed(
    () => conversations.value.find((c) => c.id === activeId.value) || null
  )

  const totalUnread = computed(() =>
    conversations.value.reduce((sum, c) => sum + (Number(c?.unreadCount) || 0), 0)
  )

  function syncTotalUnread() {
    window.dispatchEvent(new CustomEvent('zuzuxia:chat-unread-updated', { detail: { count: totalUnread.value } }))
  }

  watch(totalUnread, syncTotalUnread)

  /* ----------------------------- 辅助 ----------------------------- */

  function showToast(text, type = 'success') {
    ElMessage({ message: text, type, duration: 1900 })
  }

  function sortConversations() {
    conversations.value = [...conversations.value].sort(
      (a, b) => toTimestamp(b.updatedAt || b.lastMessage?.createdAt) - toTimestamp(a.updatedAt || a.lastMessage?.createdAt)
    )
  }

  /* ----------------------------- 数据 ----------------------------- */

  async function loadConversations(config) {
    const list = await api.listConversations(config)
    // 兜底按对方用户 ID 去重，确保同一用户不出现重复会话
    const seen = new Set()
    conversations.value = (Array.isArray(list) ? list : []).filter((c) => {
      const pid = c?.peer?.id
      if (pid == null) return true
      if (seen.has(pid)) return false
      seen.add(pid)
      return true
    })
    syncTotalUnread()
  }

  async function openConversation(id) {
    if (!id) return
    const seq = ++openSeq
    activeId.value = id
    messages.value = []
    hasMore.value = false
    pendingActiveRead = false
    if (reeditTarget.value?.conversationId !== id) {
      reeditTarget.value = null
    }

    try {
      const page = await api.getMessages(id, { limit: 30 })
      if (unmounted || seq !== openSeq || activeId.value !== id) return
      if (page?.viewerId != null) verifiedUserId.value = Number(page.viewerId)
      messages.value = Array.isArray(page?.messages) ? page.messages : []
      hasMore.value = Boolean(page?.hasMore)

      const conv = conversations.value.find((c) => c.id === id)
      if (conv && conv.unreadCount > 0) {
        const prevUnread = conv.unreadCount
        conv.unreadCount = 0
        syncTotalUnread()
        try {
          await api.markRead(id)
          if (!unmounted) syncTotalUnread()
        } catch {
          if (!unmounted) {
            conv.unreadCount = prevUnread
            syncTotalUnread()
          }
        }
      } else {
        syncTotalUnread()
      }
    } catch {
      // 错误提示由 axios 响应拦截器统一展示
    }
  }

  async function loadMore() {
    if (!hasMore.value || loadingMore.value || !messages.value.length || !activeId.value) return
    const cid = activeId.value
    const beforeId = messages.value[0].id
    loadingMore.value = true
    try {
      const page = await api.getMessages(cid, {
        before: beforeId,
        limit: 30,
      })
      if (unmounted || activeId.value !== cid) return
      if (Array.isArray(page?.messages) && page.messages.length) {
        const existingIds = new Set(messages.value.map((m) => m.id))
        const older = page.messages.filter((m) => !existingIds.has(m.id))
        if (older.length) {
          messages.value = [...older, ...messages.value]
        }
      }
      hasMore.value = Boolean(page?.hasMore)
    } catch {
      // 错误提示由 axios 响应拦截器统一展示
    } finally {
      if (activeId.value === cid) loadingMore.value = false
    }
  }

  async function refreshActiveMessages() {
    const cid = activeId.value
    if (!cid || unmounted) return
    const limit = Math.min(Math.max(messages.value.length, 30), 100)
    try {
      const page = await api.getMessages(cid, { limit }, { silent: true })
      if (unmounted || activeId.value !== cid || !Array.isArray(page?.messages)) return
      if (page.viewerId != null) verifiedUserId.value = Number(page.viewerId)
      const pendingLocal = messages.value.filter((m) => m.status === 'sending' || m.status === 'failed')
      const serverClientIds = new Set(page.messages.map((m) => m.clientMsgId).filter(Boolean))
      const keepLocal = pendingLocal.filter((m) => !m.clientMsgId || !serverClientIds.has(m.clientMsgId))
      messages.value = [...page.messages, ...keepLocal]
      hasMore.value = Boolean(page.hasMore)
    } catch {}
  }

  function stopFallbackPoll() {
    if (fallbackPollTimer) {
      clearInterval(fallbackPollTimer)
      fallbackPollTimer = null
    }
  }

  /** SSE 断线/重连期间自动启用 3 秒轻量兜底轮询，恢复在线后立即停止 */
  function startFallbackPoll() {
    if (fallbackPollTimer || unmounted) return
    fallbackPollTimer = setInterval(() => {
      if (unmounted || document.hidden || !userStore.isLogin) return
      if (connection.value === 'online') {
        stopFallbackPoll()
        return
      }
      loadConversations({ silent: true }).catch(() => {})
      refreshActiveMessages()
    }, 3000)
  }

  /* ----------------------------- 发送 ----------------------------- */

  async function send({ type, text, payload, retryTempId = null, reeditMessageId = null }) {
    const convId = activeId.value
    if (!convId) return

    const effectiveReeditId =
      reeditMessageId ??
      (reeditTarget.value?.conversationId === convId ? reeditTarget.value.messageId : null)
    if (reeditTarget.value?.conversationId === convId) {
      reeditTarget.value = null
    }

    if (retryTempId) {
      messages.value = messages.value.filter((m) => m.id !== retryTempId)
    }

    const clientMsgId = `c_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`
    const temp = {
      id: `tmp_${clientMsgId}`,
      conversationId: convId,
      senderId: currentUserId.value,
      type,
      text,
      payload,
      createdAt: Date.now(),
      status: 'sending',
      clientMsgId,
      reeditMessageId: effectiveReeditId,
    }
    messages.value = [...messages.value, temp]

    try {
      const saved = await api.sendMessage(convId, {
        type,
        text,
        payload,
        clientMsgId,
        reeditMessageId: effectiveReeditId,
      })
      if (unmounted) return

      if (activeId.value === convId) {
        const alreadyPushed = messages.value.some((m) => m.id === saved.id)
        if (alreadyPushed) {
          messages.value = messages.value.filter((m) => m.id !== temp.id)
        } else {
          messages.value = messages.value.map((m) =>
            m.id === temp.id ? { ...saved, status: 'sent' } : m
          )
        }
        if (effectiveReeditId) {
          messages.value = messages.value.filter((m) => m.id !== effectiveReeditId)
        }
      }

      const conv = conversations.value.find((c) => c.id === convId)
      if (conv) {
        conv.lastMessage = saved
        conv.updatedAt = saved.createdAt
        sortConversations()
      }
    } catch {
      if (unmounted || activeId.value !== convId) return
      // 若服务端其实已落库并经 SSE 替换掉了临时消息，则不覆盖为失败
      if (messages.value.some((m) => m.id === temp.id)) {
        messages.value = messages.value.map((m) =>
          m.id === temp.id ? { ...m, status: 'failed' } : m
        )
      }
    }
  }

  function retrySend(failedMsg) {
    if (!failedMsg || failedMsg.status !== 'failed') return
    return send({
      type: failedMsg.type,
      text: failedMsg.text,
      payload: failedMsg.payload,
      retryTempId: failedMsg.id,
      reeditMessageId: failedMsg.reeditMessageId || null,
    })
  }

  function sendText(text) {
    const content = (text || '').trim()
    if (!content) return
    return send({ type: isEmojiOnly(content) ? 'emoji' : 'text', text: content })
  }

  /* ----------------------- 删除会话 / 删除消息 / 撤回 ----------------------- */

  async function deleteConversation(convId) {
    if (!convId) return
    try {
      await api.deleteConversation(convId)
      if (unmounted) return
      conversations.value = conversations.value.filter((c) => c.id !== convId)
      if (activeId.value === convId) {
        activeId.value = null
        messages.value = []
        hasMore.value = false
        reeditTarget.value = null
      }
      syncTotalUnread()
      showToast('已从消息列表移除，对话记录已保留')
    } catch {
      // 错误提示由 axios 响应拦截器统一展示
    }
  }

  async function deleteMessage(message) {
    const convId = activeId.value
    if (!convId || !message?.id) return
    try {
      await api.deleteMessage(convId, message.id)
      if (unmounted) return
      if (activeId.value === convId) {
        messages.value = messages.value.filter((m) => m.id !== message.id)
      }
      if (reeditTarget.value?.messageId === message.id) {
        reeditTarget.value = null
      }
      loadConversations().catch(() => {})
      showToast('消息已删除')
    } catch {
      // 错误提示由 axios 响应拦截器统一展示
    }
  }

  async function recallMessage(message) {
    const convId = activeId.value
    if (!convId || !message?.id) return
    try {
      const res = await api.recall(convId, message.id)
      if (unmounted) return
      const recalledBy = res?.recalledBy ?? currentUserId.value
      const recalledByName = res?.recalledByName || currentUserName.value
      const reeditText =
        res?.reeditText ?? (message.type === 'text' || message.type === 'emoji' ? message.text : null)

      if (activeId.value === convId) {
        messages.value = messages.value.map((m) =>
          m.id === message.id
            ? {
                ...m,
                text: null,
                payload: null,
                recalled: true,
                recalledBy,
                recalledByName,
                reeditText,
              }
            : m
        )
      }
      const conv = conversations.value.find((c) => c.id === convId)
      if (conv && conv.lastMessage?.id === message.id) {
        conv.lastMessage = {
          ...conv.lastMessage,
          text: null,
          payload: null,
          recalled: true,
          recalledBy,
          recalledByName,
          reeditText,
        }
      }
    } catch {
      // 错误提示由 axios 响应拦截器统一展示
    }
  }

  function startReedit(message) {
    if (!message?.id || !activeId.value) return ''
    reeditTarget.value = { conversationId: activeId.value, messageId: message.id }
    return message.reeditText || ''
  }

  function cancelReedit() {
    reeditTarget.value = null
  }

  /* ----------------------------- 关注 ----------------------------- */

  async function toggleFollow(userId) {
    const conv = conversations.value.find((c) => c.peer && c.peer.id === userId)
    const following = !!conv?.peer?.following

    try {
      const res = await followsStore.setFollowing(userId, !following)
      if (!res) return
      conversations.value.forEach((c) => {
        if (c.peer && c.peer.id === userId) {
          c.peer.following = res.following
          c.peer.followers = res.followers
        }
      })
      showToast(res.following ? '已关注，可在关注列表中查看' : '已取消关注')
    } catch {
      // 错误提示由 axios 响应拦截器统一展示
    }
  }

  /* ----------------------------- 未读 ----------------------------- */

  /** 清除全部未读（仅对后端标记成功的会话清零） */
  async function clearAllUnread() {
    const unread = conversations.value.filter((c) => c.unreadCount > 0)
    if (!unread.length) {
      syncTotalUnread()
      return
    }
    const results = await Promise.allSettled(unread.map((c) => api.markRead(c.id)))
    results.forEach((r, idx) => {
      if (r.status === 'fulfilled') {
        unread[idx].unreadCount = 0
      }
    })
    syncTotalUnread()
  }

  /* ----------------------------- 推送 ----------------------------- */

  function handleEvent(name, data) {
    if (unmounted) return
    switch (name) {
      case 'message': {
        const conv = conversations.value.find((c) => c.id === data.conversationId)
        const fromOther = data.senderId != null && Number(data.senderId) !== Number(currentUserId.value)

        if (conv) {
          conv.lastMessage = data
          conv.updatedAt = data.createdAt
          if (data.conversationId !== activeId.value && fromOther) {
            conv.unreadCount = (conv.unreadCount || 0) + 1
          }
          sortConversations()
        } else {
          // 新会话的首条消息，需要补拉列表
          loadConversations().catch(() => {})
        }

        if (data.conversationId === activeId.value) {
          const existingById = messages.value.some((m) => m.id === data.id)
          if (!existingById) {
            const tempIdx = data.clientMsgId
              ? messages.value.findIndex((m) => m.clientMsgId === data.clientMsgId)
              : -1
            if (tempIdx >= 0) {
              messages.value = messages.value.map((m, i) => (i === tempIdx ? { ...data, status: 'sent' } : m))
            } else {
              messages.value = [...messages.value, data]
            }
          }
          if (fromOther) {
            if (document.hidden) {
              pendingActiveRead = true
              if (conv) conv.unreadCount = (conv.unreadCount || 0) + 1
              syncTotalUnread()
            } else {
              if (conv) conv.unreadCount = 0
              syncTotalUnread()
              api.markRead(activeId.value)
                .then(() => {
                  if (!unmounted) syncTotalUnread()
                })
                .catch(() => {})
            }
          }
        }
        break
      }

      case 'read': {
        if (data.userId != null && Number(data.userId) !== Number(currentUserId.value)) break
        const conv = conversations.value.find((c) => c.id === data.conversationId)
        if (conv) conv.unreadCount = 0
        syncTotalUnread()
        break
      }

      case 'follow': {
        followsStore.syncFromEvent(data.userId, data.following, data.followers)
        conversations.value.forEach((c) => {
          if (c.peer && c.peer.id === data.userId) {
            c.peer.following = data.following
            c.peer.followers = data.followers
          }
        })
        break
      }

      case 'recall': {
        if (data.conversationId === activeId.value) {
          messages.value = messages.value.map((m) =>
            m.id === data.messageId
              ? {
                  ...m,
                  text: null,
                  payload: null,
                  recalled: true,
                  recalledBy: data.recalledBy ?? m.recalledBy,
                  recalledByName: data.recalledByName || m.recalledByName,
                  reeditText: data.reeditText !== undefined ? data.reeditText : m.reeditText ?? null,
                }
              : m
          )
        }
        const conv = conversations.value.find((c) => c.id === data.conversationId)
        if (conv && conv.lastMessage?.id === data.messageId) {
          conv.lastMessage = {
            ...conv.lastMessage,
            text: null,
            payload: null,
            recalled: true,
            recalledBy: data.recalledBy ?? conv.lastMessage.recalledBy,
            recalledByName: data.recalledByName || conv.lastMessage.recalledByName,
          }
        } else {
          loadConversations().catch(() => {})
        }
        break
      }

      case 'recall_dismiss': {
        if (data.conversationId === activeId.value) {
          messages.value = messages.value.filter((m) => m.id !== data.messageId)
        }
        if (reeditTarget.value?.messageId === data.messageId) {
          reeditTarget.value = null
        }
        const conv = conversations.value.find((c) => c.id === data.conversationId)
        if (conv && conv.lastMessage?.id === data.messageId) {
          loadConversations().catch(() => {})
        }
        break
      }

      case 'message_deleted': {
        if (data.userId != null && Number(data.userId) !== Number(currentUserId.value)) break
        if (data.conversationId === activeId.value) {
          messages.value = messages.value.filter((m) => m.id !== data.messageId)
        }
        loadConversations().catch(() => {})
        break
      }

      case 'conversation_hidden': {
        if (data.userId != null && Number(data.userId) !== Number(currentUserId.value)) break
        conversations.value = conversations.value.filter((c) => c.id !== data.conversationId)
        if (activeId.value === data.conversationId) {
          activeId.value = null
          messages.value = []
          hasMore.value = false
          reeditTarget.value = null
        }
        syncTotalUnread()
        break
      }

      case 'conversation':
      case 'order': {
        loadConversations().catch(() => {})
        refreshActiveMessages()
        break
      }
    }
  }

  async function onVisibilityChange() {
    if (document.hidden || unmounted || !userStore.isLogin) return
    if (pendingActiveRead && activeId.value) {
      pendingActiveRead = false
      const cid = activeId.value
      const conv = conversations.value.find((c) => c.id === cid)
      if (conv) conv.unreadCount = 0
      syncTotalUnread()
      try {
        await api.markRead(cid)
      } catch {}
    }
    if (unmounted) return
    await loadConversations({ silent: true }).catch(() => {})
    if (unmounted) return
    // 若当前会话仍处于可见状态且后端有未读，顺手标为已读并同步顶栏未读数
    const cur = activeId.value ? conversations.value.find((c) => c.id === activeId.value) : null
    if (cur && cur.unreadCount > 0 && !document.hidden) {
      cur.unreadCount = 0
      syncTotalUnread()
      api.markRead(cur.id).catch(() => {})
    } else {
      syncTotalUnread()
    }
    refreshActiveMessages()
  }

  function connectChatStream() {
    if (stream) {
      stream.close()
      stream = null
    }
    if (unmounted || !userStore.isLogin) {
      connection.value = 'offline'
      stopFallbackPoll()
      return
    }
    stream = createStream({
      onEvent: handleEvent,
      onStatus: (s) => {
        if (unmounted) return
        connection.value = s
        if (s === 'online') {
          stopFallbackPoll()
        } else {
          startFallbackPoll()
        }
      },
      onReconnect: () => {
        if (unmounted) return
        loadConversations({ silent: true }).catch(() => {})
        refreshActiveMessages()
      },
    })
  }

  /* ----------------------------- 生命周期 ----------------------------- */

  watch(
    () => userStore.token,
    async (nextToken, prevToken) => {
      if (nextToken === prevToken) return
      activeId.value = null
      messages.value = []
      conversations.value = []
      hasMore.value = false
      reeditTarget.value = null
      verifiedUserId.value = null
      if (!nextToken) {
        connectChatStream()
        return
      }
      try {
        const me = await userStore.fetchMe().catch(() => null)
        if (unmounted) return
        if (me?.id != null) verifiedUserId.value = Number(me.id)
        await loadConversations({ silent: true })
      } catch {}
      if (!unmounted) connectChatStream()
    }
  )

  watch(
    () => route.query.convId,
    async (nextConv) => {
      if (!nextConv || String(nextConv) === String(activeId.value || '')) return
      if (!conversations.value.some((c) => c.id === nextConv)) {
        await loadConversations().catch(() => {})
      }
      if (!unmounted && conversations.value.some((c) => c.id === nextConv)) {
        openConversation(String(nextConv))
      }
    }
  )

  onMounted(async () => {
    document.addEventListener('visibilitychange', onVisibilityChange)
    // 尽早建立共享 SSE 订阅，避免首屏加载期间漏掉实时消息
    connectChatStream()
    try {
      // 确保 userInfo（含 id 与头像）与当前 token 一致，避免切号后消息左右错位或头像缺失
      if (userStore.isLogin) {
        const me = await userStore.fetchMe().catch(() => null)
        if (unmounted) return
        if (me?.id != null) verifiedUserId.value = Number(me.id)
      }
      await loadConversations()
      if (unmounted) return
      const targetConv = typeof route.query.convId === 'string' ? route.query.convId : ''
      if (targetConv && conversations.value.some((c) => c.id === targetConv)) {
        await openConversation(targetConv)
      }
    } catch {
      // 错误提示由 axios 响应拦截器统一展示
    }
  })

  onBeforeUnmount(() => {
    unmounted = true
    stopFallbackPoll()
    document.removeEventListener('visibilitychange', onVisibilityChange)
    if (stream) {
      stream.close()
      stream = null
    }
  })

  return {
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
    showToast,
  }
}
