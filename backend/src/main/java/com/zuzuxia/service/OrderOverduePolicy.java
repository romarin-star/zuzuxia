package com.zuzuxia.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * 订单双向逾期计算策略（纯计算，无副作用，供 OrderService 与 OrderTimeoutService 共用）：
 * <ul>
 *   <li>出租人逾期交货：实际送达日晚于约定起租日（start_date）时，延后租用人起租日至实际送达日，
 *       并按逾期天数 × 日租金自动计算应退租用人的费用（上限为已付租金）；</li>
 *   <li>租用人逾期归还：归还日晚于约定归还日（end_date，若起租日顺延超过 end_date 则以实际起租日为准）时，
 *       按逾期天数 × 日租金自动计算需追加的逾期费用。</li>
 * </ul>
 */
public final class OrderOverduePolicy {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private OrderOverduePolicy() {
    }

    public record DeliveryDelay(LocalDate actualStartDate, int overdueDays, BigDecimal refundAmount) {
    }

    public record ReturnOverdue(LocalDate dueDate, int overdueDays, BigDecimal overdueFee) {
    }

    public record Settlement(int deliveryOverdueDays, BigDecimal deliveryRefund,
                             BigDecimal ownerBaseRent, int returnOverdueDays, BigDecimal returnOverdueFee) {
    }

    /** 计算出租人逾期交货天数、顺延后的实际起租日及应退租用人费用 */
    public static DeliveryDelay calculateDeliveryDelay(Map<String, Object> order, LocalDate deliveredDate) {
        LocalDate startDate = parseDate(order.get("startDate"));
        LocalDate ref = deliveredDate == null ? LocalDate.now() : deliveredDate;
        if (startDate == null || !ref.isAfter(startDate)) {
            return new DeliveryDelay(startDate != null ? startDate : ref, 0, ZERO);
        }
        int lateDays = (int) ChronoUnit.DAYS.between(startDate, ref);
        BigDecimal dailyPrice = toMoney(order.get("dailyPrice"));
        BigDecimal rentAmount = toMoney(order.get("rentAmount"));
        BigDecimal refund = dailyPrice.multiply(BigDecimal.valueOf(lateDays))
                .setScale(2, RoundingMode.HALF_UP)
                .min(rentAmount)
                .max(ZERO);
        return new DeliveryDelay(ref, lateDays, refund);
    }

    /** 订单生效的应归还日期（若出租方严重逾期导致实际起租日晚于原归还日，则不早于实际起租日） */
    public static LocalDate effectiveDueDate(Map<String, Object> order) {
        LocalDate endDate = parseDate(order.get("endDate"));
        LocalDate actualStart = parseDate(order.get("actualStartDate"));
        if (endDate == null) return actualStart;
        if (actualStart != null && actualStart.isAfter(endDate)) return actualStart;
        return endDate;
    }

    /** 计算租用人逾期归还天数及应追加的逾期费用 */
    public static ReturnOverdue calculateReturnOverdue(Map<String, Object> order, LocalDate returnDate) {
        LocalDate dueDate = effectiveDueDate(order);
        LocalDate ref = returnDate == null ? LocalDate.now() : returnDate;
        if (dueDate == null || !ref.isAfter(dueDate)) {
            return new ReturnOverdue(dueDate, 0, ZERO);
        }
        int overdueDays = (int) ChronoUnit.DAYS.between(dueDate, ref);
        BigDecimal dailyPrice = toMoney(order.get("dailyPrice"));
        BigDecimal fee = dailyPrice.multiply(BigDecimal.valueOf(overdueDays))
                .setScale(2, RoundingMode.HALF_UP)
                .max(ZERO);
        return new ReturnOverdue(dueDate, overdueDays, fee);
    }

    /** 汇总验收结算所需的退费与追加费用 */
    public static Settlement calculateSettlement(Map<String, Object> order) {
        BigDecimal rentAmount = toMoney(order.get("rentAmount"));
        int deliveryDays = toInt(order.get("deliveryOverdueDays"));
        BigDecimal deliveryRefund = toMoney(order.get("deliveryOverdueRefund")).min(rentAmount).max(ZERO);
        BigDecimal ownerBaseRent = rentAmount.subtract(deliveryRefund).max(ZERO);

        int returnDays = toInt(order.get("returnOverdueDays"));
        BigDecimal returnFee = toMoney(order.get("returnOverdueFee")).max(ZERO);
        return new Settlement(deliveryDays, deliveryRefund, ownerBaseRent, returnDays, returnFee);
    }

    public static LocalDate parseDate(Object raw) {
        if (raw == null) return null;
        if (raw instanceof LocalDate d) return d;
        if (raw instanceof LocalDateTime dt) return dt.toLocalDate();
        String s = String.valueOf(raw).trim();
        if (s.length() < 10) return null;
        try {
            return LocalDate.parse(s.substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }

    public static BigDecimal toMoney(Object raw) {
        if (raw == null) return ZERO;
        try {
            return new BigDecimal(String.valueOf(raw)).setScale(2, RoundingMode.HALF_UP);
        } catch (Exception e) {
            return ZERO;
        }
    }

    private static int toInt(Object raw) {
        if (raw == null) return 0;
        if (raw instanceof Number n) return Math.max(0, n.intValue());
        try {
            return Math.max(0, Integer.parseInt(String.valueOf(raw).trim()));
        } catch (Exception e) {
            return 0;
        }
    }
}
