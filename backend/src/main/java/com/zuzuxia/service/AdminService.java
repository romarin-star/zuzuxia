package com.zuzuxia.service;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.zuzuxia.service.Inputs.*;
import static com.zuzuxia.common.ResultCode.*;
@Service
public class AdminService {
    private final Database db;private final NotificationService notify;
    public AdminService(Database db,NotificationService notify){this.db=db;this.notify=notify;}
    public Map<String,Object> users(Map<String,String>q){var args=new ArrayList<Object>();String from="from user where 1=1";if(q.containsKey("keyword")&&!q.get("keyword").isBlank()){from+=" and (username like ? or nickname like ?)";args.add("%"+q.get("keyword")+"%");args.add(args.getFirst());}return db.page("id,username,nickname,avatar,phone,role,status,credit_score,balance,frozen_balance,created_at",from,args,Integer.parseInt(q.getOrDefault("page","1")),Integer.parseInt(q.getOrDefault("size","10")),"id desc");}
    /** 实名审核列表（默认待审核；证件号在接口层脱敏输出） */
    public Map<String,Object> realnames(Map<String,String>q){
        var args=new ArrayList<Object>();
        String from="from user where 1=1";
        String status=q.getOrDefault("status","PENDING");
        if(!"ALL".equals(status)){from+=" and realname_status=?";args.add(status);}
        if(q.containsKey("keyword")&&!q.get("keyword").isBlank()){from+=" and (username like ? or nickname like ?)";args.add("%"+q.get("keyword")+"%");args.add(args.getLast());}
        var page=db.page("id,username,nickname,avatar,real_name,id_card,realname_status,realname_reason,realname_at,created_at",from,args,Integer.parseInt(q.getOrDefault("page","1")),Integer.parseInt(q.getOrDefault("size","10")),"id desc");
        @SuppressWarnings("unchecked")
        var rows=(List<Map<String,Object>>)page.get("list");
        for(var row:rows){
            Object raw=row.get("idCard");
            if(raw!=null){
                String s=String.valueOf(raw).trim();
                row.put("idCard",s.length()<=8?"****":s.substring(0,4)+"**********"+s.substring(s.length()-4));
            }
        }
        return page;
    }

    /** 实名审核：通过或驳回（驳回理由必填） */
    @Transactional public void auditRealname(long id,boolean approved,String reason){
        var u=db.one("select id,nickname,realname_status from user where id=? for update",id);
        require(u!=null,NOT_FOUND);
        require("PENDING".equals(u.get("realnameStatus")),AUDIT_PENDING);
        if(approved){
            db.update("update user set realname_status='APPROVED',realname_reason=null,realname_at=current_timestamp where id=?",id);
            notify.push(id,"REALNAME_AUDIT","实名认证已通过","你的实名信息已通过审核，现在可以发布闲置和租用物品了","USER",id);
        }else{
            require(reason!=null&&!reason.isBlank(),PARAM_ERROR);
            db.update("update user set realname_status='REJECTED',realname_reason=?,realname_at=current_timestamp where id=?",reason.trim(),id);
            notify.push(id,"REALNAME_AUDIT","实名认证未通过","驳回原因：" + reason.trim() + "，请核对后重新提交","USER",id);
        }
    }

