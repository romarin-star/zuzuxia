package com.zuzuxia.service;
import com.zuzuxia.common.BizException;
import com.zuzuxia.chat.domain.MessageType;
import com.zuzuxia.chat.service.ChatService;
import com.zuzuxia.chat.service.ContractService;
import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static com.zuzuxia.service.Inputs.*;
import static com.zuzuxia.common.ResultCode.*;

@Service
public class OrderService {
    private static final Set<String> VALID_STATUSES = Set.of(
            "PENDING","REJECTED","CANCELLED","RESERVED","PAID","RENTING","RETURNING","OVERDUE","DISPUTED","FINISHED");
    private final Database db;
    private final WalletService wallet;
    private final CreditService credit;
    private final NotificationService notify;
    private final UserService users;
    private final ContractService contract;
    private final ChatService chat;
    private final PushService push;
    private final AddressService addresses;

    public OrderService(Database db, WalletService wallet, CreditService credit, NotificationService notify,
                        UserService users, ContractService contract, ChatService chat, PushService push,
                        AddressService addresses) {
        this.db = db;
        this.wallet = wallet;
        this.credit = credit;
        this.notify = notify;
        this.users = users;
        this.contract = contract;
        this.chat = chat;
        this.push = push;
        this.addresses = addresses;
    }

    public Map<String,Object> raw(long id){var o=db.one("select * from orders where id=?",id);require(o!=null,ORDER_NOT_FOUND);return o;}
    public Map<String,Object> lock(long id){var before=raw(id);db.one("select id from item where id=? for update",before.get("itemId"));return db.one("select * from orders where id=? for update",id);}

    public Map<String,Object> detail(long id){
        var o=raw(id);long uid=UserContext.requireUserId();
        require(UserContext.isAdmin()||Objects.equals(uid,o.get("ownerId"))||Objects.equals(uid,o.get("renterId")),NO_PERMISSION_FOR_ORDER);
        var it=db.one("""
                select i.title,i.location,i.address,i.latitude,i.longitude,i.category_id,c.name category_name,
                       coalesce(nullif(i.cover_image,''),(select im.url from item_image im where im.item_id=i.id order by im.sort asc,im.id asc limit 1)) item_first_image
                  from item i left join category c on c.id=i.category_id where i.id=?
                """,o.get("itemId"));
        if(it!=null){
            o.put("itemTitle",it.get("title"));o.put("itemLocation",it.get("location"));o.put("itemAddress",it.get("address"));
            o.put("itemLatitude",it.get("latitude"));o.put("itemLongitude",it.get("longitude"));
            o.put("itemCategoryId",it.get("categoryId"));
            o.put("itemCategoryName",it.get("categoryName"));o.put("itemFirstImage",it.get("itemFirstImage"));
        }
        var ownerRow=db.one("select nickname,avatar,phone from user where id=?",o.get("ownerId"));
        var renterRow=db.one("select nickname,avatar,phone from user where id=?",o.get("renterId"));
        if(ownerRow!=null){o.put("ownerNickname",ownerRow.get("nickname"));o.put("ownerAvatar",ownerRow.get("avatar"));o.put("ownerPhone",ownerRow.get("phone"));}
        if(renterRow!=null){o.put("renterNickname",renterRow.get("nickname"));o.put("renterAvatar",renterRow.get("avatar"));o.put("renterPhone",renterRow.get("phone"));}
        enrichPickupDisplay(o, ownerRow);
        if(o.get("depositAmount")!=null){
            BigDecimal depositAmt = decimal(o,"depositAmount");
            BigDecimal rem = remaining(o).max(BigDecimal.ZERO);
            BigDecimal deductedAmt = depositAmt.subtract(rem).max(BigDecimal.ZERO);
            o.put("remainingDeposit", rem);
            o.put("deductedAmount", deductedAmt);
            List<Map<String,Object>> logs = db.rows("select id,abs(amount) amount,remark,created_at from wallet_transaction where order_id=? and user_id=? and type='DEPOSIT_DEDUCT' order by id desc", id, o.get("renterId"));
            o.put("deductionLogs", logs == null ? List.of() : logs);
        }
        o.put("reviewed",db.count("select count(*) from review where order_id=? and reviewer_id=?",id,uid)>0);
        o.put("reviews",db.rows("select r.*,u.nickname reviewer_nickname,u.avatar reviewer_avatar from review r join user u on u.id=r.reviewer_id where order_id=?",id));
        return o;
    }

