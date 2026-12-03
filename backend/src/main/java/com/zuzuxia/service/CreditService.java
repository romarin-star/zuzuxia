package com.zuzuxia.service;

import com.zuzuxia.common.ResultCode;
import com.zuzuxia.mapper.Database;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static com.zuzuxia.service.Inputs.require;

/**
 * 信用分（规格要求：0–100，初始 80；≥90 优秀、80–89 良好、60–79 一般、<60 受限）。
 *
 * 所有扣分都要落 credit_log，用户本人可查明细；低于 60 分限制发布与申请。
 */
@Service
public class CreditService {

    public static final int INITIAL = 80;
    public static final int RESTRICT = 60;
    public static final int MAX = 100;

    private final Database db;

    public CreditService(Database db) {
        this.db = db;
    }

    public int score(long uid) {
        var row = db.one("select credit_score from user where id=?", uid);
        return row == null ? INITIAL : ((Number) row.get("creditScore")).intValue();
    }

    public boolean restricted(long uid) {
        return score(uid) < RESTRICT;
    }

    /** 受限账号不允许发布物品与发起申请 */
    public void requireUsable(long uid) {
        require(!restricted(uid), ResultCode.CREDIT_RESTRICTED);
    }

    /**
     * 变更信用分并留明细。调用方需在事务内执行，保证 for update 生效。
     */
    @Transactional
    public int change(long uid, int delta, String reason, String refType, Long refId) {
        if (delta == 0) return score(uid);
        var row = db.one("select credit_score from user where id=? for update", uid);
        if (row == null) return INITIAL;
        int before = ((Number) row.get("creditScore")).intValue();
        int after = Math.max(0, Math.min(MAX, before + delta));
        if (after == before) return before;
        db.update("update user set credit_score=? where id=?", after, uid);
        db.update("insert into credit_log(user_id,delta,before_score,after_score,reason,ref_type,ref_id) values(?,?,?,?,?,?,?)",
            uid, after - before, before, after, reason, refType, refId);
        return after;
    }

    /** 逾期扣分：≤24h −2、24–72h −5、>72h −10 */
    public int overdueDelta(long hours) {
        if (hours <= 24) return -2;
        if (hours <= 72) return -5;
        return -10;
    }

    public Map<String, Object> logs(long uid, int page, int size) {
        return db.page("*", "from credit_log where user_id=?", List.of(uid), page, size, "id desc");
    }

    /** 等级文案，前端也有同名映射，保持口径一致 */
    public String level(int score) {
        if (score >= 90) return "优秀";
        if (score >= 80) return "良好";
        if (score >= 60) return "一般";
        return "受限";
    }
}
