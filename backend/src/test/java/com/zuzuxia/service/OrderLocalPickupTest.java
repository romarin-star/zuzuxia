package com.zuzuxia.service;

import com.zuzuxia.chat.service.ChatService;
import com.zuzuxia.chat.service.ContractService;
import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.common.BizException;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("免审批直接下单：同城取货、押金冻结、全时段可租与拒绝审批操作")
class OrderLocalPickupTest {

    private Database db;
    private WalletService wallet;
    private CreditService credit;
    private NotificationService notify;
    private UserService users;
    private ContractService contract;
    private ChatService chat;
    private PushService push;
    private AddressService addresses;
    private OrderService orderService;

    @BeforeEach
    void setUp() {
        db = mock(Database.class);
        wallet = mock(WalletService.class);
        credit = mock(CreditService.class);
        notify = mock(NotificationService.class);
        users = mock(UserService.class);
        contract = mock(ContractService.class);
        chat = mock(ChatService.class);
        push = mock(PushService.class);
        addresses = mock(AddressService.class);

        orderService = new OrderService(db, wallet, credit, notify, users, contract, chat, push, addresses);
        UserContext.set(20L, "renter_user", "USER");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("下单跳过审批直接冻结押金生成待支付订单、同步聊天与站内通知")
    void create_directReservedWithDepositFreezeAndChat() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", 101L);
        item.put("ownerId", 10L);
        item.put("title", "佳能微单相机");
        item.put("status", "ON_SHELF");
        item.put("allTimeRentable", 0);
        item.put("dailyPrice", new BigDecimal("50.00"));
        item.put("deposit", new BigDecimal("200.00"));
        item.put("location", "西昌本地高校南门");
        item.put("city", "西昌市");
        item.put("address", "四川省凉山州西昌市学府路 1 号");

        when(db.one(eq("select * from item where id=? for update"), eq(101L))).thenReturn(item);
        when(db.count(startsWith("select count(*) from orders where item_id=? and status in"), eq(101L))).thenReturn(0L);
        when(db.count(startsWith("select count(*) from item_available_period"), eq(101L), any(), any())).thenReturn(1L);
        when(db.count(startsWith("select count(*) from orders where item_id=? and id<>?"), eq(101L), eq(0L), any(), any())).thenReturn(0L);
        when(db.one(eq("select balance from user where id=?"), eq(20L))).thenReturn(Map.of("balance", new BigDecimal("1000.00")));
        when(db.one(eq("select nickname,phone from user where id=?"), eq(10L)))
                .thenReturn(Map.of("nickname", "大出", "phone", "13900002222"));

        Map<String, Object> ownerDefault = new LinkedHashMap<>();
        ownerDefault.put("receiverName", "王五");
        ownerDefault.put("receiverPhone", "13700009999");
        ownerDefault.put("region", "四川省 凉山彝族自治州 西昌市");
        ownerDefault.put("address", "火把广场南门 3 栋");
        ownerDefault.put("postalCode", "615000");
        when(addresses.findDefaultForUser(10L)).thenReturn(ownerDefault);
        when(addresses.resolveCityForUser(20L)).thenReturn("西昌市");

        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        when(db.insert(startsWith("insert into orders("), argsCaptor.capture())).thenReturn(501L);

        Map<String, Object> saved = new LinkedHashMap<>();
        saved.put("id", 501L);
        saved.put("orderNo", "ord501");
        saved.put("itemId", 101L);
        saved.put("ownerId", 10L);
        saved.put("renterId", 20L);
        saved.put("status", "RESERVED");
        saved.put("deliveryReceiver", "王五");
        saved.put("deliveryPhone", "13700009999");
        saved.put("deliveryRegion", "四川省 凉山彝族自治州 西昌市");
        saved.put("deliveryAddress", "火把广场南门 3 栋");
        saved.put("deliveryPostalCode", "615000");
        when(db.one(eq("select * from orders where id=?"), eq(501L))).thenReturn(saved);
        when(db.one(contains("from item i left join category c"), eq(101L))).thenReturn(Map.of("id", 101L, "title", "佳能微单相机", "location", "西昌本地高校南门"));
        when(db.one(eq("select nickname,avatar,phone from user where id=?"), eq(10L))).thenReturn(Map.of("nickname", "大出", "phone", "13900002222"));
        when(db.one(eq("select nickname,avatar,phone from user where id=?"), eq(20L))).thenReturn(Map.of("nickname", "小租", "phone", "13800001111"));
        when(db.count(eq("select count(*) from review where order_id=? and reviewer_id=?"), eq(501L), eq(20L))).thenReturn(0L);
        when(db.rows(startsWith("select r.*"), eq(501L))).thenReturn(List.of());

        Map<String, Object> res = orderService.create(Map.of(
                "itemId", 101L,
                "startDate", "2026-12-10",
                "endDate", "2026-12-11"
        ));

        Object[] inserted = argsCaptor.getValue();
        assertEquals("王五", inserted[11]);
        assertEquals("13700009999", inserted[12]);
        assertEquals("四川省 凉山彝族自治州 西昌市", inserted[13]);
        assertEquals("火把广场南门 3 栋", inserted[14]);
        assertEquals("615000", inserted[15]);
        assertEquals("四川省 凉山彝族自治州 西昌市 火把广场南门 3 栋", res.get("deliveryFullAddress"));
        verify(wallet).change(eq(20L), eq(new BigDecimal("-200.00")), eq(new BigDecimal("200.00")), eq("DEPOSIT_FREEZE"), eq(501L), eq("押金冻结"));
        verify(contract).onOrderCreated(anyMap(), anyMap());
        verify(notify).push(eq(20L), eq("ORDER_CREATED"), anyString(), contains("2 小时"), eq("ORDER"), eq(501L));
        verify(notify).push(eq(10L), eq("ORDER_CREATED"), anyString(), contains("交付"), eq("ORDER"), eq(501L));
    }

