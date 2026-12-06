import request from '@/api/request'

/**
 * 聊天模块接口（对齐后端 com.zuzuxia.chat.web.ChatController）。
 *
 * 路径统一挂在 /api/chat 下，避免与主平台已有接口冲突。
 */
export const chatApi = {
  /** 会话列表（以用户为单位，每对用户唯一一条会话） */
  listConversations(config) {
    return request.get('/chat/conversations', config)
  },

  /** 打开或复用与某用户的唯一会话 */
  openConversation(peerId, itemId = null) {
    return request.post('/chat/conversations/open', { peerId, itemId })
  },

  /** 服务端搜索：出租方名称 / 物品标题 / 租借单号 */
  searchConversations(keyword) {
    return request.get('/chat/conversations/search', { params: { keyword } })
  },

  getConversation(id) {
    return request.get(`/chat/conversations/${id}`)
  },

  /** 从当前用户的消息列表删除会话（不清除历史记录） */
  deleteConversation(id) {
    return request.delete(`/chat/conversations/${id}`)
  },

  /** 游标分页：before 为当前最早一条消息 id */
  getMessages(id, { before, limit = 30 } = {}, config = {}) {
    return request.get(`/chat/conversations/${id}/messages`, {
      ...config,
      params: { before, limit },
    })
  },

  sendMessage(id, { type, text, payload, clientMsgId, reeditMessageId }) {
    return request.post(`/chat/conversations/${id}/messages`, {
      type,
      text,
      payload,
      clientMsgId,
      reeditMessageId,
    })
  },

  markRead(id) {
    return request.post(`/chat/conversations/${id}/read`)
  },

  /** 删除自己发出的消息（仅本人界面隐藏，原数据保留） */
  deleteMessage(id, messageId) {
    return request.delete(`/chat/conversations/${id}/messages/${messageId}`)
  },

  /** 撤回自己发出的消息（原表不做修改） */
  recall(id, messageId) {
    return request.post(`/chat/conversations/${id}/messages/${messageId}/recall`)
  },

  listFollows(config) {
    return request.get('/chat/follows', config)
  },

  follow(userId) {
    return request.post(`/chat/follow/${userId}`)
  },

  unfollow(userId) {
    return request.delete(`/chat/follow/${userId}`)
  },
}
