package com.zuzuxia.service;

import com.zuzuxia.chat.domain.MessageType;
import com.zuzuxia.chat.service.ChatService;
import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.mapper.Database;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.LongPredicate;
import java.util.function.Supplier;

/**
 * 订单超时与过期处理（规格要求：待审批 72h 自动拒绝、已同意 2h 未支付自动取消、
 * 待验收 48h 自动确认、租赁中届满转已逾期）。
 *
 * <p>隔离粒度两级：
 * <ul>
 *   <li>一条规则整体失败，不影响其余三条；</li>
 *   <li>单条订单处理失败，只有这一单回滚并跳过，其余订单照常处理。</li>
 * </ul>
 * 单条订单的处理通过自代理调用 {@code *One} 方法，确保每个订单各自一个事务——
 * 同类内部直接调用不会经过 AOP，此前 {@code @Transactional} 实际从未生效，
 * 一次「改状态成功、扣款失败」就会留下半截状态。
 *
 * <p>单轮每类最多处理 200 单，避免长时间持锁。
 */
@Service
public class OrderTimeoutService {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutService.class);

    /** 待审批超过 72 小时自动拒绝 */
    static final int PENDING_HOURS = 72;
    /** 已同意后 2 小时未支付自动取消 */
    static final int PAY_HOURS = 2;
    /** 待验收超过 48 小时自动确认完成 */
    static final int ACCEPT_HOURS = 48;

    private final Database db;
    private final WalletService wallet;
    private final CreditService credit;
    private final NotificationService notify;
    private final ChatService chat;
    private final PushService push;
    /** 自代理：保证每一单的处理真正跑在事务里 */
    private final OrderTimeoutService self;

    public OrderTimeoutService(Database db, WalletService wallet, CreditService credit,
                               NotificationService notify, ChatService chat, PushService push,
                               @Lazy OrderTimeoutService self) {
        this.db = db;
        this.wallet = wallet;
        this.credit = credit;
        this.notify = notify;
        this.chat = chat;
        this.push = push;
        this.self = self;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    public void sweep() {
        runAll();
    }

    /** 手动触发全部规则，返回各规则处理条数 */
    public Map<String, Integer> runAll() {
        return Map.of(
                "rejected", rule("待审批超时拒绝", this::expirePending),
                "cancelled", rule("未支付超时取消", this::cancelUnpaid),
                "deliveryOverdue", rule("逾期交货警告", this::warnOverdueDelivery),
                "finished", rule("待验收超时确认", this::confirmOverdueAcceptance),
                "overdue", rule("租赁届满转逾期", this::markOverdue)
        );
    }

    /** 单条规则失败不连带其余规则：失败只记日志，本轮该规则计 0 条 */
    private int rule(String name, Supplier<Integer> body) {
        try {
            return body.get();
        } catch (RuntimeException e) {
            log.warn("[order-timeout] 规则「{}」本轮失败：{}", name, e.getMessage());
            return 0;
        }
    }

    /** 待审批超时 → 已拒绝 */
    public int expirePending() {
        return each(db.rows("select id from orders where status='PENDING' and created_at < ? limit 200",
                LocalDateTime.now().minusHours(PENDING_HOURS)), self::expirePendingOne);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean expirePendingOne(long id) {
        var o = lockOrder(id);
        if (o == null || !"PENDING".equals(o.get("status"))) return false;
        long renter = ((Number) o.get("renterId")).longValue();
        long owner = ((Number) o.get("ownerId")).longValue();
        db.update("update orders set status='REJECTED', reject_reason=?, cancelled_at=current_timestamp where id=?",
                "超过 72 小时未处理，系统自动拒绝", id);
        notify.push(renter, "ORDER_REJECTED", "申请超时自动拒绝",
                "出租人超过 72 小时未处理，申请已自动关闭", "ORDER", id);
        syncAfterTransition(id, "REJECTED", owner, renter);
        return true;
    }

    /** 已同意但 2 小时未支付 → 自动取消，解冻押金 */
    public int cancelUnpaid() {
        return each(db.rows("select id from orders where status='RESERVED' and confirmed_at is not null and confirmed_at < ? limit 200",
                LocalDateTime.now().minusHours(PAY_HOURS)), self::cancelUnpaidOne);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean cancelUnpaidOne(long id) {
        var o = lockOrder(id);
        if (o == null || !"RESERVED".equals(o.get("status"))) return false;
        long renter = ((Number) o.get("renterId")).longValue();
        long owner = ((Number) o.get("ownerId")).longValue();
        var deposit = (BigDecimal) o.get("depositAmount");
        wallet.lockUsers(owner, renter);
        // 只按实际冻结额解冻：历史数据里存在「已同意、押金却没冻上」的订单，
        // 按订单金额硬退会让 frozen_balance 变负数而被钱包拦下。
        var refund = deposit.min(frozenOf(renter));
        if (refund.compareTo(deposit) < 0) {
            log.warn("[order-timeout] 订单 {} 应解冻 {}，实际冻结仅 {}，按实际冻结额处理", id, deposit, refund);
        }
        if (refund.signum() > 0) {
            wallet.change(renter, refund, refund.negate(), "DEPOSIT_REFUND", id, "超时未支付自动取消，押金解冻");
        }
        db.update("update orders set status='CANCELLED', cancel_reason=?, cancelled_at=current_timestamp where id=?",
                "超过 2 小时未支付，系统自动取消", id);
        notify.push(renter, "ORDER_CANCELLED", "超时未支付，订单已取消",
                "下单后超过 2 小时未支付租金，订单已自动取消，押金已解冻退回", "ORDER", id);
        notify.push(owner, "ORDER_CANCELLED", "订单已自动取消", "对方超时未支付租金，该物品已恢复可租状态", "ORDER", id);
        syncAfterTransition(id, "CANCELLED", owner, renter);
        return true;
    }

    /** 待送达且已过约定起租日 → 平台发送逾期交货警告（每日一次），并记录预计退费 */
    public int warnOverdueDelivery() {
        return each(db.rows("select id from orders where status='PAID' and start_date < current_date "
                        + "and (delivery_warned_at is null or date(delivery_warned_at) < current_date) limit 200"),
                self::warnOverdueDeliveryOne);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean warnOverdueDeliveryOne(long id) {
        var o = lockOrder(id);
        if (o == null || !"PAID".equals(o.get("status"))) return false;
        OrderOverduePolicy.DeliveryDelay delay = OrderOverduePolicy.calculateDeliveryDelay(o, LocalDate.now());
        if (delay.overdueDays() <= 0) return false;
        long renter = ((Number) o.get("renterId")).longValue();
        long owner = ((Number) o.get("ownerId")).longValue();
        boolean firstWarning = o.get("deliveryWarnedAt") == null;
        if (firstWarning) {
            int delta = credit.overdueDelta(delay.overdueDays() * 24L);
            credit.change(owner, delta, "出租方逾期交货（" + delay.overdueDays() + " 天未送达）", "ORDER", id);
        }
        db.update("update orders set delivery_overdue_days=?, delivery_overdue_refund=?, delivery_warned_at=current_timestamp where id=?",
                delay.overdueDays(), delay.refundAmount(), id);

        String title = itemTitleOf(o.get("itemId"));
        notify.push(owner, "ORDER_DELIVERY_OVERDUE", "平台逾期交货警告",
                "「" + title + "」已超过约定起租日（" + o.get("startDate") + "）" + delay.overdueDays()
                        + " 天仍未送达，请尽快交付并点击「已送达」；系统将自动顺延租用人起租日，并在归还后退还逾期费用 ¥"
                        + delay.refundAmount().toPlainString(),
                "ORDER", id);
        notify.push(renter, "ORDER_DELIVERY_OVERDUE", "出租方逾期交货提醒",
                "「" + title + "」出租方已逾期 " + delay.overdueDays()
                        + " 天未送达，平台已发出警告；送达后您的起租日将自动顺延，归还后将自动退还 ¥"
                        + delay.refundAmount().toPlainString() + " 至钱包",
                "ORDER", id);

        var conv = chat.openOrCreate(renter, owner, ((Number) o.get("itemId")).longValue(), "afterSale");
        String shortNo = shortNo(String.valueOf(o.get("orderNo")));
        chat.appendForRecipient(String.valueOf(conv.get("id")), null, owner, MessageType.SYSTEM,
                "【平台逾期交货警告】租借单 " + shortNo + " 已逾期 " + delay.overdueDays()
                        + " 天未送达，请出租方尽快交付并点击「已送达」（预计退还租用人 ¥" + delay.refundAmount().toPlainString() + "）",
                null, null, 1);
        syncAfterTransition(id, "PAID", owner, renter);
        return true;
    }

    /** 待验收超 48 小时 → 自动确认完成，结算租金、逾期退费/追加费用并退押金 */
    public int confirmOverdueAcceptance() {
        return each(db.rows("select id from orders where status='RETURNING' and returned_at is not null and returned_at < ? limit 200",
                LocalDateTime.now().minusHours(ACCEPT_HOURS)), self::confirmAcceptanceOne);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean confirmAcceptanceOne(long id) {
        var o = lockOrder(id);
        if (o == null || !"RETURNING".equals(o.get("status"))) return false;
        long renter = ((Number) o.get("renterId")).longValue();
        long owner = ((Number) o.get("ownerId")).longValue();
        wallet.lockUsers(owner, renter);
        OrderOverduePolicy.Settlement s = settleWithOverdue(renter, owner, id, o, "超时自动验收，押金退回");
        db.update("update orders set status='FINISHED', finished_at=current_timestamp, finish_remark=? where id=?",
                "超过 48 小时未验收，系统自动确认完成", id);
        boolean autoOffShelf = db.update(
                "update item set status='OFF_SHELF' where id=? and status='ON_SHELF' and rental_mode='ONE_TIME'",
                o.get("itemId")) > 0;
        notify.push(owner, "ORDER_FINISHED", "超时未验收，订单自动完成",
                "超过 48 小时未验收，系统已自动确认完成"
                        + (s.returnOverdueFee().signum() > 0 ? "并自动追加逾期费用 ¥" + s.returnOverdueFee().toPlainString() : "")
                        + (autoOffShelf ? "，该物品为一次租赁，已自动下架" : ""),
                "ORDER", id);
        notify.push(renter, "ORDER_FINISHED", "订单已完成",
                (s.deliveryRefund().signum() > 0 ? "出租方逾期交货退费 ¥" + s.deliveryRefund().toPlainString() + " 与" : "")
                        + "押金已结算退回，可以给对方评价了",
                "ORDER", id);
        syncAfterTransition(id, "FINISHED", owner, renter);
        if (autoOffShelf) {
            long itemId = ((Number) o.get("itemId")).longValue();
            Runnable send = () -> push.publishToUsers("item_audit",
                    Map.of("itemId", itemId, "ownerId", owner, "status", "OFF_SHELF", "message", "一次租赁已完成，物品已自动下架"),
                    owner);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { send.run(); }
                });
            } else {
                send.run();
            }
        }
        return true;
    }

    /** 租赁中或已逾期且已过应归还日 → 转已逾期并由平台发送警告、按逾期天数更新追加费用 */
    public int markOverdue() {
        return each(db.rows("select id from orders where (status='RENTING' and greatest(end_date, coalesce(actual_start_date, end_date)) < current_date) "
                        + "or (status='OVERDUE' and (return_warned_at is null or date(return_warned_at) < current_date)) limit 200"),
                self::markOverdueOne);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean markOverdueOne(long id) {
        var o = lockOrder(id);
        if (o == null || (!"RENTING".equals(o.get("status")) && !"OVERDUE".equals(o.get("status")))) return false;
        OrderOverduePolicy.ReturnOverdue ro = OrderOverduePolicy.calculateReturnOverdue(o, LocalDate.now());
        if (ro.overdueDays() <= 0) return false;
        long renter = ((Number) o.get("renterId")).longValue();
        long owner = ((Number) o.get("ownerId")).longValue();
        boolean firstOverdue = "RENTING".equals(o.get("status"));
        if (firstOverdue) {
            int delta = credit.overdueDelta(ro.overdueDays() * 24L);
            credit.change(renter, delta, "订单逾期未归还（" + ro.overdueDays() + " 天）", "ORDER", id);
            db.update("update orders set status='OVERDUE', overdue_at=current_timestamp, return_overdue_days=?, return_overdue_fee=?, return_warned_at=current_timestamp where id=?",
                    ro.overdueDays(), ro.overdueFee(), id);
        } else {
            db.update("update orders set return_overdue_days=?, return_overdue_fee=?, return_warned_at=current_timestamp where id=?",
                    ro.overdueDays(), ro.overdueFee(), id);
        }
        String title = itemTitleOf(o.get("itemId"));
        notify.push(renter, "ORDER_OVERDUE", "平台逾期归还警告",
                "「" + title + "」已超过约定归还日（" + ro.dueDate() + "）" + ro.overdueDays()
                        + " 天，请尽快归还并点击「已归还」！当前预计追加逾期费用 ¥" + ro.overdueFee().toPlainString() + "，出租方确认物品完好后将自动扣收",
                "ORDER", id);
        notify.push(owner, "ORDER_OVERDUE", "对方逾期未归还警告",
                "「" + title + "」租用人已逾期 " + ro.overdueDays()
                        + " 天未归还，平台已发出警告；确认物品完好后将自动追加逾期费用 ¥" + ro.overdueFee().toPlainString(),
                "ORDER", id);
        var conv = chat.openOrCreate(renter, owner, ((Number) o.get("itemId")).longValue(), "afterSale");
        String shortNo = shortNo(String.valueOf(o.get("orderNo")));
        chat.appendForRecipient(String.valueOf(conv.get("id")), null, renter, MessageType.SYSTEM,
                "【平台逾期归还警告】租借单 " + shortNo + " 已逾期 " + ro.overdueDays()
                        + " 天未归还，当前累计逾期费用 ¥" + ro.overdueFee().toPlainString() + "，请尽快归还并点击「已归还」",
                null, null, 1);
        syncAfterTransition(id, "OVERDUE", owner, renter);
        return true;
    }

    /** 超时流转后同步会话订单状态并定向推送 SSE */
    private void syncAfterTransition(long orderId, String status, long ownerId, long renterId) {
        chat.syncOrderStatus(orderId, status);
        Runnable send = () -> push.publishToUsers("order",
                Map.of("orderId", orderId, "status", status, "ownerId", ownerId, "renterId", renterId),
                ownerId, renterId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    /** 扫描结果逐单处理：单条失败只回滚这一单，不影响整批 */
    private int each(List<Map<String, Object>> rows, LongPredicate handler) {
        int n = 0;
        for (var row : rows) {
            long id = ((Number) row.get("id")).longValue();
            try {
                if (handler.test(id)) n++;
            } catch (RuntimeException e) {
                log.warn("[order-timeout] 订单 {} 处理失败，已跳过该单：{}", id, e.getMessage());
            }
        }
        return n;
    }

    /** 结算租金、出租方逾期交货退费、租用人逾期归还追加费用 + 退剩余押金 */
    OrderOverduePolicy.Settlement settleWithOverdue(long renter, long owner, long orderId, Map<String, Object> o, String remark) {
        OrderOverduePolicy.Settlement s = OrderOverduePolicy.calculateSettlement(o);
        if (s.deliveryRefund().signum() > 0) {
            wallet.change(renter, s.deliveryRefund(), BigDecimal.ZERO, "RENT_REFUND", orderId,
                    "出租方逾期交货 " + s.deliveryOverdueDays() + " 天，自动退还对应租金");
        }
        if (s.ownerBaseRent().signum() > 0) {
            wallet.change(owner, s.ownerBaseRent(), BigDecimal.ZERO, "RENT_INCOME", orderId, "租金结算");
        }
        BigDecimal fee = s.returnOverdueFee();
        if (fee.signum() > 0) {
            BigDecimal available = availableOf(renter);
            BigDecimal fromBalance = fee.min(available);
            if (fromBalance.signum() > 0) {
                wallet.change(renter, fromBalance.negate(), BigDecimal.ZERO, "OVERDUE_FEE", orderId,
                        "逾期归还追加费用（逾期 " + s.returnOverdueDays() + " 天）");
                wallet.change(owner, fromBalance, BigDecimal.ZERO, "OVERDUE_INCOME", orderId,
                        "逾期归还追加租金收入（逾期 " + s.returnOverdueDays() + " 天）");
            }
            BigDecimal shortfall = fee.subtract(fromBalance);
            if (shortfall.signum() > 0) {
                BigDecimal fromDeposit = shortfall.min(frozenOf(renter).min(remaining(o)));
                if (fromDeposit.signum() > 0) {
                    wallet.change(renter, BigDecimal.ZERO, fromDeposit.negate(), "DEPOSIT_DEDUCT", orderId,
                            "余额不足，押金抵扣逾期归还费用（逾期 " + s.returnOverdueDays() + " 天）");
                    wallet.change(owner, fromDeposit, BigDecimal.ZERO, "OVERDUE_INCOME", orderId,
                            "押金抵扣逾期归还费用（逾期 " + s.returnOverdueDays() + " 天）");
                }
            }
        }
        var should = remaining(o);
        var refund = should.min(frozenOf(renter));
        if (refund.compareTo(should) < 0) {
            log.warn("[order-timeout] 订单 {} 应退 {}，实际冻结仅 {}，按实际冻结额退款", orderId, should, refund);
        }
        if (refund.signum() > 0) {
            wallet.change(renter, refund, refund.negate(), "DEPOSIT_REFUND", orderId, remark);
        }
        return s;
    }

    private BigDecimal availableOf(long userId) {
        var row = db.one("select balance from user where id=?", userId);
        if (row == null || row.get("balance") == null) return BigDecimal.ZERO;
        return new BigDecimal(String.valueOf(row.get("balance")));
    }

    private String itemTitleOf(Object itemId) {
        var row = db.one("select title from item where id=?", itemId);
        return row != null && row.get("title") != null ? String.valueOf(row.get("title")) : "租赁物品";
    }

    private static String shortNo(String orderNo) {
        if (orderNo == null) return "";
        return orderNo.length() > 14 ? orderNo.substring(0, 6) + "…" + orderNo.substring(orderNo.length() - 6) : orderNo;
    }

    /** 当前实际冻结金额，用于兜住历史数据里未足额冻结的押金 */
    private BigDecimal frozenOf(long userId) {
        var row = db.one("select frozen_balance from user where id=?", userId);
        if (row == null || row.get("frozenBalance") == null) return BigDecimal.ZERO;
        return new BigDecimal(String.valueOf(row.get("frozenBalance")));
    }

    BigDecimal remaining(Map<String, Object> o) {
        var deducted = db.one(
            "select coalesce(sum(amount),0) amount from wallet_transaction where order_id=? and user_id=? and type='DEPOSIT_DEDUCT'",
            o.get("id"), o.get("renterId"));
        var sum = deducted == null ? BigDecimal.ZERO : (BigDecimal) deducted.get("amount");
        return ((BigDecimal) o.get("depositAmount")).add(sum);
    }

    private Map<String, Object> lockOrder(long id) {
        var o = db.one("select * from orders where id=?", id);
        if (o == null) return null;
        db.one("select id from item where id=? for update", o.get("itemId"));
        return db.one("select * from orders where id=? for update", id);
    }
}
