package com.zuzuxia.chat.web;

import com.zuzuxia.chat.domain.MessageType;
import com.zuzuxia.chat.service.ChatService;
import com.zuzuxia.chat.service.SendMessageCommand;
import com.zuzuxia.chat.web.dto.SendMessageRequest;
import com.zuzuxia.common.BizException;
import com.zuzuxia.common.Result;
import com.zuzuxia.common.ResultCode;
import com.zuzuxia.security.UserContext;
import org.springframework.web.bind.annotation.*;

/**
 * 会话与消息接口。
 *
 * <pre>
 * GET    /api/chat/conversations                           会话列表
 * GET    /api/chat/conversations/search?keyword=           服务端搜索
 * GET    /api/chat/conversations/{id}                      会话详情
 * DELETE /api/chat/conversations/{id}                      从列表删除会话（不清除历史记录）
 * GET    /api/chat/conversations/{id}/messages             消息游标分页
 * POST   /api/chat/conversations/{id}/messages             发送消息
 * POST   /api/chat/conversations/{id}/read                 标记已读
 * DELETE /api/chat/conversations/{id}/messages/{mid}       删除消息（仅本人界面隐藏）
 * POST   /api/chat/conversations/{id}/messages/{mid}/recall 撤回消息（不修改原表数据）
 * </pre>
 */
@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService chat;

    public ChatController(ChatService chat) {
        this.chat = chat;
    }

    @GetMapping("/conversations")
    public Result<?> list() {
        return Result.success(chat.listConversations(UserContext.requireUserId()));
    }

    @PostMapping("/conversations/open")
    public Result<?> open(@RequestBody java.util.Map<String, Object> body) {
        Object peerObj = body.get("peerId");
        if (peerObj == null) {
            throw BizException.of(ResultCode.PARAM_ERROR, "缺少对方用户 ID");
        }
        long peerId = Long.parseLong(String.valueOf(peerObj));
        Long itemId = body.get("itemId") == null || String.valueOf(body.get("itemId")).isBlank()
                ? null : Long.parseLong(String.valueOf(body.get("itemId")));
        return Result.success(chat.openForUser(UserContext.requireUserId(), peerId, itemId));
    }

    @GetMapping("/conversations/search")
    public Result<?> search(@RequestParam(required = false) String keyword) {
        return Result.success(chat.search(UserContext.requireUserId(), keyword));
    }

    @GetMapping("/conversations/{id}")
    public Result<?> detail(@PathVariable String id) {
        return Result.success(chat.getConversation(id, UserContext.requireUserId()));
    }

    @DeleteMapping("/conversations/{id}")
    public Result<?> deleteConversation(@PathVariable String id) {
        chat.deleteConversation(id, UserContext.requireUserId());
        return Result.success();
    }

    @GetMapping("/conversations/{id}/messages")
    public Result<?> messages(@PathVariable String id,
                              @RequestParam(required = false) String before,
                              @RequestParam(defaultValue = "30") int limit) {
        return Result.success(chat.getMessages(id, UserContext.requireUserId(), before, limit));
    }

    private static final java.util.Set<MessageType> CLIENT_ALLOWED_TYPES = java.util.Set.of(
            MessageType.TEXT, MessageType.EMOJI, MessageType.IMAGE, MessageType.PRODUCT);

    @PostMapping("/conversations/{id}/messages")
    public Result<?> send(@PathVariable String id, @RequestBody SendMessageRequest body) {
        MessageType type = type(body.type());
        if (!CLIENT_ALLOWED_TYPES.contains(type)) {
            throw BizException.of(ResultCode.MESSAGE_TYPE_INVALID, "不允许发送该类型消息");
        }
        if ((type == MessageType.TEXT || type == MessageType.EMOJI)
                && (body.text() == null || body.text().isBlank())) {
            throw BizException.of(ResultCode.MESSAGE_EMPTY);
        }
        if (type == MessageType.IMAGE) {
            Object url = body.payload() == null ? null : body.payload().get("url");
            if (url == null || String.valueOf(url).isBlank()) {
                throw BizException.of(ResultCode.PARAM_ERROR, "图片地址不能为空");
            }
        }
        SendMessageCommand cmd = new SendMessageCommand(
                type, body.text(), body.payload(), body.clientMsgId(), body.reeditMessageId());
        return Result.success(chat.send(id, UserContext.requireUserId(), cmd));
    }

    @PostMapping("/conversations/{id}/read")
    public Result<?> read(@PathVariable String id) {
        chat.markRead(id, UserContext.requireUserId());
        return Result.success();
    }

    @DeleteMapping("/conversations/{id}/messages/{messageId}")
    public Result<?> deleteMessage(@PathVariable String id, @PathVariable String messageId) {
        chat.deleteMessageForSelf(id, UserContext.requireUserId(), messageId);
        return Result.success();
    }

    @PostMapping("/conversations/{id}/messages/{messageId}/recall")
    public Result<?> recall(@PathVariable String id, @PathVariable String messageId) {
        return Result.success(chat.recall(id, UserContext.requireUserId(), messageId));
    }

    private MessageType type(String raw) {
        if (raw == null || raw.isBlank()) {
            return MessageType.TEXT;
        }
        try {
            return MessageType.fromJson(raw);
        } catch (IllegalArgumentException e) {
            throw BizException.of(ResultCode.MESSAGE_TYPE_INVALID);
        }
    }
}