    public Map<String,Object> list(Map<String,String>q,boolean admin){
        var a=new ArrayList<Object>();
        String from="from orders o join item i on i.id=o.item_id left join category c on c.id=i.category_id join user u on u.id=o.renter_id join user v on v.id=o.owner_id where 1=1";
        if(!admin){from+=q.getOrDefault("type","rented").equals("lent")?" and o.owner_id=?":" and o.renter_id=?";a.add(UserContext.requireUserId());}
        if(q.containsKey("status")&&!q.get("status").isBlank()){
            String[] parts=q.get("status").split(",");
            List<String> valid=new ArrayList<>();
            for(String p:parts){String s=p.trim().toUpperCase(Locale.ROOT);if(VALID_STATUSES.contains(s))valid.add(s);}
            if(!valid.isEmpty()){
                from+=" and o.status in ("+String.join(",",Collections.nCopies(valid.size(),"?"))+")";
                a.addAll(valid);
            }
        }
        if("true".equalsIgnoreCase(q.get("disputedOnly"))){
            from+=" and (o.status='DISPUTED' or (o.dispute_reason is not null and o.dispute_reason <> ''))";
        }
        if(q.containsKey("keyword")&&!q.get("keyword").isBlank()){
            String like="%"+q.get("keyword").trim()+"%";
            from+=" and (i.title like ? or o.order_no like ?)";
            a.add(like);a.add(like);
        }
        long viewer=admin?0:UserContext.requireUserId();
        String cols="o.*,i.title item_title,i.cover_image,i.location item_location,i.address item_address,i.category_id item_category_id,c.name item_category_name,"
            +"coalesce(nullif(i.cover_image,''),(select im.url from item_image im where im.item_id=i.id order by im.sort asc,im.id asc limit 1)) item_first_image,"
            +"u.nickname renter_nickname,u.avatar renter_avatar,v.nickname owner_nickname,v.avatar owner_avatar,"
            +"(o.status='OVERDUE' or (o.status='RENTING' and o.end_date<current_date)) overdue,"
            +"coalesce((select sum(abs(wt.amount)) from wallet_transaction wt where wt.order_id=o.id and wt.user_id=o.renter_id and wt.type='DEPOSIT_DEDUCT'),0) deducted_amount,"
            +"(select count(*) from review r where r.order_id=o.id and r.reviewer_id="+viewer+") reviewed";
        var page=db.page(cols,from,a,Integer.parseInt(q.getOrDefault("page","1")),Integer.parseInt(q.getOrDefault("size","10")),"o.id desc");
        @SuppressWarnings("unchecked")
        var rows=(List<Map<String,Object>>)page.get("list");
        for(var row:rows){
            Object rev=row.get("reviewed");
            if(rev instanceof Number n) row.put("reviewed", n.longValue()>0);
            enrichPickupDisplay(row, null);
        }
        return page;
    }

    /** 仅统计关联物品、租用人、出租人均存在的有效订单，确保 summary() 与 list() 口径严格一致 */
    private static final String VALID_ORDER_JOIN =
            "from orders o join item i on i.id=o.item_id join user u on u.id=o.renter_id join user v on v.id=o.owner_id";

    /** 各状态订单计数，用于订单中心标签页徽章 */
    public Map<String,Object> summary(String type){
        long uid=UserContext.requireUserId();
        String col="lent".equals(type)?"o.owner_id":"o.renter_id";
        List<Map<String,Object>> rows=db.rows("select o.status,count(*) cnt "+VALID_ORDER_JOIN+" where "+col+"=? group by o.status",uid);
        Map<String,Long> counts=new LinkedHashMap<>();
        long all=0;
        for(var r:rows){
            long c=((Number)r.get("cnt")).longValue();
            counts.put(String.valueOf(r.get("status")),c);
            all+=c;
        }
        long rentedTotal=db.count("select count(*) "+VALID_ORDER_JOIN+" where o.renter_id=?",uid);
        long lentTotal=db.count("select count(*) "+VALID_ORDER_JOIN+" where o.owner_id=?",uid);
        long disputeTotal=db.count("select count(*) "+VALID_ORDER_JOIN+" where "+col+"=? and (o.status='DISPUTED' or (o.dispute_reason is not null and o.dispute_reason <> ''))",uid);
        Map<String,Object> res=new LinkedHashMap<>();
        res.put("all",all);
        res.put("counts",counts);
        res.put("rentedTotal",rentedTotal);
        res.put("lentTotal",lentTotal);
        res.put("disputeTotal",disputeTotal);
        return res;
    }

    /** 占用物品的订单状态：一旦下单即锁定物品，其他用户不可浏览与再租 */
    private static final String OCCUPYING="('PENDING','RESERVED','PAID','RENTING','RETURNING','OVERDUE','DISPUTED')";
    private void free(Object item,Object start,Object end,long except){require(db.count("select count(*) from orders where item_id=? and id<>? and status in "+OCCUPYING+" and start_date<=? and end_date>=?",item,except,end,start)==0,PERIOD_OCCUPIED);}

