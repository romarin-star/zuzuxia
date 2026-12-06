package com.zuzuxia.service;

import com.zuzuxia.chat.repository.ChatFollowRepository;
import com.zuzuxia.chat.service.ChatService;
import com.zuzuxia.chat.service.ContractService;
import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.common.BizException;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("租赁模式（长期租赁 / 一次租赁）权限与归还后上下架流转")
class RentalModeTest {

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("出租方切换租赁模式成功，非法模式与非本人操作被拒绝")
    void updateRentalMode_togglesAndChecksOwner() {
        Database db = mock(Database.class);
        ItemService service = new ItemService(
                db, mock(CreditService.class), mock(UserService.class),
                mock(NotificationService.class), mock(ChatFollowRepository.class),
                mock(AddressService.class), mock(PushService.class), false
        );

        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", 10L);
        item.put("ownerId", 2L);
        item.put("status", "ON_SHELF");
        item.put("rentalMode", "LONG_TERM");
        when(db.one(startsWith("select i.*,u.nickname"), eq(10L))).thenReturn(item);
        when(db.update("update item set rental_mode=? where id=? and owner_id=?", "ONE_TIME", 10L, 2L)).thenReturn(1);

        UserContext.set(2L, "owner", "USER");
        Map<String, Object> res = service.updateRentalMode(10L, "ONE_TIME");
        assertEquals("ONE_TIME", res.get("rentalMode"));
        verify(db).update("update item set rental_mode=? where id=? and owner_id=?", "ONE_TIME", 10L, 2L);

        assertThrows(BizException.class, () -> service.updateRentalMode(10L, "INVALID"));

        UserContext.set(3L, "other", "USER");
        assertThrows(BizException.class, () -> service.updateRentalMode(10L, "LONG_TERM"));
    }

    @Test
    @DisplayName("公开列表隐藏 rentalMode，我的发布保留 rentalMode")
    void list_hidesRentalModeForPublicAndKeepsForMine() {
        Database db = mock(Database.class);
        AddressService addresses = mock(AddressService.class);
        when(addresses.resolveCityForUser(any())).thenReturn("西昌市");
        ChatFollowRepository follows = mock(ChatFollowRepository.class);
        when(follows.listFollowingIds(anyLong())).thenReturn(Set.of());

        ItemService service = new ItemService(
                db, mock(CreditService.class), mock(UserService.class),
                mock(NotificationService.class), follows, addresses, mock(PushService.class), false
        );

        Map<String, Object> pubRow = new LinkedHashMap<>();
        pubRow.put("id", 1L);
        pubRow.put("ownerId", 2L);
        pubRow.put("status", "ON_SHELF");
        pubRow.put("rentalMode", "ONE_TIME");
        when(db.page(anyString(), anyString(), anyList(), anyInt(), anyInt(), anyString()))
                .thenReturn(new LinkedHashMap<>(Map.of("list", new ArrayList<>(List.of(pubRow)), "total", 1L)));

        UserContext.set(3L, "viewer", "USER");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> pubList = (List<Map<String, Object>>) service.list(Map.of(), "public").get("list");
        assertFalse(pubList.get(0).containsKey("rentalMode"));

        Map<String, Object> mineRow = new LinkedHashMap<>();
        mineRow.put("id", 1L);
        mineRow.put("ownerId", 2L);
        mineRow.put("status", "ON_SHELF");
        mineRow.put("rentalMode", "ONE_TIME");
        when(db.page(anyString(), anyString(), anyList(), anyInt(), anyInt(), anyString()))
                .thenReturn(new LinkedHashMap<>(Map.of("list", new ArrayList<>(List.of(mineRow)), "total", 1L)));
        when(db.rows(startsWith("select item_id, status from orders"), any())).thenReturn(List.of());

        UserContext.set(2L, "owner", "USER");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> mineList = (List<Map<String, Object>>) service.list(Map.of(), "mine").get("list");
        assertEquals("ONE_TIME", mineList.get(0).get("rentalMode"));
    }

