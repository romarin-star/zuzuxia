package com.zuzuxia.service;

import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 常用取件地址 + 粘贴文本解析。
 *
 * 解析不依赖外部地图服务（key 白名单在演示环境常被挡住），
 * 用「库里已有的取件点」做匹配兜底：命中地标名或地址片段即返回坐标。
 */
@Service
public class AddressService {

    private final Database db;

    public AddressService(Database db) {
        this.db = db;
    }

    /** 平台默认城市（未登录或尚未设置默认地址时兜底） */
    public static final String DEFAULT_CITY = "西昌市";

    private static final List<String> MUNICIPALITIES = List.of("北京", "上海", "天津", "重庆");
    private static final Pattern PREFIX_PROVINCE = Pattern.compile("^[\\u4e00-\\u9fa5]{2,8}?(?:省|自治区)");
    private static final Pattern PREFIX_PREFECTURE = Pattern.compile("^[\\u4e00-\\u9fa5]{2,10}?(?:自治州|地区|盟|州)");
    private static final Pattern CITY_TOKEN = Pattern.compile("([\\u4e00-\\u9fa5]{2,8}?市)");
    private static final Pattern PREF_TOKEN = Pattern.compile("([\\u4e00-\\u9fa5]{2,10}?(?:自治州|地区|盟))");
    private static final Pattern COUNTY_TOKEN = Pattern.compile("([\\u4e00-\\u9fa5]{2,8}?(?:县|区))");

    /** 列表统一返回的列，前端表格直接按字段渲染 */
    private static final String COLS = "id,label,address,location,latitude,longitude,receiver_name,receiver_phone,"
            + "region,postal_code,is_default,is_top,created_at";

    public List<Map<String, Object>> list() {
        return db.rows("select " + COLS + " from user_address where user_id=? "
                        + "order by is_top desc,is_default desc,created_at desc",
                UserContext.requireUserId());
    }

    /**
     * 查找指定用户的默认地址（优先 is_default=1，其次按置顶和创建时间兜底）。
     */
    public Map<String, Object> findDefaultForUser(long userId) {
        Map<String, Object> def = db.one("select " + COLS + " from user_address where user_id=? and is_default=1 "
                + "order by is_top desc,created_at desc limit 1", userId);
        if (def != null) return def;
        return db.one("select " + COLS + " from user_address where user_id=? "
                + "order by is_top desc,created_at desc limit 1", userId);
    }

    /** 合并地区与详细地址，避免地区前缀重复拼接 */
    public static String fullAddress(Object regionObj, Object addressObj) {
        String region = regionObj == null ? "" : String.valueOf(regionObj).trim();
        String address = addressObj == null ? "" : String.valueOf(addressObj).trim();
        if (region.isEmpty()) return address;
        if (address.isEmpty()) return region;
        return address.startsWith(region) ? address : region + " " + address;
    }

    /**
     * 解析用户当前所在城市（优先读取默认地址；未登录或未设地址时返回平台默认城市）。
     */
    public String resolveCityForUser(Long userId) {
        if (userId == null) return DEFAULT_CITY;
        Map<String, Object> def = findDefaultForUser(userId);
        if (def != null) {
            String city = extractCity(def.get("region"), def.get("address"), def.get("location"));
            if (city != null) return city;
        }
        return DEFAULT_CITY;
    }

    /**
     * 从一组地址/地区/地标文本中提取标准城市名（如「西昌市」「成都市」「北京市」「凉山彝族自治州」）。
     */
    public static String extractCity(Object... candidates) {
        if (candidates == null) return null;
        for (Object c : candidates) {
            String city = extractCityFromOne(c == null ? "" : String.valueOf(c));
            if (city != null) return city;
        }
        return null;
    }