    @Test
    @DisplayName("全时段可租物品下单时无需配置可租时段表记录")
    void create_allTimeRentableSkipsPeriodLookup() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", 103L);
        item.put("ownerId", 10L);
        item.put("title", "全时段帐篷");
        item.put("status", "ON_SHELF");
        item.put("allTimeRentable", 1);
        item.put("dailyPrice", new BigDecimal("30.00"));
        item.put("deposit", new BigDecimal("100.00"));
        item.put("city", "西昌市");
        item.put("location", "西昌市");

        when(db.one(eq("select * from item where id=? for update"), eq(103L))).thenReturn(item);
        when(db.count(startsWith("select count(*) from orders where item_id=? and status in"), eq(103L))).thenReturn(0L);
        when(db.count(startsWith("select count(*) from orders where item_id=? and id<>?"), eq(103L), eq(0L), any(), any())).thenReturn(0L);
        when(db.one(eq("select balance from user where id=?"), eq(20L))).thenReturn(Map.of("balance", new BigDecimal("500.00")));
        when(db.one(eq("select nickname,phone from user where id=?"), eq(10L))).thenReturn(Map.of("nickname", "大出"));
        when(addresses.resolveCityForUser(20L)).thenReturn("西昌市");
        when(db.insert(startsWith("insert into orders("), any(Object[].class))).thenReturn(503L);

        Map<String, Object> saved = new LinkedHashMap<>();
        saved.put("id", 503L);
        saved.put("orderNo", "ord503");
        saved.put("itemId", 103L);
        saved.put("ownerId", 10L);
        saved.put("renterId", 20L);
        saved.put("status", "RESERVED");
        when(db.one(eq("select * from orders where id=?"), eq(503L))).thenReturn(saved);
        when(db.one(contains("from item i left join category c"), eq(103L))).thenReturn(Map.of("id", 103L, "title", "全时段帐篷"));
        when(db.one(eq("select nickname,avatar,phone from user where id=?"), eq(10L))).thenReturn(Map.of("nickname", "大出"));
        when(db.one(eq("select nickname,avatar,phone from user where id=?"), eq(20L))).thenReturn(Map.of("nickname", "小租"));
        when(db.count(eq("select count(*) from review where order_id=? and reviewer_id=?"), eq(503L), eq(20L))).thenReturn(0L);
        when(db.rows(startsWith("select r.*"), eq(503L))).thenReturn(List.of());

        Map<String, Object> res = orderService.create(Map.of(
                "itemId", 103L,
                "startDate", "2026-12-12",
                "endDate", "2026-12-13"
        ));

