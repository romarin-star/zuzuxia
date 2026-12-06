package com.zuzuxia.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zuzuxia.chat.domain.MessageType;
import com.zuzuxia.chat.repository.ChatConversationRepository;
import com.zuzuxia.chat.repository.ChatFollowRepository;
import com.zuzuxia.chat.repository.ChatMessageRepository;
import com.zuzuxia.chat.service.ChatService;
import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.mapper.Database;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatConversationVisibilityTest {

    private Database db;
    private ChatConversationRepository conversations;
    private ChatMessageRepository messages;
    private ChatFollowRepository follows;
    private PushService push;
    private ChatService service;

    @BeforeEach
    void setUp() {
        db = mock(Database.class);
        conversations = mock(ChatConversationRepository.class);
        messages = mock(ChatMessageRepository.class);
        follows = mock(ChatFollowRepository.class);
        push = mock(PushService.class);
        service = new ChatService(db, conversations, messages, follows, push, new ObjectMapper());
    }

    @Test
    void openEmptyPreSaleConversationDoesNotNotifyPeer() {
        when(conversations.findExisting(10L, 20L)).thenReturn(null);
        when(conversations.find(anyString())).thenReturn(Map.of(
                "id", "c_test", "memberId", 10L, "peerId", 20L, "createdBy", 10L));

        service.openOrCreate(10L, 20L, 99L, "preSale");

        // 新建咨询会话写入 createdBy = 10L（仅发起方可见）
        verify(conversations).insert(anyString(), eq(10L), eq(20L),
                eq("preSale"), eq("咨询中"), eq("pending"), eq(99L), isNull(), eq(10L));
        // 仅推送给发起方 10L，不推送给对方 20L
        verify(push).publishToUsers(eq("conversation"), any(), eq(10L));
        verify(push, never()).publishToUsers(eq("conversation"), any(), eq(10L), eq(20L));
    }

    @Test
    void openAfterSaleConversationIsVisibleAndPushedToBoth() {
        when(conversations.findExisting(10L, 20L)).thenReturn(null);
        when(conversations.find(anyString())).thenReturn(Map.of(
                "id", "c_order", "memberId", 10L, "peerId", 20L));

        service.openOrCreate(10L, 20L, 99L, "afterSale");

        verify(conversations).insert(anyString(), eq(10L), eq(20L),
                eq("afterSale"), eq("已生效"), eq("success"), eq(99L), isNull(), isNull());
        verify(push).publishToUsers(eq("conversation"), any(), eq(10L), eq(20L));
    }

    @Test
    void peerOpeningEmptyConversationMarksVisibleToBoth() {
        Map<String, Object> existing = Map.of(
                "id", "c_test", "memberId", 10L, "peerId", 20L, "createdBy", 10L);
        when(conversations.findExisting(20L, 10L)).thenReturn(existing);
        when(conversations.hasMessages("c_test")).thenReturn(false);
        when(conversations.find("c_test")).thenReturn(Map.of(
                "id", "c_test", "memberId", 10L, "peerId", 20L));

        service.openOrCreate(20L, 10L, null, "preSale");

        verify(conversations).markVisibleToBoth("c_test");
    }

    @Test
    void sendingFirstMessageTouchesConversationAndNotifiesBoth() {
        Map<String, Object> conv = Map.of("id", "c_test", "memberId", 10L, "peerId", 20L);
        when(conversations.find("c_test")).thenReturn(conv);
        when(messages.find(anyString())).thenReturn(Map.of(
                "id", "m_1", "conversationId", "c_test", "senderId", 10L,
                "type", "text", "text", "你好", "status", "sent", "createdAt", 1700000000000L));

        service.appendForRecipient("c_test", 10L, 20L, MessageType.TEXT, "你好", null, "cli_1", 1);

        verify(conversations).unhideForAll("c_test");
        verify(conversations).touch("c_test", 20L, 1);
        verify(push).publishToUsers(eq("message"), any(), eq(10L), eq(20L));
    }
}
