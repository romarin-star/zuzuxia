package com.zuzuxia;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@AutoConfigureMockMvc
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "RUN_DEMO_INTEGRATION_TESTS", matches = "true")
class CourseDemoTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired com.zuzuxia.mapper.Database db;

    private final List<Long> createdUserIds = Collections.synchronizedList(new ArrayList<>());
    private final List<Long> createdItemIds = Collections.synchronizedList(new ArrayList<>());
    private final List<Long> createdOrderIds = Collections.synchronizedList(new ArrayList<>());

    @AfterEach
    void cleanup() {
        try {
            for (Long uid : new ArrayList<>(createdUserIds)) {
                db.update("delete m from chat_message m join chat_conversation c on c.id=m.conversation_id where c.member_id=? or c.peer_id=?", uid, uid);
                db.update("delete from chat_conversation where member_id=? or peer_id=?", uid, uid);
                db.update("delete from chat_follow where member_id=? or peer_id=?", uid, uid);
                db.update("delete from notification where user_id=?", uid);
                db.update("delete from credit_log where user_id=?", uid);
                db.update("delete from wallet_transaction where user_id=?", uid);
                db.update("delete from favorite where user_id=?", uid);
                db.update("delete from user_address where user_id=?", uid);
            }
            for (Long oid : new ArrayList<>(createdOrderIds)) {
                db.update("delete from review where order_id=?", oid);
                db.update("delete from orders where id=?", oid);
            }
            for (Long iid : new ArrayList<>(createdItemIds)) {
                db.update("delete from item_available_period where item_id=?", iid);
                db.update("delete from item_image where item_id=?", iid);
                db.update("delete from item where id=?", iid);
            }
            for (Long uid : new ArrayList<>(createdUserIds)) {
                db.update("delete from user where id=?", uid);
            }
        } finally {
            createdOrderIds.clear();
            createdItemIds.clear();
            createdUserIds.clear();
        }
    }

    JsonNode response(String method, String path, String token, Object data) throws Exception {
        var req = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method), path).contentType("application/json");
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (data != null) req.content(json.writeValueAsString(data));
        return json.readTree(mvc.perform(req).andReturn().getResponse().getContentAsString());
    }

    String admin() throws Exception {
        return call("POST", "/api/auth/login", null, Map.of("username", "admin", "password", "admin123"), 200).path("token").asText();
    }

    long testItem(String owner) throws Exception {
        String start = LocalDate.now().toString();
        String end = LocalDate.now().plusDays(60).toString();
        long id = call("POST", "/api/items", owner, Map.of(
                "title", "测试租赁设备",
                "categoryId", 1,
                "dailyPrice", 10,
                "deposit", 100,
                "availablePeriods", List.of(Map.of("startDate", start, "endDate", end))
        ), 200).path("id").asLong();
        createdItemIds.add(id);
        // 若开启物品审核，由管理员审核通过自动上架
        String status = call("GET", "/api/items/" + id, owner, null, 200).path("status").asText();
        if ("PENDING_REVIEW".equals(status)) {
            call("PUT", "/api/admin/item-audits/" + id + "?approved=true", admin(), null, 200);
        }
        return id;
    }

    Map<String, Object> rental(long id) {
        return Map.of(
                "itemId", id,
                "startDate", LocalDate.now().plusDays(1).toString(),
                "endDate", LocalDate.now().plusDays(2).toString()
        );
    }

    JsonNode call(String method, String path, String token, Object data, int expected) throws Exception {
        var req = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method), path).contentType("application/json");
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (data != null) req.content(json.writeValueAsString(data));
        var res = mvc.perform(req).andReturn().getResponse();
        assertEquals(200, res.getStatus(), res.getContentAsString());
        var node = json.readTree(res.getContentAsString());
        assertEquals(expected, node.path("code").asInt(), node.toString());
        return node.path("data");
    }

    String register(String name) throws Exception {
        String phone = "138" + String.format("%08d", Math.abs((name + System.nanoTime()).hashCode()) % 100_000_000);
        long uid = call("POST", "/api/auth/register", null, Map.of("username", name, "password", "123456", "nickname", name, "phone", phone), 200).path("id").asLong();
        createdUserIds.add(uid);
        return call("POST", "/api/auth/login", null, Map.of("username", name, "password", "123456"), 200).path("token").asText();
    }

    String verifiedUser(String name) throws Exception {
        String token = register(name);
        long uid = call("GET", "/api/auth/me", token, null, 200).path("id").asLong();
        call("POST", "/api/user/realname", token, Map.of("realName", "测试用户", "idCard", "513401199901011234"), 200);
        call("PUT", "/api/admin/realnames/" + uid + "?approved=true", admin(), null, 200);
        return token;
    }

    @Test
    void registrationAndPermissions() throws Exception {
        String name = "u" + System.nanoTime();
        String t = register(name);
        assertFalse(call("GET", "/api/auth/me", t, null, 200).has("password"));
        call("POST", "/api/auth/register", null, Map.of("username", name, "password", "123456"), 1001);
        call("GET", "/api/admin/stats", t, null, 403);
        call("POST", "/api/items", null, Map.of(), 401);
        call("GET", "/api/items/mine", null, null, 401);
        call("GET", "/api/items", null, null, 200);
    }

    @Test
    void itemContractAndPartialEdit() throws Exception {
        String owner = verifiedUser("p" + System.nanoTime());
        String start = LocalDate.now().toString();
        String end = LocalDate.now().plusDays(60).toString();
        var item = call("POST", "/api/items", owner, Map.of(
                "title", "便携投影仪",
                "categoryId", 2,
                "dailyPrice", 12,
                "images", List.of("/uploads/demo.png"),
                "availablePeriods", List.of(Map.of("startDate", start, "endDate", end))
        ), 200);
        long id = item.path("id").asLong();
        createdItemIds.add(id);
        var detail = call("GET", "/api/items/" + id, owner, null, 200);
        assertEquals(1, detail.path("availablePeriods").size());
        assertEquals("/uploads/demo.png", detail.path("images").get(0).asText());
        assertTrue(detail.has("occupiedPeriods"));
        call("PUT", "/api/items/" + id, owner, Map.of("title", "修改后的投影仪"), 200);
        assertEquals("修改后的投影仪", call("GET", "/api/items/" + id, owner, null, 200).path("title").asText());
    }

    @Test
    void refundsAndDepositDeductionAreAtomic() throws Exception {
        String n = "m" + System.nanoTime(), owner = verifiedUser(n + "o"), renter = verifiedUser(n + "r");
        long item = testItem(owner);
        call("POST", "/api/wallet/recharge?amount=1000", renter, null, 200);

        // 下单即 RESERVED 冻结押金，取消后押金全额解冻
        long cancelled = call("POST", "/api/orders", renter, rental(item), 200).path("id").asLong();
        createdOrderIds.add(cancelled);
        assertEquals(900, call("GET", "/api/wallet", renter, null, 200).path("balance").asDouble());
        call("PUT", "/api/orders/" + cancelled + "/cancel", renter, null, 200);
        assertEquals(1000, call("GET", "/api/wallet", renter, null, 200).path("balance").asDouble());
        assertEquals(0, call("GET", "/api/wallet", renter, null, 200).path("frozenBalance").asDouble());

        // 下单 → 支付 → 送达 → 管理员押金扣赔 → 归还 → 验收
        long oid = call("POST", "/api/orders", renter, rental(item), 200).path("id").asLong();
        createdOrderIds.add(oid);
        call("PUT", "/api/orders/" + oid + "/pay", renter, null, 200);
        call("PUT", "/api/orders/" + oid + "/deliver", owner, null, 200);
        String admin = admin();
        call("PUT", "/api/admin/orders/" + oid + "/deduct", admin, Map.of("amount", 30, "remark", "损坏赔付"), 200);
        call("PUT", "/api/admin/orders/" + oid + "/deduct", admin, Map.of("amount", 80, "remark", "不应超额"), 400);
        call("PUT", "/api/orders/" + oid + "/return", renter, null, 200);
        call("PUT", "/api/orders/" + oid + "/finish", owner, null, 200);
        assertEquals(950, call("GET", "/api/wallet", renter, null, 200).path("balance").asDouble());
        assertEquals(50, call("GET", "/api/wallet", owner, null, 200).path("balance").asDouble());
        assertEquals(0, call("GET", "/api/wallet", renter, null, 200).path("frozenBalance").asDouble());
        call("PUT", "/api/orders/" + oid + "/finish", owner, null, 1005);
    }

    @Test
    void competingOrdersCannotDoubleBook() throws Exception {
        String n = "c" + System.nanoTime(), owner = verifiedUser(n + "o"), a = verifiedUser(n + "a"), b = verifiedUser(n + "b");
        long item = testItem(owner);
        call("POST", "/api/wallet/recharge?amount=1000", a, null, 200);
        call("POST", "/api/wallet/recharge?amount=1000", b, null, 200);
        var gate = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> {
                gate.await();
                return response("POST", "/api/orders", a, rental(item));
            });
            var two = pool.submit(() -> {
                gate.await();
                return response("POST", "/api/orders", b, rental(item));
            });
            gate.countDown();
            JsonNode r1 = one.get(), r2 = two.get();
            if (r1.path("code").asInt() == 200) createdOrderIds.add(r1.path("data").path("id").asLong());
            if (r2.path("code").asInt() == 200) createdOrderIds.add(r2.path("data").path("id").asLong());
            var codes = new ArrayList<>(List.of(r1.path("code").asInt(), r2.path("code").asInt()));
            codes.sort(Integer::compareTo);
            assertEquals(List.of(200, 1004), codes);
        }
        assertEquals(1, db.count("select count(*) from orders where item_id=? and status='RESERVED'", item));
    }

    @Test
    void adminBanAndCategoryManagement() throws Exception {
        String token = register("b" + System.nanoTime());
        long uid = call("GET", "/api/auth/me", token, null, 200).path("id").asLong();
        String admin = admin();
        call("PUT", "/api/admin/users/" + uid + "/status?banned=true", admin, null, 200);
        call("GET", "/api/wallet", token, null, 1009);
        call("PUT", "/api/admin/users/" + uid + "/status?banned=false", admin, null, 200);
        call("GET", "/api/wallet", token, null, 200);
        long category = call("POST", "/api/admin/categories", admin, Map.of("name", "测试分类" + System.nanoTime()), 200).path("id").asLong();
        call("PUT", "/api/admin/categories/" + category, admin, Map.of("name", "已修改" + System.nanoTime(), "status", "DISABLED"), 200);
        call("DELETE", "/api/admin/categories/" + category, admin, null, 200);
        call("GET", "/api/admin/stats", admin, null, 200);
    }

    @Test
    void concurrentPeriodCreationDoesNotOverlap() throws Exception {
        String owner = verifiedUser("v" + System.nanoTime());
        long item = call("POST", "/api/items", owner, Map.of("title", "时段测试", "categoryId", 1, "dailyPrice", 1), 200).path("id").asLong();
        createdItemIds.add(item);
        var gate = new java.util.concurrent.CountDownLatch(1);
        var range = Map.of(
                "startDate", LocalDate.now().plusDays(10).toString(),
                "endDate", LocalDate.now().plusDays(12).toString()
        );
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> {
                gate.await();
                return response("POST", "/api/items/" + item + "/available-periods", owner, range).path("code").asInt();
            });
            var b = pool.submit(() -> {
                gate.await();
                return response("POST", "/api/items/" + item + "/available-periods", owner, range).path("code").asInt();
            });
            gate.countDown();
            var codes = new ArrayList<>(List.of(a.get(), b.get()));
            codes.sort(Integer::compareTo);
            assertEquals(List.of(200, 409), codes);
        }
        call("PUT", "/api/admin/items/" + item + "/status?delisted=true", admin(), null, 200);
        call("PUT", "/api/items/" + item + "/shelf?onShelf=true", owner, null, 403);
    }

    @Test
    void completeRentalAndMoneyConservation() throws Exception {
        String n = "x" + System.nanoTime(), owner = verifiedUser(n + "o"), renter = verifiedUser(n + "r");
        long id = testItem(owner);
        var request = rental(id);
        call("POST", "/api/orders", owner, request, 1006);
        call("POST", "/api/orders", renter, request, 1003);
        call("POST", "/api/wallet/recharge?amount=1000", renter, null, 200);
        call("POST", "/api/wallet/recharge?amount=-1", renter, null, 400);

        var order = call("POST", "/api/orders", renter, request, 200);
        long oid = order.path("id").asLong();
        createdOrderIds.add(oid);
        call("PUT", "/api/orders/" + oid + "/pay", owner, null, 1014);
        call("POST", "/api/reviews", renter, Map.of("orderId", oid, "score", 5), 1007);
        call("POST", "/api/orders", renter, request, 1004);
        assertEquals(900, call("GET", "/api/wallet", renter, null, 200).path("balance").asDouble());
        assertEquals(100, call("GET", "/api/wallet", renter, null, 200).path("frozenBalance").asDouble());

        call("PUT", "/api/orders/" + oid + "/pay", renter, null, 200);
        assertEquals(880, call("GET", "/api/wallet", renter, null, 200).path("balance").asDouble());
        call("PUT", "/api/orders/" + oid + "/deliver", owner, null, 200);
        call("PUT", "/api/orders/" + oid + "/return", renter, null, 200);
        call("PUT", "/api/orders/" + oid + "/finish", owner, null, 200);
        assertEquals(980, call("GET", "/api/wallet", renter, null, 200).path("balance").asDouble());
        assertEquals(0, call("GET", "/api/wallet", renter, null, 200).path("frozenBalance").asDouble());
        assertEquals(20, call("GET", "/api/wallet", owner, null, 200).path("balance").asDouble());

        call("POST", "/api/reviews", renter, Map.of("orderId", oid, "score", 5, "content", "很好"), 200);
        call("POST", "/api/reviews", renter, Map.of("orderId", oid, "score", 5), 1013);
        call("POST", "/api/favorites/" + id, renter, null, 200);
        assertTrue(call("GET", "/api/favorites", renter, null, 200).path("total").asInt() > 0);
        call("DELETE", "/api/favorites/" + id, renter, null, 200);
    }
}
