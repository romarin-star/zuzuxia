package com.zuzuxia.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GeoServiceTest {

    @Test
    void normalizeProvinceHandlesCommonChineseNames() {
        assertEquals("四川省", GeoService.normalizeProvince("四川"));
        assertEquals("四川省", GeoService.normalizeProvince("四川省"));
        assertEquals("北京市", GeoService.normalizeProvince("北京"));
        assertEquals("广西壮族自治区", GeoService.normalizeProvince("广西"));
        assertEquals("香港特别行政区", GeoService.normalizeProvince("香港"));
    }

    @Test
    void buildLocationFormatsRegionAndCoords() {
        Map<String, Object> loc = GeoService.buildLocation(27.8815704, 102.2677126, "中国", "四川", "凉山彝族自治州");
        assertEquals(27.88157, loc.get("latitude"));
        assertEquals(102.267713, loc.get("longitude"));
        assertEquals("四川省", loc.get("province"));
        assertEquals("凉山彝族自治州", loc.get("city"));
        assertEquals("四川省 凉山彝族自治州", loc.get("region"));
        assertEquals("ip", loc.get("source"));
        assertEquals("city", loc.get("accuracy"));

        Map<String, Object> bj = GeoService.buildLocation(39.9042, 116.4074, "中国", "北京", "北京");
        assertEquals("北京市", bj.get("region"));
    }

    @Test
    void parseCoordRejectsZeroAndOutOfRange() {
        assertNull(GeoService.parseCoord("", -90, 90));
        assertNull(GeoService.parseCoord("0", -90, 90));
        assertNull(GeoService.parseCoord("95.1", -90, 90));
        assertEquals(30.6586, GeoService.parseCoord("30.6586", -90, 90));
    }

    @Test
    void isPublicIpFiltersLoopbackAndPrivateRanges() {
        assertFalse(GeoService.isPublicIp("127.0.0.1"));
        assertFalse(GeoService.isPublicIp("::1"));
        assertFalse(GeoService.isPublicIp("192.168.1.10"));
        assertFalse(GeoService.isPublicIp("10.0.0.5"));
        assertTrue(GeoService.isPublicIp("36.170.124.229"));
    }

    @Test
    void buildReverseResultFormatsRegionAndDetailAddress() {
        Map<String, Object> xichang = GeoService.buildReverseResult(
                "四川省", "凉山", "西昌市", "健康一环路", "凉山州中西医结合医院(老院区)");
        assertEquals("四川省 凉山州 西昌市", xichang.get("region"));
        assertEquals("健康一环路 凉山州中西医结合医院(老院区)", xichang.get("address"));
        assertEquals("凉山州中西医结合医院(老院区)", xichang.get("location"));

        Map<String, Object> chengdu = GeoService.buildReverseResult(
                "四川省", "成都", "锦江区", "春熙路商圈", "成都IFS");
        assertEquals("四川省 成都市 锦江区", chengdu.get("region"));
        assertEquals("春熙路商圈 成都IFS", chengdu.get("address"));

        Map<String, Object> beijing = GeoService.buildReverseResult(
                "北京市", "北京", "东城区", "", "天安门城楼");
        assertEquals("北京市 东城区", beijing.get("region"));
        assertEquals("天安门城楼", beijing.get("address"));
    }

    @Test
    void wgs84ToGcj02AndRegionMatchingWorkAccurately() {
        // 天安门 WGS-84 → GCJ-02 约 (39.9087, 116.3975)
        double[] gcj = GeoService.wgs84ToGcj02(39.907338, 116.391264);
        assertEquals(39.9087, gcj[0], 0.001);
        assertEquals(116.3975, gcj[1], 0.001);

        var tokens = GeoService.extractRegionTokens("四川省 凉山州 西昌市");
        assertTrue(GeoService.matchesRegion("四川省 凉山彝族自治州 西昌市 航天大道", tokens));
        assertFalse(GeoService.matchesRegion("北京市 朝阳区 航天大道", tokens));
    }
}
