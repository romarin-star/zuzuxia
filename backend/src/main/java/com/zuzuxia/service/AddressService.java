package com.zuzuxia.service;

import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.springframework.stereotype.Service;

import java.util.*;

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

    public List<Map<String, Object>> list() {
        return db.rows("select id,label,address,location,latitude,longitude,created_at from user_address where user_id=? order by created_at desc",
                UserContext.requireUserId());
    }

    public Map<String, Object> save(Map<String, Object> b) {
        long uid = UserContext.requireUserId();
        String label = str(b.get("label"), "常用地址");
        String address = str(b.get("address"), "");
        String location = str(b.get("location"), "");
        Object lat = b.get("latitude"), lng = b.get("longitude");
        if (lat == null || lng == null || address.isBlank())
            throw new com.zuzuxia.common.BizException(com.zuzuxia.common.ResultCode.PARAM_ERROR, "地址和坐标不能为空");
        // 同一个人同一个地址只留一条
        db.update("delete from user_address where user_id=? and address=?", uid, address);
        long id = db.insert("insert into user_address(user_id,label,address,location,latitude,longitude) values(?,?,?,?,?,?)",
                uid, label, address, location, lat, lng);
        return db.one("select id,label,address,location,latitude,longitude from user_address where id=?", id);
    }

    public void delete(long id) {
        db.update("delete from user_address where id=? and user_id=?", id, UserContext.requireUserId());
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
}