    @Test
    @DisplayName("一次租赁订单归还验收完成后自动下架，长期租赁保持上架恢复待出租")
    void finishOrder_autoOffShelvesOneTimeAndKeepsLongTerm() {
        Database db = mock(Database.class);
        WalletService wallet = mock(WalletService.class);
        CreditService credit = mock(CreditService.class);
        NotificationService notify = mock(NotificationService.class);
        UserService users = mock(UserService.class);
        ContractService contract = mock(ContractService.class);
        ChatService chat = mock(ChatService.class);
        PushService push = mock(PushService.class);
        AddressService addresses = mock(AddressService.class);

        OrderService orderService = new OrderService(db, wallet, credit, notify, users, contract, chat, push, addresses);

        Map<String, Object> order = new LinkedHashMap<>();
        order.put("id", 99L);
        order.put("orderNo", "ORD202612050099");
        order.put("itemId", 10L);
        order.put("ownerId", 2L);
        order.put("renterId", 3L);
        order.put("status", "RETURNING");
        order.put("startDate", LocalDate.now().minusDays(2).toString());
        order.put("endDate", LocalDate.now().toString());
        order.put("days", 3);
        order.put("dailyPrice", new BigDecimal("50.00"));
        order.put("rentAmount", new BigDecimal("150.00"));
        order.put("depositAmount", new BigDecimal("200.00"));
        order.put("deliveryOverdueDays", 0);
        order.put("deliveryOverdueRefund", BigDecimal.ZERO);
        order.put("returnOverdueDays", 0);
        order.put("returnOverdueFee", BigDecimal.ZERO);

        when(db.one("select * from orders where id=?", 99L)).thenReturn(order);
        when(db.one("select * from orders where id=? for update", 99L)).thenReturn(order);
        when(db.one("select id from item where id=? for update", 10L)).thenReturn(Map.of("id", 10L));
        when(db.one("select coalesce(sum(amount),0) amount from wallet_transaction where order_id=? and user_id=? and type='DEPOSIT_DEDUCT'", 99L, 3L))
                .thenReturn(Map.of("amount", BigDecimal.ZERO));
        when(db.one("select frozen_balance from user where id=?", 3L)).thenReturn(Map.of("frozenBalance", new BigDecimal("200.00")));
        when(db.one("select title from item where id=(select item_id from orders where id=?)", 99L)).thenReturn(Map.of("title", "露营帐篷"));
        when(db.one(startsWith("select i.title,i.location"), eq(10L))).thenReturn(Map.of("title", "露营帐篷"));
        when(db.one("select nickname,avatar,phone from user where id=?", 2L)).thenReturn(Map.of("nickname", "物主"));
        when(db.one("select nickname,avatar,phone from user where id=?", 3L)).thenReturn(Map.of("nickname", "租客"));
        when(db.count("select count(*) from review where order_id=? and reviewer_id=?", 99L, 2L)).thenReturn(0L);
        when(db.rows(startsWith("select r.*,u.nickname"), eq(99L))).thenReturn(List.of());

        // 一次租赁：SQL 命中更新 1 行，自动下架并推送 item_audit
        when(db.update("update item set status='OFF_SHELF' where id=? and status='ON_SHELF' and rental_mode='ONE_TIME'", 10L))
                .thenReturn(1);

        UserContext.set(2L, "owner", "USER");
        orderService.action(99L, "finish", null);

        verify(db).update("update item set status='OFF_SHELF' where id=? and status='ON_SHELF' and rental_mode='ONE_TIME'", 10L);
        verify(notify).push(eq(2L), eq("ORDER_FINISHED"), eq("订单已完成"), contains("一次租赁，已自动下架"), eq("ORDER"), eq(99L));
        verify(push).publishToUsers(eq("item_audit"), argThat(m -> "OFF_SHELF".equals(((Map<?, ?>) m).get("status"))), eq(2L));

        // 长期租赁：SQL 更新返回 0 行，不下架也不推送下架事件
        reset(notify, push);
        when(db.update("update item set status='OFF_SHELF' where id=? and status='ON_SHELF' and rental_mode='ONE_TIME'", 10L))
                .thenReturn(0);
        orderService.action(99L, "finish", null);

        verify(notify).push(eq(2L), eq("ORDER_FINISHED"), eq("订单已完成"), argThat(msg -> !msg.contains("自动下架")), eq("ORDER"), eq(99L));
        verify(push, never()).publishToUsers(eq("item_audit"), any(), anyLong());
    }

