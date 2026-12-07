package com.zuzuxia.chat.service;

import com.zuzuxia.chat.domain.MessageType;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 租借单在会话内的自动消息。
 *
 * <p>触发时机严格跟随订单状态机：
 * <pre>
 *   租用人下单（直接生成 RESERVED）   ：建/复用用户级会话，发出待支付租借单卡片与支付提醒
 *   租用人完成支付（RESERVED → PAID）：发出「电子租赁合同」卡片 + 交付提醒
 * </pre>
 */
@Service
public class ContractService {

    private static final Logger log = LoggerFactory.getLogger(ContractService.class);

    private static final List<Map<String, String>> PENALTY = List.of(
            Map.of("label", "提前归还", "text", "租期内提前归还物品，经出租方验收完好后原额退还押金，剩余租期对应的已付租金不予退还。"),
            Map.of("label", "逾期交货", "text", "出租方超过约定起租日仍未送达将收到平台警告，租用人起租日自动顺延，归还验收后按逾期天数退还对应租金。"),
            Map.of("label", "逾期归还", "text", "租用人超过约定归还日将收到平台警告，并按逾期天数 × 日租金在出租方确认物品完好后自动追加费用。"),
            Map.of("label", "人为损坏", "text", "按平台定损清单赔付，最高不超过物品市场价；正常使用磨损不扣费。"),
            Map.of("label", "物品丢失", "text", "按物品市场价赔付，已付押金不予退还。")
    );

