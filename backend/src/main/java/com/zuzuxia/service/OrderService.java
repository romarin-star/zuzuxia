package com.zuzuxia.service;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static com.zuzuxia.service.Inputs.*;
import static com.zuzuxia.common.ResultCode.*;
@Service
public class OrderService {
    private final Database db;private final WalletService wallet;public OrderService(Database db,WalletService wallet){this.db=db;this.wallet=wallet;}
    public Map<String,Object> raw(long id){var o=db.one("select * from orders where id=?",id);require(o!=null,ORDER_NOT_FOUND);return o;}
    public Map<String,Object> lock(long id){var before=raw(id);db.one("select id from item where id=? for update",before.get("itemId"));return db.one("select * from orders where id=? for update",id);}
    public Map<String,Object> detail(long id){var o=raw(id);long uid=UserContext.requireUserId();require(UserContext.isAdmin()||Objects.equals(uid,o.get("ownerId"))||Objects.equals(uid,o.get("renterId")),NO_PERMISSION_FOR_ORDER);o.put("itemTitle",db.one("select title from item where id=?",o.get("itemId")).get("title"));o.put("reviewed",db.count("select count(*) from review where order_id=? and reviewer_id=?",id,uid)>0);o.put("reviews",db.rows("select r.*,u.nickname reviewer_nickname from review r join user u on u.id=r.reviewer_id where order_id=?",id));return o;}
    public Map<String,Object> list(Map<String,String>q,boolean admin){
        var a=new ArrayList<Object>();String from="from orders o join item i on i.id=o.item_id join user u on u.id=o.renter_id join user v on v.id=o.owner_id where 1=1";
        if(!admin){from+=q.getOrDefault("type","rented").equals("lent")?" and o.owner_id=?":" and o.renter_id=?";a.add(UserContext.requireUserId());}
        if(q.containsKey("status")&&!q.get("status").isBlank()){from+=" and o.status=?";a.add(q.get("status"));}
        return db.page("o.*,i.title item_title,i.cover_image,u.nickname renter_nickname,v.nickname owner_nickname,(o.status='RENTING' and o.end_date<current_date) overdue",from,a,Integer.parseInt(q.getOrDefault("page","1")),Integer.parseInt(q.getOrDefault("size","10")),"o.id desc");
    }
    private void free(Object item,Object start,Object end,long except){require(db.count("select count(*) from orders where item_id=? and id<>? and status in ('RESERVED','RENTING','RETURNING') and start_date<=? and end_date>=?",item,except,end,start)==0,PERIOD_OCCUPIED);}
    @Transactional(isolation=Isolation.READ_COMMITTED) public Map<String,Object> create(Map<String,Object>b){
        long uid=UserContext.requireUserId(),itemId=id(b.get("itemId"));var item=db.one("select * from item where id=? for update",itemId);require(item!=null,ITEM_NOT_FOUND);require(!Objects.equals(uid,item.get("ownerId")),RENT_OWN_ITEM);require("ON_SHELF".equals(item.get("status")),ITEM_OFF_SHELF);
        var start=date(b.get("startDate"));var end=date(b.get("endDate"));long days=ChronoUnit.DAYS.between(start,end)+1;require(days>0&&days<=366,PARAM_ERROR);
        require(db.count("select count(*) from item_available_period where item_id=? and start_date<=? and end_date>=?",itemId,start,end)>0,PERIOD_OCCUPIED);free(itemId,start,end,0);
        require(db.count("select count(*) from orders where item_id=? and renter_id=? and status='PENDING' and start_date<=? and end_date>=?",itemId,uid,end,start)==0,PERIOD_OCCUPIED);
        var rent=decimal(item,"dailyPrice").multiply(BigDecimal.valueOf(days));var deposit=decimal(item,"deposit");var total=rent.add(deposit);money(total,true);
        wallet.lockUsers(uid,uid);var user=db.one("select balance from user where id=?",uid);require(decimal(user,"balance").compareTo(total)>=0,BALANCE_NOT_ENOUGH);
        long id=db.insert("insert into orders(order_no,item_id,owner_id,renter_id,start_date,end_date,days,daily_price,rent_amount,deposit_amount,total_amount,apply_remark) values(?,?,?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID().toString().replace("-",""),itemId,item.get("ownerId"),uid,start,end,days,item.get("dailyPrice"),rent,deposit,total,text(b,"applyRemark",0,255));return detail(id);
    }
    public BigDecimal remaining(Map<String,Object>o){var deducted=db.one("select coalesce(sum(amount),0) amount from wallet_transaction where order_id=? and user_id=? and type='DEPOSIT_DEDUCT'",o.get("id"),o.get("renterId"));return decimal(o,"depositAmount").add(decimal(deducted,"amount"));}
    @Transactional(isolation=Isolation.READ_COMMITTED) public Map<String,Object> action(long id,String action,String reason){
        var o=lock(id);long uid=UserContext.requireUserId(),owner=Inputs.id(o.get("ownerId")),renter=Inputs.id(o.get("renterId"));
        require(Set.of("confirm","reject","cancel","pick","return","finish").contains(action),PARAM_ERROR);
        boolean lender=Set.of("confirm","reject","finish").contains(action);require(uid==(lender?owner:renter),NO_PERMISSION_FOR_ORDER);
        String state=o.get("status").toString();boolean allowed=switch(action){case "confirm","reject"->state.equals("PENDING");case "cancel"->Set.of("PENDING","RESERVED").contains(state);case "pick"->state.equals("RESERVED");case "return"->state.equals("RENTING");case "finish"->state.equals("RETURNING");default->false;};require(allowed,ORDER_STATUS_INVALID);
        wallet.lockUsers(owner,renter);var rent=decimal(o,"rentAmount");var deposit=decimal(o,"depositAmount");var zero=BigDecimal.ZERO;String target;String time;
        switch(action){
            case "confirm"->{require(db.count("select count(*) from item where id=? and status='ON_SHELF'",o.get("itemId"))>0,ITEM_OFF_SHELF);free(o.get("itemId"),o.get("startDate"),o.get("endDate"),id);wallet.change(renter,rent.negate(),zero,"RENT_PAY",id,"租金托管");wallet.change(renter,deposit.negate(),deposit,"DEPOSIT_FREEZE",id,"押金冻结");target="RESERVED";time="confirmed_at";}
            case "cancel"->{if(state.equals("RESERVED")){wallet.change(renter,rent,zero,"RENT_REFUND",id,"取消退租金");wallet.change(renter,deposit,deposit.negate(),"DEPOSIT_REFUND",id,"取消退押金");}target="CANCELLED";time="cancelled_at";}
            case "reject"->{require(reason==null||reason.length()<=255,PARAM_ERROR);db.update("update orders set reject_reason=? where id=?",reason,id);target="REJECTED";time="cancelled_at";}
            case "pick"->{target="RENTING";time="picked_at";}
            case "return"->{target="RETURNING";time="returned_at";}
            case "finish"->{var rest=remaining(o);wallet.change(renter,rest,rest.negate(),"DEPOSIT_REFUND",id,"归还退押金");wallet.change(owner,rent,zero,"RENT_INCOME",id,"租金结算");target="FINISHED";time="finished_at";}
            default->throw new IllegalArgumentException();
        }
        db.update("update orders set status=?,"+time+"=current_timestamp where id=?",target,id);return detail(id);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED) public void deduct(long id,Map<String,Object>b){require(UserContext.isAdmin(),FORBIDDEN);var o=lock(id);require(Set.of("RENTING","RETURNING").contains(o.get("status")),ORDER_STATUS_INVALID);var amount=money(b.get("amount"),false);require(amount.compareTo(remaining(o))<=0,PARAM_ERROR);long renter=Inputs.id(o.get("renterId")),owner=Inputs.id(o.get("ownerId"));wallet.lockUsers(owner,renter);String remark=text(b,"remark",1,240);wallet.change(renter,BigDecimal.ZERO,amount.negate(),"DEPOSIT_DEDUCT",id,remark);wallet.change(owner,amount,BigDecimal.ZERO,"RENT_INCOME",id,"押金赔付："+remark);}
}