    @Test
    @DisplayName("物品被租用后，其他用户无法浏览详情，仅物主、当前租用人与管理员可查看")
    void detail_blocksThirdPartyWhenRented() {
        Database db = mock(Database.class);
        AddressService addresses = mock(AddressService.class);
        when(addresses.resolveCityForUser(any())).thenReturn("西昌市");
        ChatFollowRepository follows = mock(ChatFollowRepository.class);
        when(follows.isFollowing(anyLong(), anyLong())).thenReturn(false);

        ItemService service = new ItemService(
                db, mock(CreditService.class), mock(UserService.class),
                mock(NotificationService.class), follows, addresses, mock(PushService.class), false
        );

        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", 88L);
        item.put("ownerId", 2L);
        item.put("status", "ON_SHELF");
        item.put("allTimeRentable", 1);
        item.put("city", "西昌市");
        when(db.one(startsWith("select i.*,u.nickname"), eq(88L))).thenReturn(item);
        when(db.one(startsWith("select status, renter_id from orders"), eq(88L)))
                .thenReturn(Map.of("status", "RESERVED", "renterId", 3L));
        when(db.rows(startsWith("select url from item_image"), eq(88L))).thenReturn(List.of());
        when(db.rows(startsWith("select * from item_available_period"), eq(88L))).thenReturn(List.of());
        when(db.rows(startsWith("select start_date,end_date from orders"), eq(88L))).thenReturn(List.of());
        when(db.one(eq("select credit_score from user where id=?"), eq(2L))).thenReturn(Map.of("creditScore", 90));
        when(db.one(eq("select nickname, phone from user where id=?"), eq(2L))).thenReturn(Map.of("nickname", "物主"));
        when(db.count(startsWith("select count(*) from favorite"), eq(88L), anyLong())).thenReturn(0L);

        // 第三方用户被拦截
        UserContext.set(4L, "other", "USER");
        BizException ex = assertThrows(BizException.class, () -> service.detail(88L));
        assertTrue(ex.getMessage().contains("已被其他用户租用"));

        // 游客也被拦截
        UserContext.clear();
        assertThrows(BizException.class, () -> service.detail(88L));

        // 当前租用人可查看
        UserContext.set(3L, "renter", "USER");
        Map<String, Object> renterView = service.detail(88L);
        assertEquals(true, renterView.get("rented"));
        assertEquals(true, renterView.get("allTimeRentable"));

        // 物主可查看
        UserContext.set(2L, "owner", "USER");
        assertNotNull(service.detail(88L));
    }