    private final ChatService chat;
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1, r -> {
        Thread t = new Thread(r, "chat-contract");
        t.setDaemon(true);
        return t;
    });

    public ContractService(ChatService chat) {
        this.chat = chat;
    }

    /**
     * 租用人下单（免审批直接进入待支付）：用户级会话绑定该租借单，并发出「待支付」租借单卡片与支付提醒。
     */
    public void onOrderCreated(Map<String, Object> order, Map<String, Object> item) {
        try {
            Session session = attach(order, "待支付", "pending");
            String orderNo = session.orderNo;

            Map<String, Object> card = new LinkedHashMap<>();
            card.put("orderDbId", order.get("id"));
            card.put("orderId", orderNo);
            card.put("ownerId", session.ownerId);
            card.put("renterId", session.renterId);
            card.put("status", "待支付");
            card.put("orderStatusCode", "RESERVED");
            card.put("items", List.of(Map.of("title", item.get("title"), "qty", 1)));
            card.put("itemId", item.get("id"));
            card.put("itemCover", item.get("itemCover"));
            card.put("categoryId", item.get("categoryId"));
            card.put("categoryName", item.get("categoryName"));
            card.put("amount", order.get("rentAmount"));
            card.put("deposit", order.get("depositAmount"));
            card.put("rentPeriod", session.period + " · " + order.get("days") + " 天");
            card.put("actions", List.of(
                    Map.of("key", "pay", "label", "去支付"),
                    Map.of("key", "detail", "label", "查看租借单")
            ));

            chat.appendForRecipient(session.conversationId, null, session.ownerId, MessageType.SYSTEM,
                    "租借单 " + shortNo(orderNo) + " 已生成，押金已冻结，待租用人完成租金支付", null, null, 1);

            afterCommit(() -> {
                schedule(350, () -> chat.appendForRecipient(session.conversationId, session.ownerId, session.renterId, MessageType.ORDER,
                        null, card, null, 1));

                schedule(800, () -> chat.appendForRecipient(session.conversationId, session.ownerId, session.renterId, MessageType.TEXT,
                        "押金已冻结，请在 2 小时内完成租金支付，支付后电子租赁合同将立即生效；超时未支付订单会自动取消并解冻押金。",
                        null, null, 1));
            });
        } catch (Exception e) {
            log.warn("生成下单后的会话消息失败 orderNo={} : {}", order.get("orderNo"), e.getMessage());
        }
    }

    /**
     * 租用人完成支付：合同正式生效，发出电子租赁合同卡片与交付提醒。
     */
    public void onOrderPaid(Map<String, Object> order, Map<String, Object> item) {
        try {
            Session session = attach(order, "待送达", "success");
            String orderNo = session.orderNo;
            String deliveryTip = "电子租赁合同已正式生效，请按订单信息栏中的出租方默认地址及时交接；出租方交付后请点击「已送达」开始租期。若发生逾期交货或逾期归还，平台将发出警告并自动计算对应退费或追加费用。";

            Map<String, Object> contract = new LinkedHashMap<>();
            contract.put("orderDbId", order.get("id"));
            contract.put("contractId", orderNo);
            contract.put("title", "电子租赁合同");
            contract.put("status", "待送达");
            contract.put("orderStatusCode", "PAID");
            contract.put("itemId", item.get("id"));
            contract.put("itemTitle", item.get("title"));
            contract.put("itemCover", item.get("itemCover"));
            contract.put("categoryId", item.get("categoryId"));
            contract.put("categoryName", item.get("categoryName"));
            contract.put("startDate", md(order.get("startDate")));
            contract.put("endDate", md(order.get("endDate")));
            contract.put("days", order.get("days"));
            contract.put("deposit", order.get("depositAmount"));
            contract.put("rentAmount", order.get("rentAmount"));
            contract.put("penalty", PENALTY);

            chat.appendForRecipient(session.conversationId, null, session.ownerId, MessageType.SYSTEM,
                    "租借单 " + shortNo(orderNo) + " 已支付，电子租赁合同正式生效，请出租方及时交付", null, null, 1);

            afterCommit(() -> {
                schedule(350, () -> chat.appendForRecipient(session.conversationId, session.ownerId, session.renterId, MessageType.CONTRACT,
                        null, contract, null, 1));

                schedule(800, () -> chat.appendForRecipient(session.conversationId, session.ownerId, session.renterId, MessageType.TEXT,
                        deliveryTip, null, null, 1));
            });
        } catch (Exception e) {
            log.warn("生成支付成功后的合同消息失败 orderNo={} : {}", order.get("orderNo"), e.getMessage());
        }
    }

    /* ---------------------------- 会话绑定 ---------------------------- */

    private Session attach(Map<String, Object> order, String bizStatus, String bizType) {
        long renterId = ((Number) order.get("renterId")).longValue();
        long ownerId = ((Number) order.get("ownerId")).longValue();
        long itemId = ((Number) order.get("itemId")).longValue();
        String orderNo = String.valueOf(order.get("orderNo"));

        Map<String, Object> conversation = chat.openOrCreate(renterId, ownerId, itemId, "afterSale");
        String conversationId = String.valueOf(conversation.get("id"));
        chat.bindOrder(conversationId, ((Number) order.get("id")).longValue(), itemId, bizStatus, bizType);

        String period = md(order.get("startDate")) + " - " + md(order.get("endDate"));
        return new Session(conversationId, ownerId, renterId, orderNo, period);
    }

    private record Session(String conversationId, long ownerId, long renterId, String orderNo, String period) {
    }

    /* ---------------------------- 调度 ---------------------------- */

    private void schedule(long delayMillis, Runnable task) {
        scheduler.schedule(() -> {
            try {
                task.run();
            } catch (Exception e) {
                log.warn("发送合同自动消息失败: {}", e.getMessage());
            }
        }, delayMillis, TimeUnit.MILLISECONDS);
    }

    private void afterCommit(Runnable task) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            task.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                task.run();
            }
        });
    }

    private String md(Object date) {
        String s = String.valueOf(date);
        return s.length() >= 10 ? s.substring(5, 7) + "/" + s.substring(8, 10) : s;
    }

    private String shortNo(String orderNo) {
        if (orderNo == null) return "";
        return orderNo.length() > 14 ? orderNo.substring(0, 6) + "…" + orderNo.substring(orderNo.length() - 6) : orderNo;
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
    }
}
