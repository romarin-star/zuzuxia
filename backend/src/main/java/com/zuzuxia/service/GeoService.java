package com.zuzuxia.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 国内直连 IP 定位兜底服务。
 *
 * <p>桌面浏览器在未开代理或关闭系统位置服务时，{@code navigator.geolocation} 常因无法连接海外定位服务而超时；
 * 后端通过国内可直连的公开 IP 归属接口快速返回省市与近似坐标（城市级），供前端地图兜底落点，避免定位一直卡死。
 */
@Service
public class GeoService {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(4);
    private static final Duration CACHE_TTL = Duration.ofMinutes(5);

    private static final Set<String> EXACT_ADDR_TYPES = Set.of(
            "PointAddress", "StreetAddress", "StreetAddressExt", "Subaddress",
            "POI", "StreetInt", "StreetName", "DistanceMarker"
    );

    private static final Set<String> MUNICIPALITIES = Set.of("北京", "上海", "天津", "重庆");
    private static final Set<String> AUTONOMOUS_PREFECTURES = Set.of(
            "凉山", "阿坝", "甘孜", "恩施", "湘西", "延边", "大理", "楚雄", "红河", "文山",
            "西双版纳", "德宏", "怒江", "迪庆", "临夏", "甘南", "海北", "黄南", "海南",
            "果洛", "玉树", "海西", "昌吉", "博尔塔拉", "巴音郭楞", "克孜勒苏", "伊犁",
            "黔西南", "黔东南", "黔南"
    );
    private static final Map<String, String> AUTONOMOUS_REGIONS = Map.of(
            "内蒙古", "内蒙古自治区",
            "广西", "广西壮族自治区",
            "西藏", "西藏自治区",
            "宁夏", "宁夏回族自治区",
            "新疆", "新疆维吾尔自治区",
            "香港", "香港特别行政区",
            "澳门", "澳门特别行政区"
    );

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final Map<String, CachedLocation> cache = new ConcurrentHashMap<>();
    private final Map<String, CachedLocation> reverseCache = new ConcurrentHashMap<>();
    private final Map<String, CachedSearch> searchCache = new ConcurrentHashMap<>();

    public GeoService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * 按国内 IP 接口定位（本地回环或内网请求时使用本机公网出口 IP）。
     * 全部外部源均失败时返回 {@code null}，由前端决定提示文案。
     */
    public Map<String, Object> locateByIp(String clientIp) {
        String cacheKey = isPublicIp(clientIp) ? clientIp.trim() : "self";
        CachedLocation cached = cache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.data();
        }