    @Transactional(isolation=Isolation.READ_COMMITTED) public Map<String,Object> create(Map<String,Object>b){
        long uid=UserContext.requireUserId();users.requireRealname(uid);credit.requireUsable(uid);
        long itemId=id(b.get("itemId"));
        var item=db.one("select * from item where id=? for update",itemId);
        require(item!=null,ITEM_NOT_FOUND);
        long ownerId=id(item.get("ownerId"));
        // 严格禁止租用自己的物品
        require(uid!=ownerId,RENT_OWN_ITEM);
        require("ON_SHELF".equals(item.get("status")),ITEM_OFF_SHELF);
        // 已有进行中订单的物品不允许其他用户再下单
        require(db.count("select count(*) from orders where item_id=? and status in "+OCCUPYING,itemId)==0,PERIOD_OCCUPIED);
        var start=date(b.get("startDate"));var end=date(b.get("endDate"));long days=ChronoUnit.DAYS.between(start,end)+1;
        require(!start.isBefore(LocalDate.now())&&days>0&&days<=366,PARAM_ERROR);
        boolean allTimeRentable = ItemService.toBool(item.get("allTimeRentable"));
        if (!allTimeRentable) {
            require(db.count("select count(*) from item_available_period where item_id=? and start_date<=? and end_date>=?",itemId,start,end)>0,PERIOD_OCCUPIED);
        }
        free(itemId,start,end,0);
        var rent=decimal(item,"dailyPrice").multiply(BigDecimal.valueOf(days));var deposit=decimal(item,"deposit");var total=rent.add(deposit);money(total,true);
        wallet.lockUsers(ownerId,uid);var user=db.one("select balance from user where id=?",uid);require(decimal(user,"balance").compareTo(total)>=0,BALANCE_NOT_ENOUGH);

        // 校验同城并自动快照出租方的默认地址作为取货地址
        Map<String, Object> ownerUser = db.one("select nickname,phone from user where id=?", ownerId);
        Map<String, Object> ownerAddr = addresses.findDefaultForUser(ownerId);
        String itemCity = trimToNull(item.get("city"));
        if (itemCity == null && ownerAddr != null) {
            itemCity = AddressService.extractCity(ownerAddr.get("region"), ownerAddr.get("address"), ownerAddr.get("location"));
        }
        if (itemCity == null) {
            itemCity = AddressService.extractCity(item.get("address"), item.get("location"));
        }
        String renterCity = addresses.resolveCityForUser(uid);
        if (itemCity != null && renterCity != null && !Objects.equals(itemCity, renterCity)) {
            throw BizException.of(PARAM_ERROR, "该物品位于" + itemCity + "，与您当前所在城市（" + renterCity + "）不一致，暂不支持跨城租借");
        }
        String deliveryReceiver;
        String deliveryPhone;
        String deliveryRegion;
        String deliveryAddress;
        String deliveryPostalCode;
        if (ownerAddr != null && !isBlank(ownerAddr.get("address"))) {
            deliveryReceiver = firstNonBlank(ownerAddr.get("receiverName"), ownerUser == null ? null : ownerUser.get("nickname"));
            deliveryPhone = firstNonBlank(ownerAddr.get("receiverPhone"), ownerUser == null ? null : ownerUser.get("phone"));
            deliveryRegion = trimToNull(ownerAddr.get("region"));
            deliveryAddress = trimToNull(ownerAddr.get("address"));
            deliveryPostalCode = trimToNull(ownerAddr.get("postalCode"));
        } else {
            deliveryReceiver = ownerUser == null ? null : trimToNull(ownerUser.get("nickname"));
            deliveryPhone = ownerUser == null ? null : trimToNull(ownerUser.get("phone"));
            deliveryRegion = null;
            deliveryAddress = firstNonBlank(item.get("address"), item.get("location"));
            deliveryPostalCode = null;
        }

        // 免出租人审批：下单直接冻结押金并生成待支付订单（RESERVED），同步发送租借单消息与站内通知
        String orderNo = UUID.randomUUID().toString().replace("-", "");
        long id=db.insert("insert into orders(order_no,item_id,owner_id,renter_id,start_date,end_date,days,daily_price,rent_amount,deposit_amount,total_amount,status,confirmed_at,delivery_receiver,delivery_phone,delivery_region,delivery_address,delivery_postal_code,apply_remark) values(?,?,?,?,?,?,?,?,?,?,?,'RESERVED',current_timestamp,?,?,?,?,?,?)",
                orderNo,itemId,ownerId,uid,start,end,days,item.get("dailyPrice"),rent,deposit,total,deliveryReceiver,deliveryPhone,deliveryRegion,deliveryAddress,deliveryPostalCode,text(b,"applyRemark",0,255));
        if (deposit.signum() > 0) {
            wallet.change(uid,deposit.negate(),deposit,"DEPOSIT_FREEZE",id,"押金冻结");
        }
        Map<String, Object> orderSnapshot = new LinkedHashMap<>();
        orderSnapshot.put("id", id);
        orderSnapshot.put("orderNo", orderNo);
        orderSnapshot.put("itemId", itemId);
        orderSnapshot.put("ownerId", ownerId);
        orderSnapshot.put("renterId", uid);
        orderSnapshot.put("startDate", start.toString());
        orderSnapshot.put("endDate", end.toString());
        orderSnapshot.put("days", days);
        orderSnapshot.put("rentAmount", rent);
        orderSnapshot.put("depositAmount", deposit);
        autoChat("RESERVED", orderSnapshot);
        String itemTitle = String.valueOf(item.getOrDefault("title", "租赁物品"));
        notify.push(uid,"ORDER_CREATED","订单已生成，待支付","「"+itemTitle+"」已下单并冻结押金，请在 2 小时内完成租金支付，支付后电子租赁合同立即生效","ORDER",id);
        notify.push(ownerId,"ORDER_CREATED","物品已被租用","「"+itemTitle+"」已被租用，对方正在支付租金，请留意准备及时交付","ORDER",id);
        publishOrderUpdate(id,"RESERVED",ownerId,uid);
        return detail(id);
    }