        assertEquals(503L, res.get("id"));
        verify(db, never()).count(startsWith("select count(*) from item_available_period"), any(), any(), any());
    }

    @Test
    @DisplayName("跨城用户发起租赁申请时应被拦截")
    void create_rejectsCrossCityOrder() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", 102L);
        item.put("ownerId", 10L);
        item.put("title", "投影仪");
        item.put("status", "ON_SHELF");
        item.put("dailyPrice", new BigDecimal("40.00"));
        item.put("deposit", new BigDecimal("200.00"));
        item.put("city", "成都市");
        item.put("location", "成都市武侯区");

        when(db.one(eq("select * from item where id=? for update"), eq(102L))).thenReturn(item);
        when(db.count(startsWith("select count(*) from orders where item_id=? and status in"), eq(102L))).thenReturn(0L);
        when(db.count(startsWith("select count(*) from item_available_period"), eq(102L), any(), any())).thenReturn(1L);
        when(db.count(startsWith("select count(*) from orders where item_id=? and id<>?"), eq(102L), eq(0L), any(), any())).thenReturn(0L);
        when(db.count(startsWith("select count(*) from orders where item_id=? and renter_id=?"), eq(102L), eq(20L), any(), any())).thenReturn(0L);
        when(db.one(eq("select balance from user where id=?"), eq(20L))).thenReturn(Map.of("balance", new BigDecimal("1000.00")));
        when(db.one(eq("select nickname,phone from user where id=?"), eq(10L))).thenReturn(Map.of("nickname", "大出"));
        when(addresses.resolveCityForUser(20L)).thenReturn("西昌市");

        BizException ex = assertThrows(BizException.class, () -> orderService.create(Map.of(
                "itemId", 102L,
                "startDate", "2026-12-10",
                "endDate", "2026-12-11"
        )));
        assertTrue(ex.getMessage().contains("跨城"));
        verify(db, never()).insert(anyString(), any());
    }

    @Test
    @DisplayName("支付后进入待送达，不再支持旧发货与收货操作")
    void pay_transitionsToPaid_andShipPickRejected() {
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("id", 601L);
        order.put("orderNo", "ord601");
        order.put("itemId", 101L);
        order.put("ownerId", 10L);
        order.put("renterId", 20L);
        order.put("status", "RESERVED");
        order.put("rentAmount", new BigDecimal("100.00"));
        order.put("depositAmount", new BigDecimal("200.00"));
        order.put("startDate", "2026-12-10");
        order.put("endDate", "2026-12-11");
        order.put("days", 2);

        when(db.one(eq("select * from orders where id=?"), eq(601L))).thenReturn(order);
        when(db.one(eq("select id from item where id=? for update"), eq(101L))).thenReturn(Map.of("id", 101L));
        when(db.one(eq("select * from orders where id=? for update"), eq(601L))).thenReturn(order);
        when(db.one(eq("select title from item where id=(select item_id from orders where id=?)"), eq(601L)))
                .thenReturn(Map.of("title", "佳能微单相机"));
        when(db.one(contains("from item i left join category c"), eq(101L)))
                .thenReturn(Map.of("id", 101L, "title", "佳能微单相机", "location", "西昌市"));
        when(db.one(eq("select nickname,avatar,phone from user where id=?"), eq(10L)))
                .thenReturn(Map.of("nickname", "大出", "phone", "13900002222"));
        when(db.one(eq("select nickname,avatar,phone from user where id=?"), eq(20L)))
                .thenReturn(Map.of("nickname", "小租", "phone", "13800001111"));
        when(db.count(eq("select count(*) from review where order_id=? and reviewer_id=?"), eq(601L), eq(20L))).thenReturn(0L);
        when(db.rows(startsWith("select r.*"), eq(601L))).thenReturn(List.of());

        orderService.action(601L, "pay", null);

        verify(db).update(eq("update orders set status=?,paid_at=current_timestamp where id=?"), eq("PAID"), eq(601L));
        verify(contract).onOrderPaid(eq(order), anyMap());
        verify(notify).push(eq(10L), eq("ORDER_PAID"), contains("交付"), contains("已送达"), eq("ORDER"), eq(601L));
        verify(notify).push(eq(20L), eq("ORDER_PAID"), contains("合同"), contains("电子租赁合同"), eq("ORDER"), eq(601L));

        // 审批与旧发货收货动作均应被拒绝
        assertThrows(BizException.class, () -> orderService.action(601L, "confirm", null));
        assertThrows(BizException.class, () -> orderService.action(601L, "reject", "no"));
        assertThrows(BizException.class, () -> orderService.action(601L, "ship", null));
        assertThrows(BizException.class, () -> orderService.action(601L, "pick", null));
    }
}
