package com.zuzuxia.service;

import com.zuzuxia.chat.domain.MessageType;
import com.zuzuxia.chat.service.ChatService;
import com.zuzuxia.chat.service.ContractService;
import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("已送达按钮、出租方逾期交货顺延退费、租用人逾期归还自动追加费用")
class OrderOverdueAndDeliverTest {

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
        when(credit.overdueDelta(anyLong())).thenReturn(-5);
        when(chat.openOrCreate(anyLong(), anyLong(), any(), anyString())).thenReturn(Map.of("id", "c_test"));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void stubDetailLookups(long orderId, long itemId, long ownerId, long renterId, Map<String, Object> order) {
        when(db.one(eq("select * from orders where id=?"), eq(orderId))).thenReturn(order);
        when(db.one(eq("select id from item where id=? for update"), eq(itemId))).thenReturn(Map.of("id", itemId));
        when(db.one(eq("select * from orders where id=? for update"), eq(orderId))).thenReturn(order);
        when(db.one(eq("select title from item where id=(select item_id from orders where id=?)"), eq(orderId)))
                .thenReturn(Map.of("title", "索尼微单相机"));
        when(db.one(contains("from item i left join category c"), eq(itemId)))
                .thenReturn(Map.of("id", itemId, "title", "索尼微单相机", "location", "西昌市"));
        when(db.one(eq("select nickname,avatar,phone from user where id=?"), eq(ownerId)))
                .thenReturn(Map.of("nickname", "大出", "phone", "13900002222"));
        when(db.one(eq("select nickname,avatar,phone from user where id=?"), eq(renterId)))
                .thenReturn(Map.of("nickname", "小租", "phone", "13800001111"));
        when(db.count(eq("select count(*) from review where order_id=? and reviewer_id=?"), eq(orderId), anyLong())).thenReturn(0L);
        when(db.rows(startsWith("select r.*"), eq(orderId))).thenReturn(List.of());
    }

    @Test
    @DisplayName("OrderOverduePolicy 准确计算逾期交货退费与逾期归还追加费用")
    void policy_calculatesDeliveryDelayAndReturnOverdue() {
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("startDate", "2026-12-10");
        order.put("endDate", "2026-12-15");
        order.put("dailyPrice", new BigDecimal("50.00"));
        order.put("rentAmount", new BigDecimal("300.00"));

        // 按时送达
        var onTime = OrderOverduePolicy.calculateDeliveryDelay(order, LocalDate.of(2026, 12, 10));
        assertEquals(0, onTime.overdueDays());
        assertEquals(new BigDecimal("0.00"), onTime.refundAmount());
        assertEquals(LocalDate.of(2026, 12, 10), onTime.actualStartDate());

        // 出租方逾期 2 天送达 -> 起租日顺延至 12-12，应退 2 * 50 = 100
        var lateDelivery = OrderOverduePolicy.calculateDeliveryDelay(order, LocalDate.of(2026, 12, 12));
        assertEquals(2, lateDelivery.overdueDays());
        assertEquals(new BigDecimal("100.00"), lateDelivery.refundAmount());
        assertEquals(LocalDate.of(2026, 12, 12), lateDelivery.actualStartDate());

        // 租用人逾期 3 天归还 -> 追加 3 * 50 = 150
        var lateReturn = OrderOverduePolicy.calculateReturnOverdue(order, LocalDate.of(2026, 12, 18));
        assertEquals(3, lateReturn.overdueDays());
        assertEquals(new BigDecimal("150.00"), lateReturn.overdueFee());
    }

    @Test
    @DisplayName("出租人逾期点击已送达：顺延起租日、发平台警告并在确认归还时自动退还逾期费用")
    void deliverLate_warnsPostponesAndRefundsOnFinish() {
        LocalDate today = LocalDate.now();
        LocalDate twoDaysAgo = today.minusDays(2);
        LocalDate endDate = today.plusDays(3);

        Map<String, Object> order = new LinkedHashMap<>();
        order.put("id", 701L);
        order.put("orderNo", "ord701");
        order.put("itemId", 101L);
        order.put("ownerId", 10L);
        order.put("renterId", 20L);
        order.put("status", "PAID");
        order.put("startDate", twoDaysAgo.toString());
        order.put("endDate", endDate.toString());
        order.put("days", 6);
        order.put("dailyPrice", new BigDecimal("50.00"));
        order.put("rentAmount", new BigDecimal("300.00"));
        order.put("depositAmount", new BigDecimal("200.00"));
        stubDetailLookups(701L, 101L, 10L, 20L, order);

        // 1. 出租方逾期 2 天点击「已送达」
        UserContext.set(10L, "owner_user", "USER");
        orderService.action(701L, "deliver", null);

        verify(db).update(
                contains("actual_start_date=?, delivery_overdue_days=?, delivery_overdue_refund=?"),
                eq("RENTING"), eq(today), eq(2), eq(new BigDecimal("100.00")), eq(701L));
        verify(credit).change(eq(10L), eq(-5), contains("逾期交货"), eq("ORDER"), eq(701L));
        verify(notify).push(eq(10L), eq("ORDER_DELIVERY_OVERDUE"), contains("警告"), contains("延后"), eq("ORDER"), eq(701L));
        verify(notify).push(eq(20L), eq("ORDER_DELIVERY_OVERDUE"), contains("顺延"), contains("100.00"), eq("ORDER"), eq(701L));
        verify(chat).appendForRecipient(eq("c_test"), isNull(), eq(20L), eq(MessageType.SYSTEM), contains("平台逾期交货警告"), isNull(), isNull(), eq(1));

        // 2. 后续归还验收完成：自动退还 100.00 租金给租用人，出租方实结 200.00 租金，押金 200.00 原退
        order.put("status", "RETURNING");
        order.put("actualStartDate", today.toString());
        order.put("deliveryOverdueDays", 2);
        order.put("deliveryOverdueRefund", new BigDecimal("100.00"));
        order.put("returnOverdueDays", 0);
        order.put("returnOverdueFee", BigDecimal.ZERO);
        when(db.one(startsWith("select coalesce(sum(amount),0)"), eq(701L), eq(20L)))
                .thenReturn(Map.of("amount", BigDecimal.ZERO));
        when(db.one(eq("select frozen_balance from user where id=?"), eq(20L)))
                .thenReturn(Map.of("frozenBalance", new BigDecimal("200.00")));

        orderService.action(701L, "finish", null);

        verify(wallet).change(eq(20L), eq(new BigDecimal("100.00")), eq(BigDecimal.ZERO), eq("RENT_REFUND"), eq(701L), contains("逾期交货"));
        verify(wallet).change(eq(10L), eq(new BigDecimal("200.00")), eq(BigDecimal.ZERO), eq("RENT_INCOME"), eq(701L), eq("租金结算"));
        verify(wallet).change(eq(20L), eq(new BigDecimal("200.00")), eq(new BigDecimal("-200.00")), eq("DEPOSIT_REFUND"), eq(701L), eq("归还退押金"));
    }