    /** 补全同城取货地址展示字段（兼容历史订单） */
    private void enrichPickupDisplay(Map<String, Object> o, Map<String, Object> ownerRow) {
        if (isBlank(o.get("deliveryAddress"))) {
            Map<String, Object> def = addresses.findDefaultForUser(Inputs.id(o.get("ownerId")));
            if (def != null && !isBlank(def.get("address"))) {
                o.put("deliveryReceiver", firstNonBlank(o.get("deliveryReceiver"), def.get("receiverName"), o.get("ownerNickname")));
                o.put("deliveryPhone", firstNonBlank(o.get("deliveryPhone"), def.get("receiverPhone"),
                        ownerRow == null ? null : ownerRow.get("phone")));
                o.put("deliveryRegion", firstNonBlank(o.get("deliveryRegion"), def.get("region")));
                o.put("deliveryAddress", trimToNull(def.get("address")));
                o.put("deliveryPostalCode", firstNonBlank(o.get("deliveryPostalCode"), def.get("postalCode")));
            } else {
                o.put("deliveryReceiver", firstNonBlank(o.get("deliveryReceiver"), o.get("ownerNickname")));
                o.put("deliveryAddress", firstNonBlank(o.get("itemAddress"), o.get("itemLocation")));
            }
        }
        String full = AddressService.fullAddress(o.get("deliveryRegion"), o.get("deliveryAddress"));
        if (!full.isBlank()) {
            o.put("deliveryFullAddress", full);
        }
        // 附带实时逾期天数与预计退费/追加费用，便于订单卡片即时展示平台预警与金额明细
        LocalDate dueDate = OrderOverduePolicy.effectiveDueDate(o);
        if (dueDate != null) {
            o.put("effectiveDueDate", dueDate.toString());
        }
        String st = o.get("status") == null ? "" : String.valueOf(o.get("status"));
        LocalDate today = LocalDate.now();
        if ("PAID".equals(st)) {
            OrderOverduePolicy.DeliveryDelay liveDelay = OrderOverduePolicy.calculateDeliveryDelay(o, today);
            o.put("liveDeliveryOverdueDays", liveDelay.overdueDays());
            o.put("liveDeliveryOverdueRefund", liveDelay.refundAmount());
        } else {
            o.put("liveDeliveryOverdueDays", o.getOrDefault("deliveryOverdueDays", 0));
            o.put("liveDeliveryOverdueRefund", OrderOverduePolicy.toMoney(o.get("deliveryOverdueRefund")));
        }
        if ("RENTING".equals(st) || "OVERDUE".equals(st)) {
            OrderOverduePolicy.ReturnOverdue liveRo = OrderOverduePolicy.calculateReturnOverdue(o, today);
            o.put("liveReturnOverdueDays", liveRo.overdueDays());
            o.put("liveReturnOverdueFee", liveRo.overdueFee());
        } else {
            o.put("liveReturnOverdueDays", o.getOrDefault("returnOverdueDays", 0));
            o.put("liveReturnOverdueFee", OrderOverduePolicy.toMoney(o.get("returnOverdueFee")));
        }
    }

    private static boolean isBlank(Object v) {
        return v == null || String.valueOf(v).isBlank();
    }