        Map<String, Object> result = queryBilibiliIp();
        if (result == null) {
            result = queryUapisIp();
        }
        if (result != null) {
            cache.put(cacheKey, new CachedLocation(result, Instant.now().plus(CACHE_TTL)));
        }
        return result;
    }

    /**
     * 国内直连逆地理编码（GCJ-02 经纬度 → 省市区 + 详细地址/地标），无需代理。
     */
    public Map<String, Object> reverseGeocode(double lat, double lng) {
        if (!Double.isFinite(lat) || !Double.isFinite(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            return null;
        }
        String key = String.format(java.util.Locale.ROOT, "%.4f,%.4f", lat, lng);
        CachedLocation cached = reverseCache.get(key);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.data();
        }
        Map<String, Object> result = queryMeituanReverse(lat, lng);
        if (result != null) {
            reverseCache.put(key, new CachedLocation(result, Instant.now().plus(Duration.ofMinutes(10))));
        }
        return result;
    }

    /**
     * 国内高精度正向地理编码 / 地点搜索（返回 GCJ-02 坐标，支持按 region 过滤防止跨城误匹配）。
     */
    public java.util.List<Map<String, Object>> searchPlaces(String query, String region) {
        String q = normalizeSearchText(query);
        String reg = normalizeSearchText(region);
        if (q.isEmpty()) return java.util.List.of();

        String cacheKey = q + "|" + reg;
        CachedSearch cached = searchCache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.items();
        }

        java.util.List<Map<String, Object>> items = queryArcGisCandidates(q, reg);
        if (!items.isEmpty()) {
            searchCache.put(cacheKey, new CachedSearch(items, Instant.now().plus(Duration.ofMinutes(10))));
        }
        return items;
    }

    private java.util.List<Map<String, Object>> queryArcGisCandidates(String query, String region) {
        try {
            String encoded = java.net.URLEncoder.encode(query, StandardCharsets.UTF_8);
            String url = "https://geocode.arcgis.com/arcgis/rest/services/World/GeocodeServer/findAddressCandidates"
                    + "?f=pjson&countryCode=CHN&langCode=zh&maxLocations=8"
                    + "&outFields=Addr_type,Match_addr,Region,Subregion,City,District,PlaceName,StAddr"
                    + "&SingleLine=" + encoded;
            String body = get(url);
            if (body == null || body.isBlank()) return java.util.List.of();
            JsonNode candidates = objectMapper.readTree(body).path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) return java.util.List.of();

            java.util.List<String> regionTokens = extractRegionTokens(region);
            java.util.List<Map<String, Object>> matched = new java.util.ArrayList<>();
            java.util.List<Map<String, Object>> all = new java.util.ArrayList<>();

            int idx = 0;
            for (JsonNode cand : candidates) {
                JsonNode loc = cand.path("location");
                double wgsLat = loc.path("y").asDouble(Double.NaN);
                double wgsLng = loc.path("x").asDouble(Double.NaN);
                if (!Double.isFinite(wgsLat) || !Double.isFinite(wgsLng)) continue;

                double[] gcj = wgs84ToGcj02(wgsLat, wgsLng);
                JsonNode attr = cand.path("attributes");
                String addrType = attr.path("Addr_type").asText("").trim();
                String matchAddr = attr.path("Match_addr").asText(cand.path("address").asText("")).trim();
                String prov = normalizeProvince(attr.path("Region").asText("").trim());
                String cityRaw = attr.path("City").asText("").trim();
                if (cityRaw.isEmpty()) cityRaw = attr.path("Subregion").asText("").trim();
                String city = normalizeCityName(prov, cityRaw);
                String district = attr.path("District").asText("").trim();
                String placeName = attr.path("PlaceName").asText("").trim();
                String stAddr = attr.path("StAddr").asText("").trim();

                java.util.List<String> regParts = new java.util.ArrayList<>();
                for (String p : new String[]{prov, city, district}) {
                    if (!p.isEmpty() && !regParts.contains(p)) regParts.add(p);
                }
                String candRegion = String.join(" ", regParts);

                String detail = !placeName.isEmpty() ? placeName
                        : (!stAddr.isEmpty() ? stAddr : stripRegionPrefix(matchAddr, prov, city, district));
                if (detail.isEmpty()) detail = matchAddr.isEmpty() ? candRegion : matchAddr;
                String title = !placeName.isEmpty() ? placeName : detail;
                boolean exact = EXACT_ADDR_TYPES.contains(addrType);
                double score = cand.path("score").asDouble(0);

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", "arcgis-" + (idx++) + "-" + Math.round(gcj[0] * 1e5) + "-" + Math.round(gcj[1] * 1e5));
                item.put("title", title);
                item.put("sub", candRegion.isEmpty() || detail.startsWith(candRegion) ? detail : (candRegion + " " + detail).trim());
                item.put("region", candRegion);
                item.put("address", detail);
                item.put("location", title.length() > 100 ? title.substring(0, 100) : title);
                item.put("postalCode", "");
                item.put("lat", Math.round(gcj[0] * 1e7) / 1e7);
                item.put("lng", Math.round(gcj[1] * 1e7) / 1e7);
                item.put("addrType", addrType);
                item.put("exact", exact);
                item.put("score", Math.round(score * 10.0) / 10.0);

                all.add(item);
                if (!regionTokens.isEmpty()) {
                    String haystack = (candRegion + " " + matchAddr + " " + prov + " " + cityRaw + " " + district);
                    if (matchesRegion(haystack, regionTokens)) {
                        matched.add(item);
                    }
                }
            }

            java.util.List<Map<String, Object>> chosen = !regionTokens.isEmpty() ? matched : all;
            chosen.sort((a, b) -> {
                boolean ea = Boolean.TRUE.equals(a.get("exact"));
                boolean eb = Boolean.TRUE.equals(b.get("exact"));
                if (ea != eb) return ea ? -1 : 1;
                double sa = ((Number) a.get("score")).doubleValue();
                double sb = ((Number) b.get("score")).doubleValue();
                return Double.compare(sb, sa);
            });
            return chosen;
        } catch (Exception ignored) {
            return java.util.List.of();
        }
    }

    static String normalizeSearchText(String raw) {
        if (raw == null) return "";
        return raw.replace('/', ' ').replace('\\', ' ').replaceAll("\\s+", " ").trim();
    }

    static java.util.List<String> extractRegionTokens(String region) {
        if (region == null || region.isBlank()) return java.util.List.of();
        java.util.List<String> tokens = new java.util.ArrayList<>();
        for (String raw : region.trim().split("[\\s,，/]+")) {
            String core = raw.replaceAll("(特别行政区|维吾尔自治区|壮族自治区|回族自治区|自治区|自治州|自治县|地区|省|市|州|区|县|盟)$", "").trim();
            if (core.length() >= 2 && !tokens.contains(core)) {
                tokens.add(core);
            }
        }
        return tokens;
    }

    static boolean matchesRegion(String haystack, java.util.List<String> regionTokens) {
        if (regionTokens == null || regionTokens.isEmpty()) return true;
        if (haystack == null || haystack.isBlank()) return false;
        // 若提供了多级行政区（如 四川 + 凉山 + 西昌），至少匹配到市/县级或省级+任一子级
        String last = regionTokens.get(regionTokens.size() - 1);
        if (haystack.contains(last)) return true;
        if (regionTokens.size() >= 2 && haystack.contains(regionTokens.get(1))) return true;
        return regionTokens.size() == 1 && haystack.contains(regionTokens.get(0));
    }

    private static String stripRegionPrefix(String text, String province, String city, String district) {
        String out = text == null ? "" : text.trim();
        for (String seg : new String[]{province, city, district}) {
            if (seg != null && !seg.isEmpty() && out.startsWith(seg)) {
                out = out.substring(seg.length()).trim();
            }
        }
        return out;
    }

    /** WGS-84 → GCJ-02（国测局坐标），与腾讯地图坐标系对齐 */
    static double[] wgs84ToGcj02(double lat, double lng) {
        if (lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271) {
            return new double[]{lat, lng};
        }
        double a = 6378245.0;
        double ee = 0.00669342162296594323;
        double dLat = transformLat(lng - 105.0, lat - 35.0);
        double dLng = transformLng(lng - 105.0, lat - 35.0);
        double radLat = lat / 180.0 * Math.PI;
        double magic = Math.sin(radLat);
        magic = 1 - ee * magic * magic;
        double sqrtMagic = Math.sqrt(magic);
        dLat = (dLat * 180.0) / ((a * (1 - ee)) / (magic * sqrtMagic) * Math.PI);
        dLng = (dLng * 180.0) / (a / sqrtMagic * Math.cos(radLat) * Math.PI);
        return new double[]{lat + dLat, lng + dLng};
    }

    private static double transformLat(double x, double y) {
        double ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
        return ret;
    }

    private static double transformLng(double x, double y) {
        double ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
        return ret;
    }

    private Map<String, Object> queryMeituanReverse(double lat, double lng) {
        try {
            String url = String.format(java.util.Locale.ROOT,
                    "https://apimobile.meituan.com/group/v1/city/latlng/%.6f,%.6f?tag=0", lat, lng);
            String body = get(url);
            if (body == null || body.isBlank()) return null;
            JsonNode data = objectMapper.readTree(body).path("data");
            if (data.isMissingNode() || data.isNull()) return null;
            String province = data.path("province").asText("").trim();
            String city = data.path("city").asText("").trim();
            String district = data.path("district").asText("").trim();
            String areaName = data.path("areaName").asText("").trim();
            String detail = data.path("detail").asText("").trim();
            if (province.isEmpty() && city.isEmpty() && district.isEmpty() && detail.isEmpty()) {
                return null;
            }
            return buildReverseResult(province, city, district, areaName, detail);
        } catch (Exception ignored) {
            return null;
        }
    }

    static Map<String, Object> buildReverseResult(String rawProvince, String rawCity, String rawDistrict,
                                                  String rawAreaName, String rawDetail) {
        String province = normalizeProvince(rawProvince);
        String city = normalizeCityName(province, rawCity);
        String district = rawDistrict == null ? "" : rawDistrict.trim();
        String areaName = rawAreaName == null ? "" : rawAreaName.trim();
        String detail = rawDetail == null ? "" : rawDetail.trim();

        java.util.List<String> regParts = new java.util.ArrayList<>();
        for (String p : new String[]{province, city, district}) {
            if (!p.isEmpty() && !regParts.contains(p)) {
                regParts.add(p);
            }
        }
        String region = String.join(" ", regParts);

        java.util.List<String> addrParts = new java.util.ArrayList<>();
        if (!areaName.isEmpty() && !region.contains(areaName) && (detail.isEmpty() || !detail.contains(areaName))) {
            addrParts.add(areaName);
        }
        if (!detail.isEmpty() && !region.equals(detail)) {
            addrParts.add(detail);
        }
        String address = String.join(" ", addrParts).trim();
        if (address.isEmpty()) {
            address = !district.isEmpty() ? district : (!city.isEmpty() ? city : region);
        }
        String location = !detail.isEmpty() ? detail : (!areaName.isEmpty() ? areaName : address);
        if (location.length() > 100) location = location.substring(0, 100);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("province", province);
        out.put("city", city);
        out.put("district", district);
        out.put("region", region);
        out.put("address", address);
        out.put("location", location);
        out.put("postalCode", "");
        return out;
    }

    static String normalizeCityName(String province, String rawCity) {
        String s = rawCity == null ? "" : rawCity.trim();
        if (s.isEmpty()) return "";
        if (province.equals(s) || province.equals(s + "市")) return province;
        if (s.endsWith("市") || s.endsWith("州") || s.endsWith("地区") || s.endsWith("盟")
                || s.endsWith("县") || s.endsWith("区")) {
            return s;
        }
        if (AUTONOMOUS_PREFECTURES.contains(s)) {
            return s + "州";
        }
        if (s.matches("^[\\u4e00-\\u9fa5]{2,5}$")) {
            return s + "市";
        }
        return s;
    }

    private Map<String, Object> queryBilibiliIp() {
        try {
            String body = get("https://api.live.bilibili.com/xlive/web-room/v1/index/getIpInfo");
            if (body == null || body.isBlank()) return null;
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt(-1) != 0) return null;
            JsonNode data = root.path("data");
            Double lat = parseCoord(data.path("latitude").asText(""), -90, 90);
            Double lng = parseCoord(data.path("longitude").asText(""), -180, 180);
            if (lat == null || lng == null) return null;

            String country = data.path("country").asText("").trim();
            String province = normalizeProvince(data.path("province").asText("").trim());
            String city = data.path("city").asText("").trim();
            return buildLocation(lat, lng, country, province, city);
        } catch (Exception ignored) {
            return null;
        }
    }

    private Map<String, Object> queryUapisIp() {
        try {
            String body = get("https://uapis.cn/api/v1/network/myip");
            if (body == null || body.isBlank()) return null;
            JsonNode root = objectMapper.readTree(body);
            Double lat = parseCoord(root.path("latitude").asText(""), -90, 90);
            Double lng = parseCoord(root.path("longitude").asText(""), -180, 180);
            if (lat == null || lng == null) return null;

            String rawRegion = root.path("region").asText("").trim();
            String[] parts = rawRegion.isEmpty() ? new String[0] : rawRegion.split("\\s+");
            String country = parts.length > 0 ? parts[0] : "";
            String province = parts.length > 1 ? normalizeProvince(parts[1]) : "";
            String city = parts.length > 2 ? parts[2] : "";
            return buildLocation(lat, lng, country, province, city);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String get(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) return null;
        return new String(resp.body(), StandardCharsets.UTF_8);
    }

    static Map<String, Object> buildLocation(double lat, double lng, String country, String province, String city) {
        String normProvince = normalizeProvince(province);
        String normCity = normalizeCity(normProvince, city);
        String region;
        if (!normProvince.isEmpty() && !normCity.isEmpty() && !normProvince.equals(normCity)) {
            region = normProvince + " " + normCity;
        } else if (!normProvince.isEmpty()) {
            region = normProvince;
        } else {
            region = normCity;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("latitude", Math.round(lat * 1e6) / 1e6);
        out.put("longitude", Math.round(lng * 1e6) / 1e6);
        out.put("country", country == null ? "" : country.trim());
        out.put("province", normProvince);
        out.put("city", normCity);
        out.put("region", region);
        out.put("source", "ip");
        out.put("accuracy", "city");
        return out;
    }

    static String normalizeProvince(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "";
        if (AUTONOMOUS_REGIONS.containsKey(s)) return AUTONOMOUS_REGIONS.get(s);
        if (MUNICIPALITIES.contains(s)) return s + "市";
        if (s.endsWith("省") || s.endsWith("市") || s.endsWith("自治区") || s.endsWith("特别行政区")) {
            return s;
        }
        if (s.matches("^[\\u4e00-\\u9fa5]{2,4}$")) {
            return s + "省";
        }
        return s;
    }

    private static String normalizeCity(String province, String rawCity) {
        String s = rawCity == null ? "" : rawCity.trim();
        if (s.isEmpty()) return "";
        if (province.equals(s) || province.equals(s + "市")) return province;
        return s;
    }

    static Double parseCoord(String text, double min, double max) {
        if (text == null || text.isBlank()) return null;
        try {
            double v = Double.parseDouble(text.trim());
            if (!Double.isFinite(v) || v < min || v > max || (v == 0.0)) return null;
            return v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static boolean isPublicIp(String ip) {
        if (ip == null || ip.isBlank()) return false;
        String s = ip.trim();
        if ("127.0.0.1".equals(s) || "::1".equals(s) || "0:0:0:0:0:0:0:1".equals(s) || "localhost".equalsIgnoreCase(s)) {
            return false;
        }
        return !(s.startsWith("10.") || s.startsWith("192.168.") || s.startsWith("172.16.")
                || s.startsWith("172.17.") || s.startsWith("172.18.") || s.startsWith("172.19.")
                || s.startsWith("172.2") || s.startsWith("172.30.") || s.startsWith("172.31."));
    }

    private record CachedLocation(Map<String, Object> data, Instant expiresAt) {}

    private record CachedSearch(java.util.List<Map<String, Object>> items, Instant expiresAt) {}
}
