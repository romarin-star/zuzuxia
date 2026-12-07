package com.zuzuxia.service;

import com.zuzuxia.chat.repository.ChatFollowRepository;
import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("物品上架审核、自动上架与站内通知实时推送")
class ItemAuditFlowTest {

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("管理员通过审核：物品自动上架为 ON_SHELF 并更新站内通知与实时事件")
    void approveItem_autoShelvesAndNotifiesOwner() {
        Database db = mock(Database.class);
        CreditService credit = mock(CreditService.class);
        UserService users = mock(UserService.class);
        NotificationService notify = mock(NotificationService.class);
        ChatFollowRepository follows = mock(ChatFollowRepository.class);
        AddressService addresses = mock(AddressService.class);
        PushService push = mock(PushService.class);

        ItemService service = new ItemService(db, credit, users, notify, follows, addresses, push, true);
        UserContext.set(1L, "admin", "ADMIN");

        Map<String, Object> pendingItem = new LinkedHashMap<>();
        pendingItem.put("id", 42L);
        pendingItem.put("ownerId", 2L);
        pendingItem.put("title", "索尼 A7M4 相机");
        pendingItem.put("status", "PENDING_REVIEW");

        when(db.one("select * from item where id=? for update", 42L)).thenReturn(pendingItem);
        when(db.rows("select id from user where role='ADMIN' and status='NORMAL'")).thenReturn(List.of(Map.of("id", 1L)));

        service.audit(42L, true, null);

        verify(db).update("update item set status='ON_SHELF',audit_reason=null,audited_at=current_timestamp where id=?", 42L);
        verify(notify).push(eq(2L), eq("ITEM_AUDIT"), eq("物品审核通过"), contains("自动上架"), eq("ITEM"), eq(42L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> targetsCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(push).publishToUsers(eq("item_audit"), payloadCaptor.capture(), targetsCaptor.capture());

        assertEquals(42L, payloadCaptor.getValue().get("itemId"));
        assertEquals("ON_SHELF", payloadCaptor.getValue().get("status"));
        assertEquals(Boolean.TRUE, payloadCaptor.getValue().get("approved"));
        assertTrue(targetsCaptor.getValue().contains(2L));
    }

    @Test
    @DisplayName("管理员驳回审核：更新为 REJECTED_APPROVAL 并仅写入站内通知与实时事件")
    void rejectItem_updatesStatusAndNotifiesOwner() {
        Database db = mock(Database.class);
        CreditService credit = mock(CreditService.class);
        UserService users = mock(UserService.class);
        NotificationService notify = mock(NotificationService.class);
        ChatFollowRepository follows = mock(ChatFollowRepository.class);
        AddressService addresses = mock(AddressService.class);
        PushService push = mock(PushService.class);

        ItemService service = new ItemService(db, credit, users, notify, follows, addresses, push, true);
        UserContext.set(1L, "admin", "ADMIN");

        Map<String, Object> pendingItem = new LinkedHashMap<>();
        pendingItem.put("id", 55L);
        pendingItem.put("ownerId", 3L);
        pendingItem.put("title", "户外帐篷");
        pendingItem.put("status", "PENDING_REVIEW");

        when(db.one("select * from item where id=? for update", 55L)).thenReturn(pendingItem);
        when(db.rows("select id from user where role='ADMIN' and status='NORMAL'")).thenReturn(List.of(Map.of("id", 1L)));

        service.audit(55L, false, "  图片模糊请重新拍摄清晰实拍图  ");

        verify(db).update(
                "update item set status='REJECTED_APPROVAL',audit_reason=?,audited_at=current_timestamp where id=?",
                "图片模糊请重新拍摄清晰实拍图", 55L
        );
        verify(notify).push(eq(3L), eq("ITEM_AUDIT"), eq("物品审核未通过"), contains("图片模糊请重新拍摄清晰实拍图"), eq("ITEM"), eq(55L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> targetsCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(push).publishToUsers(eq("item_audit"), payloadCaptor.capture(), targetsCaptor.capture());

        assertEquals(55L, payloadCaptor.getValue().get("itemId"));
        assertEquals("REJECTED_APPROVAL", payloadCaptor.getValue().get("status"));
        assertEquals(Boolean.FALSE, payloadCaptor.getValue().get("approved"));
        assertEquals("图片模糊请重新拍摄清晰实拍图", payloadCaptor.getValue().get("auditReason"));
        assertTrue(targetsCaptor.getValue().contains(3L));
    }

    @Test
    @DisplayName("违规下架物品可由出租人重新发起审核并通知管理员")
    void resubmitDelistedItem_movesToPendingReviewAndNotifiesAdmin() {
        Database db = mock(Database.class);
        CreditService credit = mock(CreditService.class);
        UserService users = mock(UserService.class);
        NotificationService notify = mock(NotificationService.class);
        ChatFollowRepository follows = mock(ChatFollowRepository.class);
        AddressService addresses = mock(AddressService.class);
        PushService push = mock(PushService.class);

        ItemService service = new ItemService(db, credit, users, notify, follows, addresses, push, true);
        UserContext.set(2L, "owner", "USER");

        Map<String, Object> delistedItem = new LinkedHashMap<>();
        delistedItem.put("id", 77L);
        delistedItem.put("ownerId", 2L);
        delistedItem.put("title", "微单镜头");
        delistedItem.put("status", "DELISTED");

        when(db.one(startsWith("select i.*,u.nickname"), eq(77L))).thenReturn(delistedItem);
        when(db.one("select id from item where id=? for update", 77L)).thenReturn(Map.of("id", 77L));
        when(db.count(startsWith("select count(*) from orders where item_id=? and status in"), eq(77L))).thenReturn(0L);
        when(db.rows("select id from user where role='ADMIN' and status='NORMAL'")).thenReturn(List.of(Map.of("id", 1L)));

        service.resubmit(77L);

        verify(db).update("update item set status=?, audit_reason=null where id=?", "PENDING_REVIEW", 77L);
        verify(notify).push(eq(2L), eq("ITEM_AUDIT"), eq("物品已重新提交审核"), contains("微单镜头"), eq("ITEM"), eq(77L));
        verify(notify).push(eq(1L), eq("ITEM_AUDIT"), eq("新的物品上架申请待审核"), contains("微单镜头"), eq("ITEM"), eq(77L));
    }
}