    private static String trimToNull(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(Object... values) {
        for (Object v : values) {
            String s = trimToNull(v);
            if (s != null) return s;
        }
        return null;
    }

    public BigDecimal remaining(Map<String,Object>o){var deducted=db.one("select coalesce(sum(amount),0) amount from wallet_transaction where order_id=? and user_id=? and type='DEPOSIT_DEDUCT'",o.get("id"),o.get("renterId"));BigDecimal dep=o.get("depositAmount")==null?BigDecimal.ZERO:decimal(o,"depositAmount");BigDecimal ded=deducted==null||deducted.get("amount")==null?BigDecimal.ZERO:decimal(deducted,"amount");return dep.add(ded);}

    @Transactional(isolation=Isolation.READ_COMMITTED) public Map<String,Object> action(long id,String action,String reason){
        var o=lock(id);long uid=UserContext.requireUserId(),owner=Inputs.id(o.get("ownerId")),renter=Inputs.id(o.get("renterId"));
        require(owner!=renter,RENT_OWN_ITEM);
        require(Set.of("cancel","pay","deliver","return","finish","dispute").contains(action),PARAM_ERROR);
        boolean lender=Set.of("deliver","finish","dispute").contains(action);
        require(uid==(lender?owner:renter),NO_PERMISSION_FOR_ORDER);
        String state=o.get("status").toString();
        boolean allowed=switch(action){
            case "pay"->state.equals("RESERVED");
            case "deliver"->state.equals("PAID");
            case "cancel"->Set.of("RESERVED","PAID").contains(state);
            case "return"->Set.of("RENTING","OVERDUE").contains(state);
            case "finish"->state.equals("RETURNING");
            case "dispute"->state.equals("RETURNING");
            default->false;
        };
        require(allowed,ORDER_STATUS_INVALID);
        wallet.lockUsers(owner,renter);var rent=decimal(o,"rentAmount");var deposit=decimal(o,"depositAmount");var zero=BigDecimal.ZERO;String target;String time;
        OrderOverduePolicy.DeliveryDelay deliveryDelay = null;
        OrderOverduePolicy.ReturnOverdue returnOverdue = null;
        OrderOverduePolicy.Settlement settlement = null;
        switch(action){
            case "pay"->{wallet.change(renter,rent.negate(),zero,"RENT_PAY",id,"租金托管");target="PAID";time="paid_at";}
            case "deliver"->{
                deliveryDelay = OrderOverduePolicy.calculateDeliveryDelay(o, LocalDate.now());
                if (deliveryDelay.overdueDays() > 0 && o.get("deliveryWarnedAt") == null) {
                    int delta = credit.overdueDelta(deliveryDelay.overdueDays() * 24L);
                    credit.change(owner, delta, "出租方逾期交货 " + deliveryDelay.overdueDays() + " 天", "ORDER", id);
                }
                target="RENTING";time="delivered_at";
            }
            case "cancel"->{
                if(state.equals("PAID")){wallet.change(renter,rent,zero,"RENT_REFUND",id,"取消退租金");refundFrozen(renter,deposit,id,"取消退押金");credit.change(renter,-3,"单方取消已支付订单","ORDER",id);}
                else if(state.equals("RESERVED")){refundFrozen(renter,deposit,id,"取消退押金");}
                db.update("update orders set cancel_reason=? where id=?",reason==null||reason.isBlank()?"租用人主动取消":reason,id);
                target="CANCELLED";time="cancelled_at";
            }
            case "return"->{
                returnOverdue = OrderOverduePolicy.calculateReturnOverdue(o, LocalDate.now());
                if (returnOverdue.overdueDays() > 0 && !"OVERDUE".equals(state) && o.get("returnWarnedAt") == null) {
                    int delta = credit.overdueDelta(returnOverdue.overdueDays() * 24L);
                    credit.change(renter, delta, "订单逾期归还 " + returnOverdue.overdueDays() + " 天", "ORDER", id);
                }
                target="RETURNING";time="returned_at";
            }
            case "finish"->{
                settlement = settleFunds(id, owner, renter, o, "归还退押金");
                target="FINISHED";time="finished_at";
            }
            case "dispute"->{require(reason!=null&&!reason.isBlank()&&reason.length()<=255,PARAM_ERROR);db.update("update orders set dispute_reason=? where id=?",reason,id);target="DISPUTED";time="dispute_at";}
            default->throw new IllegalArgumentException();
        }
        if ("deliver".equals(action) && deliveryDelay != null) {
            if (deliveryDelay.overdueDays() > 0) {
                db.update("update orders set status=?, delivered_at=current_timestamp, actual_start_date=?, delivery_overdue_days=?, delivery_overdue_refund=?, delivery_warned_at=coalesce(delivery_warned_at, current_timestamp) where id=?",
                        target, deliveryDelay.actualStartDate(), deliveryDelay.overdueDays(), deliveryDelay.refundAmount(), id);
            } else {
                db.update("update orders set status=?, delivered_at=current_timestamp, actual_start_date=?, delivery_overdue_days=0, delivery_overdue_refund=0 where id=?",
                        target, deliveryDelay.actualStartDate(), id);
            }
        } else if ("return".equals(action) && returnOverdue != null) {
            if (returnOverdue.overdueDays() > 0) {
                db.update("update orders set status=?, returned_at=current_timestamp, return_overdue_days=?, return_overdue_fee=?, return_warned_at=coalesce(return_warned_at, current_timestamp) where id=?",
                        target, returnOverdue.overdueDays(), returnOverdue.overdueFee(), id);
            } else {
                db.update("update orders set status=?, returned_at=current_timestamp, return_overdue_days=0, return_overdue_fee=0 where id=?",
                        target, id);
            }
        } else {
            db.update("update orders set status=?,"+time+"=current_timestamp where id=?",target,id);
        }
        boolean autoOffShelf = "FINISHED".equals(target) && applyRentalModeAfterFinish(o.get("itemId"), owner);
        notifyByStatus(target,id,uid,owner,renter,reason,deliveryDelay,returnOverdue,settlement,autoOffShelf);
        autoChat(target,o);
        if(!"RESERVED".equals(target)&&!"PAID".equals(target)&&!"PENDING".equals(target)){
            chat.syncOrderStatus(id,target);
            postSystemNoticeIfNeeded(o, target, owner, renter, deliveryDelay, returnOverdue, settlement);
        }
        publishOrderUpdate(id,target,owner,renter);
        return detail(id);
    }

    /**
     * 结算租金、出租方逾期交货退费、租用人逾期归还追加费用及剩余押金退回。
     */
    private OrderOverduePolicy.Settlement settleFunds(long orderId, long owner, long renter, Map<String, Object> o, String depositRemark) {
        OrderOverduePolicy.Settlement s = OrderOverduePolicy.calculateSettlement(o);
        // 1. 出租方逾期交货：退还逾期对应天数租金至租用人钱包，出租方结算扣减后的基础租金
        if (s.deliveryRefund().signum() > 0) {
            wallet.change(renter, s.deliveryRefund(), BigDecimal.ZERO, "RENT_REFUND", orderId,
                    "出租方逾期交货 " + s.deliveryOverdueDays() + " 天，自动退还对应租金");
        }
        if (s.ownerBaseRent().signum() > 0) {
            wallet.change(owner, s.ownerBaseRent(), BigDecimal.ZERO, "RENT_INCOME", orderId, "租金结算");
        }
        // 2. 租用人逾期归还：优先从可用余额自动追加扣除逾期费用，不足部分从冻结押金抵扣
        BigDecimal fee = s.returnOverdueFee();
        if (fee.signum() > 0) {
            BigDecimal available = availableBalanceOf(renter);
            BigDecimal fromBalance = fee.min(available);
            if (fromBalance.signum() > 0) {
                wallet.change(renter, fromBalance.negate(), BigDecimal.ZERO, "OVERDUE_FEE", orderId,
                        "逾期归还追加费用（逾期 " + s.returnOverdueDays() + " 天）");
                wallet.change(owner, fromBalance, BigDecimal.ZERO, "OVERDUE_INCOME", orderId,
                        "逾期归还追加租金收入（逾期 " + s.returnOverdueDays() + " 天）");
            }
            BigDecimal shortfall = fee.subtract(fromBalance);
            if (shortfall.signum() > 0) {
                BigDecimal frozen = frozenBalanceOf(renter).min(remaining(o));
                BigDecimal fromDeposit = shortfall.min(frozen);
                if (fromDeposit.signum() > 0) {
                    wallet.change(renter, BigDecimal.ZERO, fromDeposit.negate(), "DEPOSIT_DEDUCT", orderId,
                            "余额不足，押金抵扣逾期归还费用（逾期 " + s.returnOverdueDays() + " 天）");
                    wallet.change(owner, fromDeposit, BigDecimal.ZERO, "OVERDUE_INCOME", orderId,
                            "押金抵扣逾期归还费用（逾期 " + s.returnOverdueDays() + " 天）");
                }
            }
        }
        // 3. 退还剩余冻结押金（remaining 会自动扣除上面可能发生的 DEPOSIT_DEDUCT）
        refundFrozen(renter, remaining(o), orderId, depositRemark);
        return s;
    }

    private BigDecimal availableBalanceOf(long userId) {
        var row = db.one("select balance from user where id=?", userId);
        return row == null || row.get("balance") == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(row.get("balance")));
    }

