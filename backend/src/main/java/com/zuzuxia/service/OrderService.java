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
    private final Database db;private final WalletService wallet;private final CreditService credit;private final NotificationService notify;private final UserService users;
    public OrderService(Database db,WalletService wallet,CreditService credit,NotificationService notify,UserService users){this.db=db;this.wallet=wallet;this.credit=credit;this.notify=notify;this.users=users;}
    public Map<String,Object> raw(long id){var o=db.one("select * from orders where id=?",id);require(o!=null,ORDER_NOT_FOUND);return o;}
    public Map<String,Object> lock(long id){var before=raw(id);db.one("select id from item where id=? for update",before.get("itemId"));return db.one("select * from orders where id=? for update",id);}
    public Map<String,Object> detail(long id){var o=raw(id);long uid=UserContext.requireUserId();require(UserContext.isAdmin()||Objects.equals(uid,o.get("ownerId"))||Objects.equals(uid,o.get("renterId")),NO_PERMISSION_FOR_ORDER);var it=db.one("select title,location,address,latitude,longitude from item where id=?",o.get("itemId"));
        o.put("itemTitle",it.get("title"));o.put("itemLocation",it.get("location"));o.put("itemAddress",it.get("address"));
        o.put("itemLatitude",it.get("latitude"));o.put("itemLongitude",it.get("longitude"));o.put("reviewed",db.count("select count(*) from review where order_id=? and reviewer_id=?",id,uid)>0);o.put("reviews",db.rows("select r.*,u.nickname reviewer_nickname from review r join user u on u.id=r.reviewer_id where order_id=?",id));return o;}
    public Map<String,Object> list(Map<String,String>q,boolean admin){
        var a=new ArrayList<Object>();String from="from orders o join item i on i.id=o.item_id join user u on u.id=o.renter_id join user v on v.id=o.owner_id where 1=1";
        if(!admin){from+=q.getOrDefault("type","rented").equals("lent")?" and o.owner_id=?":" and o.renter_id=?";a.add(UserContext.requireUserId());}
        if(q.containsKey("status")&&!q.get("status").isBlank()){from+=" and o.status=?";a.add(q.get("status"));}
        long viewer=admin?0:UserContext.requireUserId();
        String cols="o.*,i.title item_title,i.cover_image,u.nickname renter_nickname,v.nickname owner_nickname,"
            +"(o.status='OVERDUE' or (o.status='RENTING' and o.end_date<current_date)) overdue,"
            +"(select count(*) from review r where r.order_id=o.id and r.reviewer_id="+viewer+") reviewed";
        return db.page(cols,from,a,Integer.parseInt(q.getOrDefault("page","1")),Integer.parseInt(q.getOrDefault("size","10")),"o.id desc");
    }
    /** 占用时段的订单状态：已同意、待交付、租赁中、待验收、已逾期、争议中 */
    private static final String OCCUPYING="('RESERVED','PAID','RENTING','RETURNING','OVERDUE','DISPUTED')";
    private void free(Object item,Object start,Object end,long except){require(db.count("select count(*) from orders where item_id=? and id<>? and status in "+OCCUPYING+" and start_date<=? and end_date>=?",item,except,end,start)==0,PERIOD_OCCUPIED);}
    @Transactional(isolation=Isolation.READ_COMMITTED) public Map<String,Object> create(Map<String,Object>b){
        long uid=UserContext.requireUserId();users.requireRealname(uid);credit.requireUsable(uid);long itemId=id(b.get("itemId"));var item=db.one("select * from item where id=? for update",itemId);require(item!=null,ITEM_NOT_FOUND);require(!Objects.equals(uid,item.get("ownerId")),RENT_OWN_ITEM);require("ON_SHELF".equals(item.get("status")),ITEM_OFF_SHELF);
        var start=date(b.get("startDate"));var end=date(b.get("endDate"));long days=ChronoUnit.DAYS.between(start,end)+1;require(days>0&&days<=366,PARAM_ERROR);
        require(db.count("select count(*) from item_available_period where item_id=? and start_date<=? and end_date>=?",itemId,start,end)>0,PERIOD_OCCUPIED);free(itemId,start,end,0);
        require(db.count("select count(*) from orders where item_id=? and renter_id=? and status='PENDING' and start_date<=? and end_date>=?",itemId,uid,end,start)==0,PERIOD_OCCUPIED);
        var rent=decimal(item,"dailyPrice").multiply(BigDecimal.valueOf(days));var deposit=decimal(item,"deposit");var total=rent.add(deposit);money(total,true);
        wallet.lockUsers(uid,uid);var user=db.one("select balance from user where id=?",uid);require(decimal(user,"balance").compareTo(total)>=0,BALANCE_NOT_ENOUGH);
        long id=db.insert("insert into orders(order_no,item_id,owner_id,renter_id,start_date,end_date,days,daily_price,rent_amount,deposit_amount,total_amount,apply_remark) values(?,?,?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID().toString().replace("-",""),itemId,item.get("ownerId"),uid,start,end,days,item.get("dailyPrice"),rent,deposit,total,text(b,"applyRemark",0,255));
        notify.push(Inputs.id(item.get("ownerId")),"ORDER_APPLY","收到新的租借申请","有人申请租用「"+item.get("title")+"」，请尽快处理","ORDER",id);
        return detail(id);
    }
    public BigDecimal remaining(Map<String,Object>o){var deducted=db.one("select coalesce(sum(amount),0) amount from wallet_transaction where order_id=? and user_id=? and type='DEPOSIT_DEDUCT'",o.get("id"),o.get("renterId"));return decimal(o,"depositAmount").add(decimal(deducted,"amount"));}
    @Transactional(isolation=Isolation.READ_COMMITTED) public Map<String,Object> action(long id,String action,String reason){
        var o=lock(id);long uid=UserContext.requireUserId(),owner=Inputs.id(o.get("ownerId")),renter=Inputs.id(o.get("renterId"));
        require(Set.of("confirm","reject","cancel","pay","pick","return","finish","dispute").contains(action),PARAM_ERROR);
        if("dispute".equals(action)){require(uid==owner||uid==renter,NO_PERMISSION_FOR_ORDER);}
        else {boolean lender=Set.of("confirm","reject","finish").contains(action);require(uid==(lender?owner:renter),NO_PERMISSION_FOR_ORDER);}
        String state=o.get("status").toString();
        boolean allowed=switch(action){
            case "confirm","reject"->state.equals("PENDING");
            case "pay"->state.equals("RESERVED");
            case "cancel"->Set.of("PENDING","RESERVED","PAID").contains(state);
            case "pick"->state.equals("PAID");
            case "return"->Set.of("RENTING","OVERDUE").contains(state);
            case "finish"->state.equals("RETURNING");
            case "dispute"->state.equals("RETURNING");
            default->false;
        };
        require(allowed,ORDER_STATUS_INVALID);
        wallet.lockUsers(owner,renter);var rent=decimal(o,"rentAmount");var deposit=decimal(o,"depositAmount");var zero=BigDecimal.ZERO;String target;String time;
        switch(action){
            // 同意：只冻结押金，不动租金（租金在支付环节扣）
            case "confirm"->{require(db.count("select count(*) from item where id=? and status='ON_SHELF'",o.get("itemId"))>0,ITEM_OFF_SHELF);free(o.get("itemId"),o.get("startDate"),o.get("endDate"),id);wallet.change(renter,deposit.negate(),deposit,"DEPOSIT_FREEZE",id,"押金冻结");target="RESERVED";time="confirmed_at";}
            // 支付：扣租金进入托管，订单进入待交付
            case "pay"->{wallet.change(renter,rent.negate(),zero,"RENT_PAY",id,"租金托管");target="PAID";time="paid_at";}
            case "cancel"->{
                if(state.equals("PAID")){wallet.change(renter,rent,zero,"RENT_REFUND",id,"取消退租金");wallet.change(renter,deposit,deposit.negate(),"DEPOSIT_REFUND",id,"取消退押金");credit.change(renter,-3,"单方取消已支付订单","ORDER",id);}
                else if(state.equals("RESERVED")){wallet.change(renter,deposit,deposit.negate(),"DEPOSIT_REFUND",id,"取消退押金");}
                db.update("update orders set cancel_reason=? where id=?",reason==null||reason.isBlank()?"租用人主动取消":reason,id);
                target="CANCELLED";time="cancelled_at";
            }
            case "reject"->{require(reason==null||reason.length()<=255,PARAM_ERROR);db.update("update orders set reject_reason=? where id=?",reason,id);target="REJECTED";time="cancelled_at";}
            case "pick"->{target="RENTING";time="picked_at";}
            case "return"->{target="RETURNING";time="returned_at";}
            case "finish"->{var rest=remaining(o);wallet.change(renter,rest,rest.negate(),"DEPOSIT_REFUND",id,"归还退押金");wallet.change(owner,rent,zero,"RENT_INCOME",id,"租金结算");target="FINISHED";time="finished_at";}
            // 登记损坏/争议：押金保持冻结，等待管理员裁定
            case "dispute"->{require(reason!=null&&!reason.isBlank()&&reason.length()<=255,PARAM_ERROR);db.update("update orders set dispute_reason=? where id=?",reason,id);target="DISPUTED";time="dispute_at";}
            default->throw new IllegalArgumentException();
        }
        db.update("update orders set status=?,"+time+"=current_timestamp where id=?",target,id);
        notifyByStatus(target,id,uid,owner,renter,reason);
        return detail(id);
    }

    /** 状态变更后的站内通知：只发给需要行动的那一方 */
    private void notifyByStatus(String status,long orderId,long actor,long owner,long renter,String reason){
        String title=db.one("select title from item where id=(select item_id from orders where id=?)",orderId).get("title").toString();
        switch(status){
            case "RESERVED"->notify.push(renter,"ORDER_APPROVED","申请已通过","「"+title+"」的出租人已同意，请在 2 小时内完成支付","ORDER",orderId);
            case "REJECTED"->notify.push(renter,"ORDER_REJECTED","申请被拒绝","「"+title+"」的申请被拒绝"+(reason==null||reason.isBlank()?"":"："+reason),"ORDER",orderId);
            case "PAID"->notify.push(owner,"ORDER_PAID","对方已支付","「"+title+"」已支付，请按约定时间交付物品","ORDER",orderId);
            case "CANCELLED"->notify.push(actor==renter?owner:renter,"ORDER_CANCELLED","订单已取消","「"+title+"」的订单已取消"+(reason==null||reason.isBlank()?"":"："+reason),"ORDER",orderId);
            case "RENTING"->notify.push(owner,"ORDER_PICKED","对方已取件","「"+title+"」已交付，租期开始计算","ORDER",orderId);
            case "RETURNING"->notify.push(owner,"ORDER_RETURNED","对方已归还","「"+title+"」已归还，请在 48 小时内验收","ORDER",orderId);
            case "FINISHED"->{
                notify.push(owner,"ORDER_FINISHED","订单已完成","「"+title+"」已完成，押金已结算","ORDER",orderId);
                notify.push(renter,"ORDER_FINISHED","订单已完成","「"+title+"」已完成，可以给对方评价了","ORDER",orderId);
            }
            case "DISPUTED"->notify.push(actor==renter?owner:renter,"ORDER_DISPUTE","订单进入争议","「"+title+"」已进入争议处理"+(reason==null||reason.isBlank()?"":"："+reason),"ORDER",orderId);
            default->{}
        }
    }
    @Transactional(isolation=Isolation.READ_COMMITTED) public void deduct(long id,Map<String,Object>b){require(UserContext.isAdmin(),FORBIDDEN);var o=lock(id);require(Set.of("RENTING","RETURNING","OVERDUE","DISPUTED").contains(o.get("status")),ORDER_STATUS_INVALID);var amount=money(b.get("amount"),false);require(amount.compareTo(remaining(o))<=0,PARAM_ERROR);long renter=Inputs.id(o.get("renterId")),owner=Inputs.id(o.get("ownerId"));wallet.lockUsers(owner,renter);String remark=text(b,"remark",1,240);wallet.change(renter,BigDecimal.ZERO,amount.negate(),"DEPOSIT_DEDUCT",id,remark);wallet.change(owner,amount,BigDecimal.ZERO,"RENT_INCOME",id,"押金赔付："+remark);}
}