    private static String extractCityFromOne(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return null;

        // 1. 直辖市优先识别
        for (String m : MUNICIPALITIES) {
            if (s.startsWith(m) || s.contains(m + "市")) {
                return m + "市";
            }
        }
        if (s.contains("香港")) return "香港特别行政区";
        if (s.contains("澳门")) return "澳门特别行政区";

        // 2. 按空格/分隔符拆分（如「四川省 凉山彝族自治州 西昌市」「四川省 成都市 武侯区」）
        String[] parts = s.split("[\\s,，/]+");
        if (parts.length > 1) {
            for (String p : parts) {
                if (p.endsWith("市") && p.length() >= 3 && p.length() <= 9) {
                    return p;
                }
            }
            for (String p : parts) {
                if ((p.endsWith("自治州") || p.endsWith("地区") || p.endsWith("盟")) && p.length() >= 3) {
                    return p;
                }
            }
            for (String p : parts) {
                if ((p.endsWith("县") || p.endsWith("区")) && p.length() >= 2) {
                    return p;
                }
            }
            // 用户未写后缀时的宽松兜底（如「四川省 成都」）
            String last = parts[parts.length - 1];
            if (last.matches("^[\\u4e00-\\u9fa5]{2,4}$") && !last.endsWith("省")) {
                return last + "市";
            }
        }

        // 3. 无空格连续地址（如「四川省凉山州西昌市学府路1号」「西昌市北城区」）
        String compact = s.replaceAll("\\s+", "");
        String afterProv = PREFIX_PROVINCE.matcher(compact).replaceFirst("");
        String afterPref = PREFIX_PREFECTURE.matcher(afterProv).replaceFirst("");
        Matcher m = CITY_TOKEN.matcher(afterPref);
        if (m.find()) return m.group(1);
        m = CITY_TOKEN.matcher(afterProv);
        if (m.find()) return m.group(1);
        m = PREF_TOKEN.matcher(afterProv);
        if (m.find()) return m.group(1);
        m = COUNTY_TOKEN.matcher(afterProv);
        if (m.find()) return m.group(1);

        if (compact.matches("^[\\u4e00-\\u9fa5]{2,4}$") && !compact.endsWith("省")) {
            return compact + "市";
        }
        return null;
    }

    /** 用户默认地址变更后，同步更新其名下物品的所属城市，确保同城过滤与默认地址一致 */
    private void syncOwnerItemCities(long userId) {
        Map<String, Object> def = findDefaultForUser(userId);
        if (def == null) return;
        String city = extractCity(def.get("region"), def.get("address"), def.get("location"));
        if (city != null) {
            db.update("update item set city=? where owner_id=?", city, userId);
        }
    }

    /**
     * 新增地址：地址文本必填；收件人姓名与电话由地址页要求必填，
     * 但发布物品顺手存的取件点允许先留空（页面标「待补全」）。
     * 地区、邮编、坐标可选，经纬度必须成对出现。
     */
    @Transactional
    public Map<String, Object> save(Map<String, Object> b) {
        long uid = UserContext.requireUserId();
        Map<String, Object> f = normalize(b);

        Long total = db.count("select count(*) from user_address where user_id=?", uid);

        // 同一个人同一个地址只留一条，保留原有置顶标记
        Map<String, Object> prev = db.one("select is_top from user_address where user_id=? and address=? limit 1", uid, f.get("address"));
        int keepTop = prev != null && prev.get("isTop") instanceof Number n && n.intValue() != 0 ? 1 : 0;
        db.update("delete from user_address where user_id=? and address=?", uid, f.get("address"));

        // 默认地址：手动勾选、第一条地址、或原来的默认被这条覆盖时，都落到这条上
        Long defaults = db.count("select count(*) from user_address where user_id=? and is_default=1", uid);
        boolean makeDefault = truthy(b.get("isDefault")) || total == null || total == 0 || defaults == null || defaults == 0;
        if (makeDefault) db.update("update user_address set is_default=0 where user_id=?", uid);
        long id = db.insert("insert into user_address(user_id,label,address,location,latitude,longitude,"
                        + "receiver_name,receiver_phone,region,postal_code,is_default,is_top) values(?,?,?,?,?,?,?,?,?,?,?,?)",
                uid, f.get("label"), f.get("address"), f.get("location"), f.get("latitude"), f.get("longitude"),
                f.get("receiverName"), f.get("receiverPhone"), f.get("region"), f.get("postalCode"), makeDefault ? 1 : 0, keepTop);
        syncOwnerItemCities(uid);
        return db.one("select " + COLS + " from user_address where id=?", id);
    }