    private BigDecimal frozenBalanceOf(long userId) {
        var row = db.one("select frozen_balance from user where id=?", userId);
        return row == null || row.get("frozenBalance") == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(row.get("frozenBalance")));
    }

    private void postSystemNoticeIfNeeded(Map<String, Object> o, String target, long owner, long renter,
                                          OrderOverduePolicy.DeliveryDelay deliveryDelay,
                                          OrderOverduePolicy.ReturnOverdue returnOverdue,
                                          OrderOverduePolicy.Settlement settlement) {
        String orderNo = String.valueOf(o.get("orderNo"));
        String shortNo = orderNo.length() > 14 ? orderNo.substring(0, 6) + "…" + orderNo.substring(orderNo.length() - 6) : orderNo;
        if ("RENTING".equals(target) && deliveryDelay != null) {
            var conv = chat.openOrCreate(renter, owner, Inputs.id(o.get("itemId")), "afterSale");
            String msg = deliveryDelay.overdueDays() > 0
                    ? "【平台逾期交货警告】租借单 " + shortNo + " 出租方逾期 " + deliveryDelay.overdueDays()
                        + " 天送达，租用人起租日期已自动顺延至 " + deliveryDelay.actualStartDate()
                        + "，归还验收后将自动退还逾期费用 ¥" + deliveryDelay.refundAmount().toPlainString() + " 至租用人钱包"
                    : "出租方已确认送达，租借单 " + shortNo + " 正式进入租用中";
            chat.appendForRecipient(String.valueOf(conv.get("id")), null, renter, MessageType.SYSTEM, msg, null, null, 1);
        } else if ("RETURNING".equals(target) && returnOverdue != null && returnOverdue.overdueDays() > 0) {
            var conv = chat.openOrCreate(renter, owner, Inputs.id(o.get("itemId")), "afterSale");
            String msg = "【平台逾期归还警告】租借单 " + shortNo + " 已超过约定归还日（" + returnOverdue.dueDate() + "）"
                    + returnOverdue.overdueDays() + " 天，出租方确认物品完好后将自动追加逾期费用 ¥"
                    + returnOverdue.overdueFee().toPlainString();
            chat.appendForRecipient(String.valueOf(conv.get("id")), null, owner, MessageType.SYSTEM, msg, null, null, 1);
        } else if ("FINISHED".equals(target) && settlement != null
                && (settlement.deliveryRefund().signum() > 0 || settlement.returnOverdueFee().signum() > 0)) {
            var conv = chat.openOrCreate(renter, owner, Inputs.id(o.get("itemId")), "afterSale");
            List<String> parts = new ArrayList<>();
            if (settlement.deliveryRefund().signum() > 0) {
                parts.add("已退还出租方逾期交货费用 ¥" + settlement.deliveryRefund().toPlainString());
            }
            if (settlement.returnOverdueFee().signum() > 0) {
                parts.add("已自动追加租用人逾期归还费用 ¥" + settlement.returnOverdueFee().toPlainString());
            }
            chat.appendForRecipient(String.valueOf(conv.get("id")), null, renter, MessageType.SYSTEM,
                    "租借单 " + shortNo + " 已完成结算：" + String.join("；", parts), null, null, 1);
        }
    }

    private void refundFrozen(long renter, BigDecimal expected, long orderId, String remark) {
        if (expected == null || expected.signum() <= 0) return;
        var row = db.one("select frozen_balance from user where id=?", renter);
        BigDecimal frozen = row == null || row.get("frozenBalance") == null
                ? BigDecimal.ZERO : new BigDecimal(String.valueOf(row.get("frozenBalance")));
        BigDecimal refund = expected.min(frozen);
        if (refund.signum() > 0) {
            wallet.change(renter, refund, refund.negate(), "DEPOSIT_REFUND", orderId, remark);
        }
    }

    /**
     * 订单完成归还后按物品租赁模式处理上下架：
     * - LONG_TERM（长期租赁）：保持 ON_SHELF，自动恢复为待出租状态；
     * - ONE_TIME（一次租赁）：自动下架（OFF_SHELF）并推送状态更新事件。
     */
    private boolean applyRentalModeAfterFinish(Object itemIdObj, long ownerId) {
        long itemId = Inputs.id(itemIdObj);
        int updated = db.update(
                "update item set status='OFF_SHELF' where id=? and status='ON_SHELF' and rental_mode='ONE_TIME'",
                itemId);
        if (updated > 0) {
            Runnable send = () -> push.publishToUsers("item_audit",
                    Map.of("itemId", itemId, "ownerId", ownerId, "status", "OFF_SHELF", "message", "一次租赁已完成，物品已自动下架"),
                    ownerId);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { send.run(); }
                });
            } else {
                send.run();
            }
            return true;
        }
        return false;
    }

    private void publishOrderUpdate(long orderId,String status,long ownerId,long renterId){
        Runnable send=()->push.publishToUsers("order",Map.of("orderId",orderId,"status",status,"ownerId",ownerId,"renterId",renterId),ownerId,renterId);
        if(TransactionSynchronizationManager.isSynchronizationActive()){
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCommit(){send.run();}
            });
        }else send.run();
    }

    private void autoChat(String target,Map<String,Object>o){
        if(!"RESERVED".equals(target)&&!"PAID".equals(target))return;
        var item=db.one("""
                select i.id,i.title,i.category_id,c.name category_name,
                       coalesce(nullif(i.cover_image,''),(select im.url from item_image im where im.item_id=i.id order by im.sort asc,im.id asc limit 1)) item_cover
                  from item i left join category c on c.id=i.category_id where i.id=?
                """,o.get("itemId"));
        if(item==null)return;
        if("RESERVED".equals(target))contract.onOrderCreated(o,item);
        else contract.onOrderPaid(o,item);
    }

    private void notifyByStatus(String status,long orderId,long actor,long owner,long renter,String reason,
                                OrderOverduePolicy.DeliveryDelay deliveryDelay,
                                OrderOverduePolicy.ReturnOverdue returnOverdue,
                                OrderOverduePolicy.Settlement settlement,
                                boolean autoOffShelf){
        String title=db.one("select title from item where id=(select item_id from orders where id=?)",orderId).get("title").toString();
        switch(status){
            case "PAID"->{
                notify.push(owner,"ORDER_PAID","对方已支付，请及时交付","「"+title+"」已完成支付，电子租赁合同已生效，请按约定起租日及时交付并点击「已送达」","ORDER",orderId);
                notify.push(renter,"ORDER_PAID","支付成功，合同已生效","「"+title+"」已完成支付，电子租赁合同已发送至消息页，等待出租人及时交付","ORDER",orderId);
            }
            case "RENTING"->{
                if (deliveryDelay != null && deliveryDelay.overdueDays() > 0) {
                    notify.push(owner,"ORDER_DELIVERY_OVERDUE","平台逾期交货警告",
                            "「"+title+"」已逾期 "+deliveryDelay.overdueDays()+" 天送达，系统已自动延后租用人起租日至 "+deliveryDelay.actualStartDate()
                                    +"，归还结算时将退还逾期费用 ¥"+deliveryDelay.refundAmount().toPlainString()+" 给租用人","ORDER",orderId);
                    notify.push(renter,"ORDER_DELIVERY_OVERDUE","出租方已送达（起租时间已顺延）",
                            "「"+title+"」因出租方逾期交货 "+deliveryDelay.overdueDays()+" 天，您的起租日已顺延至 "+deliveryDelay.actualStartDate()
                                    +"，归还验收后将自动退还 ¥"+deliveryDelay.refundAmount().toPlainString()+" 至钱包","ORDER",orderId);
                } else {
                    notify.push(renter,"ORDER_DELIVERED","出租方已送达","「"+title+"」出租方已确认送达，订单正式进入租用中","ORDER",orderId);
                }
            }
            case "CANCELLED"->notify.push(actor==renter?owner:renter,"ORDER_CANCELLED","订单已取消","「"+title+"」的订单已取消"+(reason==null||reason.isBlank()?"":"："+reason),"ORDER",orderId);
            case "RETURNING"->{
                if (returnOverdue != null && returnOverdue.overdueDays() > 0) {
                    notify.push(renter,"ORDER_OVERDUE","平台逾期归还警告",
                            "「"+title+"」已确认逾期归还 "+returnOverdue.overdueDays()+" 天，出租方确认物品完好后将自动追加逾期费用 ¥"+returnOverdue.overdueFee().toPlainString(),"ORDER",orderId);
                    notify.push(owner,"ORDER_RETURNED","对方已确认逾期归还",
                            "「"+title+"」租用人已确认逾期 "+returnOverdue.overdueDays()+" 天归还，请检查物品状态，点击「确认完好」后将自动追加逾期费用 ¥"+returnOverdue.overdueFee().toPlainString()+" 到您钱包","ORDER",orderId);
                } else {
                    notify.push(owner,"ORDER_RETURNED","对方已确认归还","「"+title+"」租用人已确认归还，请在 48 小时内检查物品状态并点击「确认完好」或「登记损坏」","ORDER",orderId);
                }
            }
            case "FINISHED"->{
                StringBuilder ownerTip = new StringBuilder("「" + title + "」已完成");
                StringBuilder renterTip = new StringBuilder("「" + title + "」已完成");
                if (settlement != null && settlement.deliveryRefund().signum() > 0) {
                    ownerTip.append("，因逾期交货已退租用人 ¥").append(settlement.deliveryRefund().toPlainString());
                    renterTip.append("，出租方逾期交货退费 ¥").append(settlement.deliveryRefund().toPlainString()).append(" 已退回钱包");
                }
                if (settlement != null && settlement.returnOverdueFee().signum() > 0) {
                    ownerTip.append("，已自动追加租用人逾期费用 ¥").append(settlement.returnOverdueFee().toPlainString());
                    renterTip.append("，已自动追加逾期归还费用 ¥").append(settlement.returnOverdueFee().toPlainString());
                }
                if (settlement == null || (settlement.deliveryRefund().signum() == 0 && settlement.returnOverdueFee().signum() == 0)) {
                    ownerTip.append("，租金与押金已结算");
                    renterTip.append("，押金已退回，可以给对方评价了");
                }
                if (autoOffShelf) {
                    ownerTip.append("，该物品为一次租赁，已自动下架");
                }
                notify.push(owner,"ORDER_FINISHED","订单已完成",ownerTip.toString(),"ORDER",orderId);
                notify.push(renter,"ORDER_FINISHED","订单已完成",renterTip.toString(),"ORDER",orderId);
            }
            case "DISPUTED"->{
                String reasonText = (reason==null||reason.isBlank()) ? "" : "：" + reason;
                notify.push(renter,"ORDER_DISPUTE","出租方已登记损坏","「"+title+"」出租方已登记损坏并提交平台争议仲裁"+reasonText+"，请留意订单详情与平台仲裁进展","ORDER",orderId);
                notify.push(owner,"ORDER_DISPUTE","争议仲裁申请已提交","「"+title+"」的损坏争议已提交平台仲裁"+reasonText+"，管理员核查后将向双方同步处理结果","ORDER",orderId);
                List<Map<String,Object>> admins = db.rows("select id from user where role='ADMIN' and status='NORMAL'");
                if (admins != null) {
                    for (var adm : admins) {
                        long aid = Inputs.id(adm.get("id"));
                        if (aid != owner && aid != renter) {
                            notify.push(aid,"ORDER_DISPUTE","新的争议订单待仲裁","「"+title+"」已由出租方登记损坏并进入争议仲裁"+reasonText+"，请前往争议仲裁台及时处理","ORDER",orderId);
                        }
                    }
                }
            }
            default->{}
        }
    }

    @Transactional(isolation=Isolation.READ_COMMITTED) public void deduct(long id,Map<String,Object>b){
        require(UserContext.isAdmin(),FORBIDDEN);
        var o=lock(id);
        require(Set.of("RENTING","RETURNING","OVERDUE","DISPUTED").contains(o.get("status")),ORDER_STATUS_INVALID);
        var amount=money(b.get("amount"),false);
        BigDecimal beforeRemaining = remaining(o);
        require(amount.compareTo(beforeRemaining)<=0,PARAM_ERROR);
        long renter=Inputs.id(o.get("renterId")),owner=Inputs.id(o.get("ownerId"));
        wallet.lockUsers(owner,renter);
        String remark=text(b,"remark",1,240);
        wallet.change(renter,BigDecimal.ZERO,amount.negate(),"DEPOSIT_DEDUCT",id,remark);
        wallet.change(owner,amount,BigDecimal.ZERO,"RENT_INCOME",id,"押金赔付："+remark);
        BigDecimal afterRemaining = beforeRemaining.subtract(amount).max(BigDecimal.ZERO);
        var titleRow = db.one("select title from item where id=?", o.get("itemId"));
        String title = titleRow == null ? "租赁物品" : String.valueOf(titleRow.getOrDefault("title", "租赁物品"));
        notify.push(renter, "ORDER_DISPUTE_DEDUCT", "平台仲裁已扣除押金",
                "「" + title + "」经平台争议仲裁定损，已从冻结押金中扣除 ¥" + amount.toPlainString()
                        + " 赔付给出租方（原因：" + remark + "），当前剩余押金 ¥" + afterRemaining.toPlainString(),
                "ORDER", id);
        notify.push(owner, "ORDER_DISPUTE_DEDUCT", "平台仲裁押金赔付已到账",
                "「" + title + "」经平台争议仲裁定损，已向您钱包赔付押金 ¥" + amount.toPlainString()
                        + "（原因：" + remark + "）",
                "ORDER", id);
        publishOrderUpdate(id, String.valueOf(o.get("status")), owner, renter);
    }

    /** 管理员仲裁完结争议订单：退还剩余押金、结算租金与逾期费用并释放物品 */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> resolveDispute(long id, Map<String,Object> b) {
        require(UserContext.isAdmin(), FORBIDDEN);
        var o = lock(id);
        require("DISPUTED".equals(o.get("status")), ORDER_STATUS_INVALID);
        long owner = Inputs.id(o.get("ownerId")), renter = Inputs.id(o.get("renterId"));
        wallet.lockUsers(owner, renter);
        String remark = text(b, "remark", 0, 240);
        if (remark.isBlank()) remark = "管理员仲裁完结争议";
        BigDecimal depositAmt = o.get("depositAmount") == null ? BigDecimal.ZERO : decimal(o, "depositAmount");
        BigDecimal remainingBeforeSettle = remaining(o).max(BigDecimal.ZERO);
        BigDecimal deductedAmt = depositAmt.subtract(remainingBeforeSettle).max(BigDecimal.ZERO);
        OrderOverduePolicy.Settlement settlement = settleFunds(id, owner, renter, o, "争议结单退剩余押金");
        db.update("update orders set status='FINISHED', finished_at=current_timestamp, finish_remark=? where id=?", remark, id);
        boolean autoOffShelf = applyRentalModeAfterFinish(o.get("itemId"), owner);

        var titleRow = db.one("select title from item where id=?", o.get("itemId"));
        String title = titleRow == null ? "租赁物品" : String.valueOf(titleRow.getOrDefault("title", "租赁物品"));
        StringBuilder ownerMsg = new StringBuilder("「").append(title).append("」争议已由平台仲裁结单，结论：").append(remark);
        StringBuilder renterMsg = new StringBuilder("「").append(title).append("」争议已由平台仲裁结单，结论：").append(remark);
        if (deductedAmt.signum() > 0) {
            ownerMsg.append("；累计已赔付押金 ¥").append(deductedAmt.toPlainString());
            renterMsg.append("；累计已扣赔押金 ¥").append(deductedAmt.toPlainString());
        }
        ownerMsg.append("，租金已结算到账");
        renterMsg.append("，剩余押金 ¥").append(remainingBeforeSettle.toPlainString()).append(" 已退回钱包");
        if (autoOffShelf) {
            ownerMsg.append("（一次租赁已自动下架）");
        }
        notify.push(owner, "ORDER_DISPUTE_RESOLVED", "争议订单已仲裁结单", ownerMsg.toString(), "ORDER", id);
        notify.push(renter, "ORDER_DISPUTE_RESOLVED", "争议订单已仲裁结单", renterMsg.toString(), "ORDER", id);

        chat.syncOrderStatus(id, "FINISHED");
        publishOrderUpdate(id, "FINISHED", owner, renter);
        return detail(id);
    }
}
