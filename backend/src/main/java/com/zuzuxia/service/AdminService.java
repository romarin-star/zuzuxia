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
    public Map<String,Object> users(Map<String,String>q){var args=new ArrayList<Object>();String from="from user where 1=1";if(q.containsKey("keyword")&&!q.get("keyword").isBlank()){from+=" and (username like ? or nickname like ?)";args.add("%"+q.get("keyword")+"%");args.add(args.getFirst());}return db.page("id,username,nickname,phone,role,status,credit_score,balance,frozen_balance,created_at",from,args,Integer.parseInt(q.getOrDefault("page","1")),Integer.parseInt(q.getOrDefault("size","10")),"id desc");}
    /** 实名审核列表（默认待审核；证件号在接口层脱敏输出） */
    public Map<String,Object> realnames(Map<String,String>q){
        var args=new ArrayList<Object>();
        String from="from user where 1=1";
        String status=q.getOrDefault("status","PENDING");
        if(!"ALL".equals(status)){from+=" and realname_status=?";args.add(status);}
        if(q.containsKey("keyword")&&!q.get("keyword").isBlank()){from+=" and (username like ? or nickname like ?)";args.add("%"+q.get("keyword")+"%");args.add(args.getLast());}
        var page=db.page("id,username,nickname,real_name,id_card,realname_status,realname_reason,realname_at,created_at",from,args,Integer.parseInt(q.getOrDefault("page","1")),Integer.parseInt(q.getOrDefault("size","10")),"id desc");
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
    public void delist(long id,boolean delisted){require(db.update("update item set status=? where id=?",delisted?"DELISTED":"ON_SHELF",id)==1,ITEM_NOT_FOUND);}
    public List<Map<String,Object>> categories(){return db.rows("select * from category order by sort,id");}
    public Map<String,Object> category(Long id,Map<String,Object>b){String name=text(b,"name",1,50),status=b.getOrDefault("status","ENABLED").toString();require(Set.of("ENABLED","DISABLED").contains(status),PARAM_ERROR);int sort=Integer.parseInt(b.getOrDefault("sort",0).toString());String icon=text(b,"icon",0,255);if(id==null)id=db.insert("insert into category(name,sort,icon,status) values(?,?,?,?)",name,sort,icon,status);else require(db.update("update category set name=?,sort=?,icon=?,status=? where id=?",name,sort,icon,status,id)==1,NOT_FOUND);return Map.of("id",id);}
    @Transactional public void deleteCategory(long id){db.one("select id from category where id=? for update",id);require(db.count("select count(*) from item where category_id=?",id)==0,CONFLICT);require(db.update("delete from category where id=?",id)==1,NOT_FOUND);}
    public Map<String,Object> stats(){var out=new LinkedHashMap<String,Object>();out.put("userCount",db.count("select count(*) from user"));out.put("itemCount",db.count("select count(*) from item"));out.put("orderCount",db.count("select count(*) from orders"));out.put("activeOrderCount",db.count("select count(*) from orders where status in ('PENDING','RESERVED','PAID','RENTING','RETURNING','OVERDUE','DISPUTED')"));out.put("totalRentAmount",db.one("select coalesce(sum(rent_amount),0) amount from orders where status='FINISHED'").get("amount"));out.put("ordersByStatus",db.rows("select status,count(*) count from orders group by status"));return out;}
}
