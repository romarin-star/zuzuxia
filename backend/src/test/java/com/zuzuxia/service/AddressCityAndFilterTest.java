package com.zuzuxia.service;

import com.zuzuxia.chat.repository.ChatFollowRepository;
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

@DisplayName("城市识别与物品列表同城过滤")
class AddressCityAndFilterTest {

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("extractCity 正确识别各类中国地址格式")
    void extractCity_handlesCommonChineseFormats() {
        assertEquals("西昌市", AddressService.extractCity("四川省 凉山彝族自治州 西昌市"));
        assertEquals("成都市", AddressService.extractCity("四川省 成都市 武侯区"));
        assertEquals("深圳市", AddressService.extractCity("广东省 深圳市 南山区"));
        assertEquals("苏州市", AddressService.extractCity("江苏省 苏州市 昆山市"));
        assertEquals("北京市", AddressService.extractCity("北京市 朝阳区"));
        assertEquals("上海市", AddressService.extractCity("上海 浦东新区"));
        assertEquals("重庆市", AddressService.extractCity("重庆市 渝中区"));
        assertEquals("乌鲁木齐市", AddressService.extractCity("新疆维吾尔自治区 乌鲁木齐市 天山区"));
        assertEquals("西昌市", AddressService.extractCity("西昌市北城区"));
        assertEquals("西昌市", AddressService.extractCity("四川省凉山州西昌市学府路1号"));
        assertEquals("成都市", AddressService.extractCity("四川省成都市武侯区科华北路"));
        assertEquals("凉山彝族自治州", AddressService.extractCity("四川省 凉山彝族自治州 德昌县"));
        assertEquals("成都市", AddressService.extractCity("四川省 成都"));
    }

    @Test
    @DisplayName("公开物品列表按当前登录用户默认地址的城市过滤")
    void publicList_filtersByViewerCity() {
        Database db = mock(Database.class);
        CreditService credit = mock(CreditService.class);
        UserService users = mock(UserService.class);
        NotificationService notify = mock(NotificationService.class);
        ChatFollowRepository follows = mock(ChatFollowRepository.class);
        AddressService addresses = mock(AddressService.class);

        ItemService itemService = new ItemService(db, credit, users, notify, follows, addresses, false);
        UserContext.set(20L, "chengdu_user", "USER");

        when(addresses.resolveCityForUser(20L)).thenReturn("成都市");
        when(follows.listFollowingIds(20L)).thenReturn(Set.of());

        ArgumentCaptor<String> fromCaptor = ArgumentCaptor.forClass(String.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Object>> argsCaptor = ArgumentCaptor.forClass(List.class);
        when(db.page(anyString(), fromCaptor.capture(), argsCaptor.capture(), anyInt(), anyInt(), anyString()))
                .thenReturn(Map.of("total", 0L, "list", List.of()));

        Map<String, Object> result = itemService.list(Map.of(), "public");

        assertEquals("成都市", result.get("city"));
        assertTrue(fromCaptor.getValue().contains("i.city = ?"));
        assertTrue(argsCaptor.getValue().contains("成都市"));
    }

    @Test
    @DisplayName("个人发布列表（mine）不受同城过滤限制")
    void mineList_doesNotFilterByCity() {
        Database db = mock(Database.class);
        CreditService credit = mock(CreditService.class);
        UserService users = mock(UserService.class);
        NotificationService notify = mock(NotificationService.class);
        ChatFollowRepository follows = mock(ChatFollowRepository.class);
        AddressService addresses = mock(AddressService.class);

        ItemService itemService = new ItemService(db, credit, users, notify, follows, addresses, false);
        UserContext.set(20L, "owner_user", "USER");
        when(follows.listFollowingIds(20L)).thenReturn(Set.of());

        ArgumentCaptor<String> fromCaptor = ArgumentCaptor.forClass(String.class);
        when(db.page(anyString(), fromCaptor.capture(), anyList(), anyInt(), anyInt(), anyString()))
                .thenReturn(Map.of("total", 0L, "list", List.of()));

        itemService.list(Map.of(), "mine");

        assertFalse(fromCaptor.getValue().contains("i.city = ?"));
        verify(addresses, never()).resolveCityForUser(any());
    }
}