    public void ban(long id,boolean banned){require(id!=UserContext.requireUserId(),FORBIDDEN);require(db.update("update user set status=? where id=? and role<>'ADMIN'",banned?"BANNED":"NORMAL",id)==1,FORBIDDEN);}
    @Transactional public void delist(long id,boolean delisted){
        var it=db.one("select id,owner_id,title from item where id=? for update",id);
        require(it!=null,ITEM_NOT_FOUND);
        require(db.update("update item set status=? where id=?",delisted?"DELISTED":"ON_SHELF",id)==1,ITEM_NOT_FOUND);
        long owner=Inputs.id(it.get("ownerId"));
        String title=String.valueOf(it.getOrDefault("title","物品"));
        if(delisted){
            notify.push(owner,"ITEM_AUDIT","物品已被违规下架","「"+title+"」已被管理员违规下架，如需重新上架请前往「我的发布」修改或重新发起审核","ITEM",id);
        }else{
            notify.push(owner,"ITEM_AUDIT","物品已恢复上架","「"+title+"」已被管理员恢复上架，现已重新展示在物品大厅","ITEM",id);
        }
    }
    public List<Map<String,Object>> categories(){return db.rows("select * from category order by sort,id");}
    public Map<String,Object> category(Long id,Map<String,Object>b){String name=text(b,"name",1,50),status=b.getOrDefault("status","ENABLED").toString();require(Set.of("ENABLED","DISABLED").contains(status),PARAM_ERROR);int sort=Integer.parseInt(b.getOrDefault("sort",0).toString());String icon=text(b,"icon",0,255);if(id==null)id=db.insert("insert into category(name,sort,icon,status) values(?,?,?,?)",name,sort,icon,status);else require(db.update("update category set name=?,sort=?,icon=?,status=? where id=?",name,sort,icon,status,id)==1,NOT_FOUND);return Map.of("id",id);}
    @Transactional public void deleteCategory(long id){db.one("select id from category where id=? for update",id);require(db.count("select count(*) from item where category_id=?",id)==0,CONFLICT);require(db.update("delete from category where id=?",id)==1,NOT_FOUND);}
    public Map<String,Object> stats(){
        var out=new LinkedHashMap<String,Object>();
        String validItemFrom="from item i join user u on u.id=i.owner_id join category c on c.id=i.category_id";
        String validOrderFrom="from orders o join item i on i.id=o.item_id join user u on u.id=o.renter_id join user v on v.id=o.owner_id";
        out.put("userCount",db.count("select count(*) from user"));
        out.put("verifiedUserCount",db.count("select count(*) from user where realname_status='APPROVED'"));
        out.put("avgCreditScore",db.one("select coalesce(round(avg(credit_score),1),80) score from user where status='NORMAL'").get("score"));
        out.put("itemCount",db.count("select count(*) "+validItemFrom));
        out.put("onShelfItemCount",db.count("select count(*) "+validItemFrom+" where i.status='ON_SHELF'"));
        out.put("pendingItemCount",db.count("select count(*) "+validItemFrom+" where i.status='PENDING_REVIEW'"));
        out.put("orderCount",db.count("select count(*) "+validOrderFrom));
        out.put("finishedOrderCount",db.count("select count(*) "+validOrderFrom+" where o.status='FINISHED'"));
        out.put("activeOrderCount",db.count("select count(*) "+validOrderFrom+" where o.status in ('PENDING','RESERVED','PAID','RENTING','RETURNING','OVERDUE','DISPUTED')"));
        out.put("overdueOrderCount",db.count("select count(*) "+validOrderFrom+" where o.status='OVERDUE' or (o.status='RENTING' and o.end_date<current_date)"));
        out.put("totalRentAmount",db.one("select coalesce(sum(o.rent_amount),0) amount "+validOrderFrom+" where o.status='FINISHED'").get("amount"));
        out.put("activeRentAmount",db.one("select coalesce(sum(o.rent_amount),0) amount "+validOrderFrom+" where o.status in ('PAID','RENTING','RETURNING','OVERDUE','DISPUTED')").get("amount"));
        out.put("frozenDepositTotal",db.one("select coalesce(sum(frozen_balance),0) amount from user").get("amount"));
        out.put("ordersByStatus",db.rows("select o.status,count(*) count "+validOrderFrom+" group by o.status"));

        // 近 14 天订单量与租金趋势（补齐空日期，确保折线图连续无断点）
        java.time.LocalDate today = java.time.LocalDate.now();
        java.time.LocalDate startDay = today.minusDays(13);
        var rawTrend = db.rows(
                "select date_format(o.created_at, '%Y-%m-%d') day_key, count(*) order_count, coalesce(sum(o.rent_amount),0) rent_sum "
                        + validOrderFrom + " where o.created_at >= ? group by day_key order by day_key asc",
                startDay.atStartOfDay());
        Map<String, Map<String, Object>> trendByDay = new HashMap<>();
        for (var r : rawTrend) {
            trendByDay.put(String.valueOf(r.get("dayKey")), r);
        }
        List<Map<String, Object>> dailyTrend = new ArrayList<>(14);
        for (int i = 0; i < 14; i++) {
            java.time.LocalDate d = startDay.plusDays(i);
            String key = d.toString();
            Map<String, Object> hit = trendByDay.get(key);
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("date", key);
            pt.put("label", key.substring(5).replace('-', '/'));
            pt.put("orders", hit == null ? 0 : ((Number) hit.get("orderCount")).longValue());
            pt.put("amount", hit == null ? 0 : hit.get("rentSum"));
            dailyTrend.add(pt);
        }
        out.put("dailyTrend", dailyTrend);

        // 品类在架库存与关联订单分布（仅统计关联用户有效的物品与订单）
        out.put("categoryStats", db.rows("""
                select c.id, c.name,
                       count(distinct case when i.status='ON_SHELF' then i.id end) on_shelf_count,
                       count(distinct i.id) item_count,
                       count(distinct o.id) order_count
                  from category c
                  left join item i on i.category_id=c.id and exists (select 1 from user iu where iu.id=i.owner_id)
                  left join orders o on o.item_id=i.id
                       and exists (select 1 from user ru where ru.id=o.renter_id)
                       and exists (select 1 from user ou where ou.id=o.owner_id)
                 group by c.id, c.name
                 order by item_count desc, order_count desc, c.sort asc
                """));
        return out;
    }
}