    @Test
    @DisplayName("租用人逾期归还：发平台警告并在出租方确认归还后自动追加逾期费用")
    void returnLate_warnsAndAutoChargesOverdueFeeOnFinish() {
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(5);
        LocalDate endDate = today.minusDays(2); // 已逾期 2 天

        Map<String, Object> order = new LinkedHashMap<>();
        order.put("id", 702L);
        order.put("orderNo", "ord702");
        order.put("itemId", 101L);
        order.put("ownerId", 10L);
        order.put("renterId", 20L);
        order.put("status", "RENTING");
        order.put("startDate", startDate.toString());
        order.put("endDate", endDate.toString());
        order.put("days", 4);
        order.put("dailyPrice", new BigDecimal("50.00"));
        order.put("rentAmount", new BigDecimal("200.00"));
        order.put("depositAmount", new BigDecimal("200.00"));
        stubDetailLookups(702L, 101L, 10L, 20L, order);

        // 1. 租用人逾期 2 天发起归还 -> 记录逾期 2 天 / 追加费用 100.00，发平台警告
        UserContext.set(20L, "renter_user", "USER");
        orderService.action(702L, "return", null);

        verify(db).update(
                contains("return_overdue_days=?, return_overdue_fee=?"),
                eq("RETURNING"), eq(2), eq(new BigDecimal("100.00")), eq(702L));
        verify(notify).push(eq(20L), eq("ORDER_OVERDUE"), contains("警告"), contains("100.00"), eq("ORDER"), eq(702L));
        verify(chat).appendForRecipient(eq("c_test"), isNull(), eq(10L), eq(MessageType.SYSTEM), contains("平台逾期归还警告"), isNull(), isNull(), eq(1));

        // 2. 出租方确认归还 -> 余额仅有 40 元，剩余 60 元自动从押金抵扣，出租方收到全部 100 元追加费用，退还剩余 140 元押金
        order.put("status", "RETURNING");
        order.put("deliveryOverdueDays", 0);
        order.put("deliveryOverdueRefund", BigDecimal.ZERO);
        order.put("returnOverdueDays", 2);
        order.put("returnOverdueFee", new BigDecimal("100.00"));
        when(db.one(eq("select balance from user where id=?"), eq(20L)))
                .thenReturn(Map.of("balance", new BigDecimal("40.00")));
        when(db.one(eq("select frozen_balance from user where id=?"), eq(20L)))
                .thenReturn(Map.of("frozenBalance", new BigDecimal("200.00")), Map.of("frozenBalance", new BigDecimal("140.00")));
        when(db.one(startsWith("select coalesce(sum(amount),0)"), eq(702L), eq(20L)))
                .thenReturn(Map.of("amount", BigDecimal.ZERO), Map.of("amount", new BigDecimal("-60.00")));

        UserContext.set(10L, "owner_user", "USER");
        orderService.action(702L, "finish", null);

        verify(wallet).change(eq(10L), eq(new BigDecimal("200.00")), eq(BigDecimal.ZERO), eq("RENT_INCOME"), eq(702L), eq("租金结算"));
        verify(wallet).change(eq(20L), eq(new BigDecimal("-40.00")), eq(BigDecimal.ZERO), eq("OVERDUE_FEE"), eq(702L), contains("逾期 2 天"));
        verify(wallet).change(eq(10L), eq(new BigDecimal("40.00")), eq(BigDecimal.ZERO), eq("OVERDUE_INCOME"), eq(702L), contains("逾期 2 天"));
        verify(wallet).change(eq(20L), eq(BigDecimal.ZERO), eq(new BigDecimal("-60.00")), eq("DEPOSIT_DEDUCT"), eq(702L), contains("押金抵扣"));
        verify(wallet).change(eq(10L), eq(new BigDecimal("60.00")), eq(BigDecimal.ZERO), eq("OVERDUE_INCOME"), eq(702L), contains("押金抵扣"));
        verify(wallet).change(eq(20L), eq(new BigDecimal("140.00")), eq(new BigDecimal("-140.00")), eq("DEPOSIT_REFUND"), eq(702L), eq("归还退押金"));
    }
}
