package com.zuzuxia.service;

import com.zuzuxia.common.BizException;
import com.zuzuxia.common.ResultCode;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.JwtUtil;
import com.zuzuxia.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("注册手机号 11 位与实名认证身份证号 18 位校验")
class UserValidationTest {

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("注册：手机号必填且固定为 11 位数字，留空或非法格式均拒绝")
    void register_validatesPhoneFixed11Digits() {
        Database db = mock(Database.class);
        JwtUtil jwt = mock(JwtUtil.class);
        NotificationService notify = mock(NotificationService.class);
        UserService service = new UserService(db, jwt, notify);

        when(db.count(eq("select count(*) from user where username=?"), any())).thenReturn(0L);
        when(db.insert(startsWith("insert into user"), any(), any(), any(), any())).thenReturn(10L);
        when(db.one("select * from user where id=?", 10L)).thenReturn(new LinkedHashMap<>(Map.of(
                "id", 10L, "username", "testuser", "status", "NORMAL", "password", "hash", "phone", "13800138000"
        )));

        // 留空或缺失拒绝
        for (String blank : List.of("", "   ")) {
            BizException ex = assertThrows(BizException.class, () ->
                    service.register(Map.of("username", "testuser", "password", "123456", "phone", blank)));
            assertEquals(ResultCode.PARAM_ERROR, ex.getResultCode());
            assertTrue(ex.getMessage().contains("手机号"));
        }
        assertThrows(BizException.class, () ->
                service.register(Map.of("username", "testuser", "password", "123456")));

        // 非 11 位或含非数字均拒绝
        for (String bad : List.of("1380013800", "138001380001", "1380013800a", "138-0013-800")) {
            BizException ex = assertThrows(BizException.class, () ->
                    service.register(Map.of("username", "testuser", "password", "123456", "phone", bad)));
            assertEquals(ResultCode.PARAM_ERROR, ex.getResultCode());
            assertTrue(ex.getMessage().contains("11"));
        }

        // 固定 11 位数字允许并同步落库
        assertNotNull(service.register(Map.of("username", "testuser", "password", "123456", "phone", " 13800138000 ")));
        verify(db).insert(
                eq("insert into user(username,password,nickname,phone) values(?,?,?,?)"),
                eq("testuser"), anyString(), eq("testuser"), eq("13800138000")
        );
    }

    @Test
    @DisplayName("实名认证：身份证号必须固定 18 位（17 位数字 + 数字或 X/x），并转大写落库")
    void submitRealname_validatesIdCardFixed18Chars() {
        Database db = mock(Database.class);
        JwtUtil jwt = mock(JwtUtil.class);
        NotificationService notify = mock(NotificationService.class);
        UserService service = new UserService(db, jwt, notify);
        UserContext.set(2L, "demo01", "USER");

        when(db.one("select realname_status from user where id=? for update", 2L))
                .thenReturn(new LinkedHashMap<>(Map.of("realnameStatus", "NONE")));
        when(db.one("select real_name,id_card,realname_status,realname_reason,realname_at from user where id=?", 2L))
                .thenReturn(new LinkedHashMap<>(Map.of(
                        "realName", "林远航",
                        "idCard", "51340119950615002X",
                        "realnameStatus", "PENDING"
                )));

        // 15 位、17 位、19 位、前 17 位含字母均拒绝
        for (String bad : List.of("513401950615002", "51340119950615002", "5134011995061500231", "5134011995061500XX")) {
            BizException ex = assertThrows(BizException.class, () ->
                    service.submitRealname(Map.of("realName", "林远航", "idCard", bad)));
            assertEquals(ResultCode.PARAM_ERROR, ex.getResultCode());
            assertTrue(ex.getMessage().contains("18"));
        }

        // 18 位（含小写 x）通过并统一大写
        Map<String, Object> res = service.submitRealname(Map.of("realName", "林远航", "idCard", "51340119950615002x"));
        assertNotNull(res);
        verify(db).update(
                "update user set real_name=?,id_card=?,realname_status='PENDING',realname_reason=null where id=?",
                "林远航", "51340119950615002X", 2L
        );
    }
}