    @Test
    @DisplayName("归还待验收时仅出租人可登记损坏，租用人调用被拒绝")
    void disputeOrder_onlyOwnerAllowed() {
        Database db = mock(Database.class);
        WalletService wallet = mock(WalletService.class);
        CreditService credit = mock(CreditService.class);
        NotificationService notify = mock(NotificationService.class);
        UserService users = mock(UserService.class);
        ContractService contract = mock(ContractService.class);
        ChatService chat = mock(ChatService.class);
        PushService push = mock(PushService.class);
        AddressService addresses = mock(AddressService.class);

        OrderService orderService = new OrderService(db, wallet, credit, notify, users, contract, chat, push, addresses);

        Map<String, Object> order = new LinkedHashMap<>();
        order.put("id", 101L);
        order.put("orderNo", "ORD202612060101");
        order.put("itemId", 10L);
        order.put("ownerId", 2L);
        order.put("renterId", 3L);
        order.put("status", "RETURNING");
        order.put("rentAmount", new BigDecimal("50.00"));
        order.put("depositAmount", new BigDecimal("200.00"));

        when(db.one("select * from orders where id=?", 101L)).thenReturn(order);
        when(db.one("select * from orders where id=? for update", 101L)).thenReturn(order);
        when(db.one("select title from item where id=(select item_id from orders where id=?)", 101L))
                .thenReturn(Map.of("title", "测试相机"));
        when(db.one(startsWith("select i.title,i.location"), eq(10L))).thenReturn(Map.of("title", "测试相机"));
        when(db.one("select nickname,avatar,phone from user where id=?", 2L)).thenReturn(Map.of("nickname", "物主"));
        when(db.one("select nickname,avatar,phone from user where id=?", 3L)).thenReturn(Map.of("nickname", "租客"));
        when(db.count("select count(*) from review where order_id=? and reviewer_id=?", 101L, 2L)).thenReturn(0L);
        when(db.rows(startsWith("select r.*,u.nickname"), eq(101L))).thenReturn(List.of());

        // 租用人尝试登记损坏 -> 拒绝
        UserContext.set(3L, "renter", "USER");
        BizException ex = assertThrows(BizException.class, () -> orderService.action(101L, "dispute", "误操作"));
        assertEquals(com.zuzuxia.common.ResultCode.NO_PERMISSION_FOR_ORDER, ex.getResultCode());
        verify(db, never()).update(startsWith("update orders set dispute_reason=?"), any(), any());

        // 出租人登记损坏 -> 成功并通知租用人
        UserContext.set(2L, "owner", "USER");
        orderService.action(101L, "dispute", "镜头划伤");
        verify(db).update("update orders set dispute_reason=? where id=?", "镜头划伤", 101L);
        verify(notify).push(eq(3L), eq("ORDER_DISPUTE"), eq("出租方已登记损坏"), contains("镜头划伤"), eq("ORDER"), eq(101L));
    }

    @Test
    @DisplayName("用户主页在租物品接口仅返回该用户已上架且未被占用的物品，且不泄露 rentalMode")
    void list_userPublicFiltersOwnerOnShelfAndExcludesActiveOrders() {
        Database db = mock(Database.class);
        AddressService addresses = mock(AddressService.class);
        ChatFollowRepository follows = mock(ChatFollowRepository.class);
        when(follows.listFollowingIds(anyLong())).thenReturn(Set.of());

        ItemService service = new ItemService(
                db, mock(CreditService.class), mock(UserService.class),
                mock(NotificationService.class), follows, addresses, mock(PushService.class), false
        );

        Map<String, Object> itemRow = new LinkedHashMap<>();
        itemRow.put("id", 54L);
        itemRow.put("ownerId", 4L);
        itemRow.put("status", "ON_SHELF");
        itemRow.put("rentalMode", "ONE_TIME");
        when(db.page(anyString(), contains("not exists(select 1 from orders o where o.item_id=i.id"), eq(List.of(4L)), eq(1), eq(8), anyString()))
                .thenReturn(new LinkedHashMap<>(Map.of("list", new ArrayList<>(List.of(itemRow)), "total", 1L)));

        UserContext.set(2L, "viewer", "USER");
        Map<String, Object> res = service.list(Map.of("ownerId", "4", "page", "1", "size", "8"), "userPublic");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) res.get("list");
        assertEquals(1, list.size());
        assertFalse(list.get(0).containsKey("rentalMode"));
        verify(addresses, never()).resolveCityForUser(any());
    }
}
