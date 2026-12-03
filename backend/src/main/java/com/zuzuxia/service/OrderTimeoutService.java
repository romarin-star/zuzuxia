package com.zuzuxia.service;

import com.zuzuxia.mapper.Database;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 订单超时与过期处理（规格要求：待审批 72h 自动拒绝、已同意 2h 未支付自动取消、
 * 待验收 48h 自动确认、租赁中届满转已逾期）。
 *
 * 每条规则单独事务，一条失败不影响其他订单；单轮最多处理 200 单，避免长时间持锁。
 */
@Service
public class OrderTimeoutService {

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

    public OrderTimeoutService(Database db, WalletService wallet, CreditService credit, NotificationService notify) {
        this.db = db;
        this.wallet = wallet;
        this.credit = credit;
        this.notify = notify;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    public void sweep() {
        try {
            runAll();
        } catch (RuntimeException e) {
            System.err.println("[order-timeout] 本轮扫描失败：" + e.getMessage());
        }
    }

    /** 待审批超时 → 已拒绝 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int expirePending() {
        var deadline = LocalDateTime.now().minusHours(PENDING_HOURS);
        var rows = db.rows(
            "select id from orders where status='PENDING' and created_at < ? limit 200", deadline);
        int n = 0;
        for (var row : rows) {
            long id = ((Number) row.get("id")).longValue();
            var o = lockOrder(id);
            if (o == null || !"PENDING".equals(o.get("status"))) continue;
            db.update("update orders set status='REJECTED', reject_reason=?, cancelled_at=current_timestamp where id=?",
                "超过 72 小时未处理，系统自动拒绝", id);
            notify.push(((Number) o.get("renterId")).longValue(), "ORDER_REJECTED", "申请超时自动拒绝",
                "出租人超过 72 小时未处理，申请已自动关闭", "ORDER", id);
            n++;
        }
        return n;
    }

    /** 已同意但 2 小时未支付 → 自动取消，解冻押金 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int cancelUnpaid() {
        var deadline = LocalDateTime.now().minusHours(PAY_HOURS);
        var rows = db.rows(
            "select id from orders where status='RESERVED' and confirmed_at is not null and confirmed_at < ? limit 200", deadline);
        int n = 0;
        for (var row : rows) {
            long id = ((Number) row.get("id")).longValue();
            var o = lockOrder(id);
            if (o == null || !"RESERVED".equals(o.get("status"))) continue;
            long renter = ((Number) o.get("renterId")).longValue();
            long owner = ((Number) o.get("ownerId")).longValue();
            var deposit = (BigDecimal) o.get("depositAmount");
            wallet.lockUsers(owner, renter);
            // 只解冻押金：租金要到支付环节才扣，此时尚未发生
            wallet.change(renter, deposit, deposit.negate(), "DEPOSIT_REFUND", id, "超时未支付自动取消，押金解冻");
            db.update("update orders set status='CANCELLED', cancel_reason=?, cancelled_at=current_timestamp where id=?",
                "超过 2 小时未支付，系统自动取消", id);
            notify.push(renter, "ORDER_CANCELLED", "超时未支付，订单已取消",
                "超过 2 小时未支付押金，订单已自动取消，押金已解冻", "ORDER", id);
            notify.push(owner, "ORDER_CANCELLED", "订单已自动取消", "对方超时未支付，该时段已释放", "ORDER", id);
            n++;
        }
        return n;
    }

    /** 待验收超 48 小时 → 自动确认完成，结算租金并退押金 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int confirmOverdueAcceptance() {
        var deadline = LocalDateTime.now().minusHours(ACCEPT_HOURS);
        var rows = db.rows(
            "select id from orders where status='RETURNING' and returned_at is not null and returned_at < ? limit 200", deadline);
        int n = 0;
        for (var row : rows) {
            long id = ((Number) row.get("id")).longValue();
            var o = lockOrder(id);
            if (o == null || !"RETURNING".equals(o.get("status"))) continue;
            long renter = ((Number) o.get("renterId")).longValue();
            long owner = ((Number) o.get("ownerId")).longValue();
            var rent = (BigDecimal) o.get("rentAmount");
            wallet.lockUsers(owner, renter);
            settle(renter, owner, id, o, rent, "超时自动验收，押金退回");
            db.update("update orders set status='FINISHED', finished_at=current_timestamp, finish_remark=? where id=?",
                "超过 48 小时未验收，系统自动确认完成", id);
            notify.push(owner, "ORDER_FINISHED", "超时未验收，订单自动完成", "超过 48 小时未验收，系统已自动确认完成", "ORDER", id);
            notify.push(renter, "ORDER_FINISHED", "订单已完成", "押金已退回，可以给对方评价了", "ORDER", id);
            n++;
        }
        return n;
    }

    /** 租赁中且已过归还日 → 已逾期，按逾期时长扣信用分并通知双方 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int markOverdue() {
        var rows = db.rows("select id from orders where status='RENTING' and end_date < current_date limit 200");
        int n = 0;
        for (var row : rows) {
            long id = ((Number) row.get("id")).longValue();
            var o = lockOrder(id);
            if (o == null || !"RENTING".equals(o.get("status"))) continue;
            long renter = ((Number) o.get("renterId")).longValue();
            long owner = ((Number) o.get("ownerId")).longValue();
            db.update("update orders set status='OVERDUE', overdue_at=current_timestamp where id=?", id);
            long days = java.time.temporal.ChronoUnit.DAYS.between(
                ((java.sql.Date) o.get("endDate")).toLocalDate(), java.time.LocalDate.now());
            long hours = Math.max(1, days) * 24;
            int delta = credit.overdueDelta(hours);
            credit.change(renter, delta, "订单逾期未归还（约 " + hours + " 小时）", "ORDER", id);
            notify.push(renter, "ORDER_OVERDUE", "订单已逾期", "请尽快归还，逾期将影响信用分（本次 " + delta + " 分）", "ORDER", id);
            notify.push(owner, "ORDER_OVERDUE", "对方逾期未归还", "该订单已转为逾期，可联系对方或申请管理员介入", "ORDER", id);
            n++;
        }
        return n;
    }

    /** 结算租金 + 退剩余押金（供本类与 OrderService 复用） */
    void settle(long renter, long owner, long orderId, Map<String, Object> o, BigDecimal rent, String remark) {
        var refund = remaining(o);
        wallet.change(renter, refund, refund.negate(), "DEPOSIT_REFUND", orderId, remark);
        wallet.change(owner, rent, BigDecimal.ZERO, "RENT_INCOME", orderId, "租金结算");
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

    /** 手动触发全部规则，返回各规则处理条数 */
    public Map<String, Integer> runAll() {
        return Map.of(
            "rejected", expirePending(),
            "cancelled", cancelUnpaid(),
            "finished", confirmOverdueAcceptance(),
            "overdue", markOverdue()
        );
    }
}