    /** 修改地址：若入参显式携带 isDefault，同步更新默认标记（同一用户仅保留一个默认） */
    @Transactional
    public Map<String, Object> update(long id, Map<String, Object> b) {
        long uid = UserContext.requireUserId();
        requireOwned(id, uid);
        Map<String, Object> f = normalize(b);
        db.update("update user_address set label=?,address=?,location=?,latitude=?,longitude=?,"
                        + "receiver_name=?,receiver_phone=?,region=?,postal_code=? where id=? and user_id=?",
                f.get("label"), f.get("address"), f.get("location"), f.get("latitude"), f.get("longitude"),
                f.get("receiverName"), f.get("receiverPhone"), f.get("region"), f.get("postalCode"), id, uid);
        if (b.containsKey("isDefault")) {
            boolean on = truthy(b.get("isDefault"));
            if (on) db.update("update user_address set is_default=0 where user_id=?", uid);
            db.update("update user_address set is_default=? where id=? and user_id=?", on ? 1 : 0, id, uid);
        }
        syncOwnerItemCities(uid);
        return db.one("select " + COLS + " from user_address where id=?", id);
    }

    /** 默认地址：同一用户只保留一个默认，取消时直接清掉标记 */
    @Transactional
    public void setDefault(long id, boolean on) {
        long uid = UserContext.requireUserId();
        requireOwned(id, uid);
        if (on) db.update("update user_address set is_default=0 where user_id=?", uid);
        db.update("update user_address set is_default=? where id=? and user_id=?", on ? 1 : 0, id, uid);
        syncOwnerItemCities(uid);
    }

    /** 置顶：允许多条同时置顶，列表按置顶 → 默认 → 新建排序 */
    public void setTop(long id, boolean on) {
        long uid = UserContext.requireUserId();
        requireOwned(id, uid);
        db.update("update user_address set is_top=? where id=? and user_id=?", on ? 1 : 0, id, uid);
    }

    public void delete(long id) {
        long uid = UserContext.requireUserId();
        db.update("delete from user_address where id=? and user_id=?", id, uid);
        syncOwnerItemCities(uid);
    }

    private void requireOwned(long id, long uid) {
        Map<String, Object> row = db.one("select id from user_address where id=? and user_id=?", id, uid);
        if (row == null) throw error("地址不存在或已被删除");
    }

    /** 统一校验并整理入参，新增与修改共用 */
    private Map<String, Object> normalize(Map<String, Object> b) {
        String label = str(b.get("label"), "常用地址");
        String address = str(b.get("address"), "");
        String region = str(b.get("region"), "");
        String location = str(b.get("location"), "");
        String receiverName = str(b.get("receiverName"), "");
        String phone = str(b.get("receiverPhone"), "").replaceAll("[\\s-]", "");
        String postal = str(b.get("postalCode"), "").replaceAll("\\s", "");
        Object lat = coord(b.get("latitude"), -90, 90);
        Object lng = coord(b.get("longitude"), -180, 180);

        if (address.isBlank()) throw error("请填写详细地址");
        if (address.length() > 200) throw error("详细地址最多 200 个字");
        if (region.length() > 100) throw error("所在地区最多 100 个字");
        // 收件人信息在地址页必填；发布物品时顺手存的取件点可以先不填，之后再补全
        if (receiverName.length() > 30) throw error("收件人姓名最多 30 个字");
        if (!phone.isEmpty() && !phone.matches("^\\+?\\d{6,20}$")) throw error("请填写正确的电话号码");
        if (!postal.isEmpty() && !postal.matches("^\\d{6}$")) throw error("邮编应为 6 位数字");
        if ((lat == null) != (lng == null)) throw error("经纬度需要同时提供");

        Map<String, Object> f = new LinkedHashMap<>();
        f.put("label", label);
        f.put("address", address);
        f.put("region", region);
        f.put("location", location);
        f.put("receiverName", receiverName.isBlank() ? null : receiverName);
        f.put("receiverPhone", phone.isEmpty() ? null : phone);
        f.put("postalCode", postal.isEmpty() ? null : postal);
        f.put("latitude", lat);
        f.put("longitude", lng);
        return f;
    }

