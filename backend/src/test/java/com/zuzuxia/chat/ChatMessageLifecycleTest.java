package com.zuzuxia.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zuzuxia.chat.domain.ChatMessage;
import com.zuzuxia.chat.domain.MessageType;
import com.zuzuxia.chat.repository.ChatConversationRepository;
import com.zuzuxia.chat.repository.ChatFollowRepository;
import com.zuzuxia.chat.repository.ChatMessageRepository;
import com.zuzuxia.chat.service.ChatService;
import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.chat.service.SendMessageCommand;
import com.zuzuxia.common.BizException;
import com.zuzuxia.common.ResultCode;
import com.zuzuxia.mapper.Database;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("会话删除、消息个人删除、消息撤回与重新编辑")
class ChatMessageLifecycleTest {

    private Map<String, Object> convRow(String id, long memberId, long peerId) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("memberId", memberId);
        row.put("peerId", peerId);
        return row;
    }

    private Map<String, Object> msgRow(String id, String convId, Long senderId, String type, String text) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("conversationId", convId);
        row.put("senderId", senderId);
        row.put("type", type);
        row.put("text", text);
        row.put("status", "sent");
        row.put("createdAt", System.currentTimeMillis());
        return row;
    }

    @Test
    @DisplayName("删除会话仅对本人隐藏列表项，不清除消息记录，且再次打开可恢复")
    void deleteConversation_hidesWithoutClearingMessages() {
        Database db = mock(Database.class);
        ChatConversationRepository convRepo = mock(ChatConversationRepository.class);
        ChatMessageRepository msgRepo = mock(ChatMessageRepository.class);
        ChatFollowRepository followRepo = mock(ChatFollowRepository.class);
        PushService push = mock(PushService.class);

        ChatService service = new ChatService(db, convRepo, msgRepo, followRepo, push, new ObjectMapper());
        when(convRepo.find("c_1")).thenReturn(convRow("c_1", 2L, 3L));

        service.deleteConversation("c_1", 2L);

        verify(convRepo).hideForUser(2L, "c_1");
        verify(convRepo).markRead("c_1", 2L);
        verify(push).publishToUsers(eq("conversation_hidden"), any(), eq(2L));
        verifyNoInteractions(msgRepo);

        when(convRepo.findExisting(2L, 3L)).thenReturn(convRow("c_1", 2L, 3L));
        service.openOrCreate(2L, 3L, null, "preSale");
        verify(convRepo).unhideForUser(2L, "c_1");
    }

    @Test
    @DisplayName("删除自己发出的消息仅写入隐藏表，不修改原消息；租赁信息与合同不可删除")
    void deleteMessageForSelf_onlyHidesOwnNonProtectedMessages() {
        Database db = mock(Database.class);
        ChatConversationRepository convRepo = mock(ChatConversationRepository.class);
        ChatMessageRepository msgRepo = mock(ChatMessageRepository.class);
        ChatFollowRepository followRepo = mock(ChatFollowRepository.class);
        PushService push = mock(PushService.class);

        ChatService service = new ChatService(db, convRepo, msgRepo, followRepo, push, new ObjectMapper());
        when(convRepo.find("c_1")).thenReturn(convRow("c_1", 2L, 3L));

        // 自己发出的文本消息：可删除，仅写入 hideForUser，只推送给本人
        when(msgRepo.find("m_text")).thenReturn(msgRow("m_text", "c_1", 2L, "text", "你好"));
        service.deleteMessageForSelf("c_1", 2L, "m_text");
        verify(msgRepo).hideForUser(2L, "c_1", "m_text");
        verify(push).publishToUsers(eq("message_deleted"), any(), eq(2L));

        // 对方发出的消息：不可删除
        when(msgRepo.find("m_other")).thenReturn(msgRow("m_other", "c_1", 3L, "text", "对方消息"));
        BizException exOther = assertThrows(BizException.class, () -> service.deleteMessageForSelf("c_1", 2L, "m_other"));
        assertEquals(ResultCode.FORBIDDEN, exOther.getResultCode());

        // 租赁信息（order）、租赁合同（contract）、系统消息（system）：不可删除
        for (String protectedType : List.of("order", "contract", "system")) {
            String mid = "m_" + protectedType;
            when(msgRepo.find(mid)).thenReturn(msgRow(mid, "c_1", 2L, protectedType, "受保护消息"));
            BizException ex = assertThrows(BizException.class, () -> service.deleteMessageForSelf("c_1", 2L, mid));
            assertEquals(ResultCode.PARAM_ERROR, ex.getResultCode());
        }
    }

    @Test
    @DisplayName("撤回不修改原消息，仅撤回方获取原文用于重新编辑，租赁信息与合同不可撤回")
    void recallAndReedit_keepsOriginalRowAndDismissesNoticeOnResend() {
        Database db = mock(Database.class);
        ChatConversationRepository convRepo = mock(ChatConversationRepository.class);
        ChatMessageRepository msgRepo = mock(ChatMessageRepository.class);
        ChatFollowRepository followRepo = mock(ChatFollowRepository.class);
        PushService push = mock(PushService.class);

        ChatService service = new ChatService(db, convRepo, msgRepo, followRepo, push, new ObjectMapper());
        when(convRepo.find("c_1")).thenReturn(convRow("c_1", 2L, 3L));
        when(db.one("select username, nickname from user where id=?", 2L))
                .thenReturn(Map.of("username", "demo01", "nickname", "林远航"));

        // 租赁信息与租赁合同不可撤回
        for (String protectedType : List.of("order", "contract", "system")) {
            String mid = "m_" + protectedType;
            when(msgRepo.find(mid)).thenReturn(msgRow(mid, "c_1", 2L, protectedType, "受保护消息"));
            BizException ex = assertThrows(BizException.class, () -> service.recall("c_1", 2L, mid));
            assertEquals(ResultCode.PARAM_ERROR, ex.getResultCode());
        }

        // 发送超过 2 分钟的消息不可撤回
        Map<String, Object> oldMsg = msgRow("m_old", "c_1", 2L, "text", "两分钟前的消息");
        oldMsg.put("createdAt", System.currentTimeMillis() - 125_000L);
        when(msgRepo.find("m_old")).thenReturn(oldMsg);
        BizException exOld = assertThrows(BizException.class, () -> service.recall("c_1", 2L, "m_old"));
        assertEquals(ResultCode.PARAM_ERROR, exOld.getResultCode());
        assertTrue(exOld.getMessage().contains("2 分钟"));

        // 撤回自己发出的文本消息（2 分钟内）
        when(msgRepo.find("m_1")).thenReturn(msgRow("m_1", "c_1", 2L, "text", "原消息内容"));
        Map<String, Object> recallRes = service.recall("c_1", 2L, "m_1");
        verify(msgRepo).markRecalled("m_1", "c_1", 2L);
        assertEquals("原消息内容", recallRes.get("reeditText"));
        assertEquals("林远航", recallRes.get("recalledByName"));

        // 推送给撤回方含 reeditText，推送给对方不含 reeditText
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> selfCap = ArgumentCaptor.forClass(Map.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> peerCap = ArgumentCaptor.forClass(Map.class);
        verify(push).publishToUsers(eq("recall"), selfCap.capture(), eq(2L));
        verify(push).publishToUsers(eq("recall"), peerCap.capture(), eq(3L));
        assertEquals("原消息内容", selfCap.getValue().get("reeditText"));
        assertFalse(peerCap.getValue().containsKey("reeditText"));

        // 查询历史消息：撤回方拿到 reeditText，对方拿不到原文
        Map<String, Object> recalledRow = msgRow("m_1", "c_1", 2L, "text", "原消息内容");
        recalledRow.put("recalledBy", 2L);
        recalledRow.put("recalledByName", "林远航");
        when(msgRepo.page("c_1", 2L, null, 30)).thenReturn(List.of(recalledRow));
        when(msgRepo.page("c_1", 3L, null, 30)).thenReturn(List.of(recalledRow));

        @SuppressWarnings("unchecked")
        List<ChatMessage> selfList = (List<ChatMessage>) service.getMessages("c_1", 2L, null, 30).get("messages");
        @SuppressWarnings("unchecked")
        List<ChatMessage> peerList = (List<ChatMessage>) service.getMessages("c_1", 3L, null, 30).get("messages");
        assertTrue(selfList.getFirst().recalled());
        assertNull(selfList.getFirst().text());
        assertEquals("原消息内容", selfList.getFirst().reeditText());
        assertTrue(peerList.getFirst().recalled());
        assertNull(peerList.getFirst().text());
        assertNull(peerList.getFirst().reeditText());

        // 重新编辑并发送新消息：隐藏撤回提示并推送 recall_dismiss 给双方
        when(msgRepo.findByClientMsgId("c_1", "cid_1")).thenReturn(null);
        when(msgRepo.find(argThat(id -> id != null && id.startsWith("m_") && !"m_1".equals(id))))
                .thenAnswer(inv -> msgRow(inv.getArgument(0), "c_1", 2L, "text", "修改后的内容"));
        when(msgRepo.dismissRecallNotice("m_1", "c_1", 2L)).thenReturn(1);

        service.send("c_1", 2L, new SendMessageCommand(MessageType.TEXT, "修改后的内容", null, "cid_1", "m_1"));
        verify(msgRepo).dismissRecallNotice("m_1", "c_1", 2L);
        verify(push).publishToUsers(eq("recall_dismiss"), eq(Map.of("conversationId", "c_1", "messageId", "m_1")), eq(2L), eq(3L));
    }
}