    /**
     * 把一段粘贴的文字解析成取件点。
     * 依次尝试：地标名包含 → 地址片段包含 → 关键地名分词命中 → 西昌默认中心。
     */
    public Map<String, Object> parse(String text) {
        String raw = text == null ? "" : text.replaceAll("\\s+", "");
        if (raw.isBlank()) throw new com.zuzuxia.common.BizException(com.zuzuxia.common.ResultCode.PARAM_ERROR, "请输入要识别的地址");

        List<Map<String, Object>> spots = db.rows(
                "select location,address,latitude,longitude,count(*) c from item where latitude is not null and location is not null group by location,address,latitude,longitude order by c desc");

        Map<String, Object> best = null;
        int bestScore = 0;
        for (Map<String, Object> s : spots) {
            String loc = String.valueOf(s.get("location"));
            int score = overlap(raw, loc);
            if (score > bestScore) {
                bestScore = score;
                best = s;
            }
        }
        if (best != null && bestScore >= 2) return hit(best, bestScore >= 4 ? 0.95 : 0.75);

        // 关键地名兜底（地标没写全也能认出来）
        String[][] keywords = {
                {"本地高校", "本地高校南区北门"}, {"邛海", "邛海湿地公园 一期入口"}, {"湿地", "邛海湿地公园 一期入口"},
                {"火把广场", "火把广场 南门"}, {"月城", "月城广场 东侧"}, {"建昌", "建昌路 与长安路交叉口"},
                {"川兴", "川兴镇 农贸市场"}, {"西站", "西昌西站 出站口"}, {"高铁", "西昌西站 出站口"},
                {"古城", "西昌古城 大通门"}, {"风情园", "民族风情园 停车场"}, {"医院", "凉山州第一人民医院 门诊楼"},
                {"航天大道", "航天大道 三段"}
        };
        for (String[] kw : keywords) {
            if (raw.contains(kw[0])) {
                Map<String, Object> s = db.one(
                        "select location,address,latitude,longitude from item where location=? and latitude is not null limit 1", kw[1]);
                if (s != null) return hit(s, 0.6);
            }
        }
        throw new com.zuzuxia.common.BizException(com.zuzuxia.common.ResultCode.PARAM_ERROR,
                "没认出这个地点，试着写「本地高校南门」「邛海湿地公园」这类地标名");
    }

    /** 计算粘贴文本与地标名的重合度：连续子串越长分越高 */
    private int overlap(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        int best = 0;
        for (int i = 0; i < b.length(); i++) {
            for (int j = b.length(); j > i; j--) {
                String sub = b.substring(i, j);
                if (sub.length() <= best) break;
                if (a.contains(sub)) best = sub.length();
            }
        }
        return best;
    }

    private Map<String, Object> hit(Map<String, Object> spot, double confidence) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("location", spot.get("location"));
        out.put("address", spot.get("address"));
        out.put("latitude", spot.get("latitude"));
        out.put("longitude", spot.get("longitude"));
        out.put("confidence", confidence);
        return out;
    }

    private String str(Object v, String def) {
        return v == null || String.valueOf(v).isBlank() ? def : String.valueOf(v).trim();
    }

    /** 坐标校验：空值放行，有值必须落在合法区间并按 7 位小数入库 */
    private Object coord(Object v, double min, double max) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        try {
            double d = Double.parseDouble(String.valueOf(v));
            if (!Double.isFinite(d) || d < min || d > max) throw error("坐标超出范围");
            return Math.round(d * 1e7) / 1e7;
        } catch (NumberFormatException e) {
            throw error("坐标格式不正确");
        }
    }

    private boolean truthy(Object v) {
        if (v == null) return false;
        String s = String.valueOf(v).trim();
        return "1".equals(s) || "true".equalsIgnoreCase(s) || "on".equalsIgnoreCase(s);
    }

    private com.zuzuxia.common.BizException error(String message) {
        return new com.zuzuxia.common.BizException(com.zuzuxia.common.ResultCode.PARAM_ERROR, message);
    }
}
