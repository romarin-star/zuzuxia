package com.zuzuxia.service;
import com.zuzuxia.common.BizException;
import com.zuzuxia.chat.repository.ChatFollowRepository;
import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;
import static com.zuzuxia.service.Inputs.*;
import static com.zuzuxia.common.ResultCode.*;

@Service
public class ItemService {
    private final Database db;private final CreditService credit;private final UserService users;private final NotificationService notify;private final ChatFollowRepository follows;private final AddressService addresses;
    private final PushService push;
    /** 物品审核开关：课程演示可关掉，发布后直接上架 */
    private final boolean auditEnabled;
    public ItemService(Database db,CreditService credit,UserService users,NotificationService notify,ChatFollowRepository follows,AddressService addresses,
                       boolean auditEnabled){
        this(db,credit,users,notify,follows,addresses,null,auditEnabled);
    }
    @Autowired
    public ItemService(Database db,CreditService credit,UserService users,NotificationService notify,ChatFollowRepository follows,AddressService addresses,
                       PushService push,
                       @org.springframework.beans.factory.annotation.Value("${zuzuxia.item-audit:true}") boolean auditEnabled){
        this.db=db;this.credit=credit;this.users=users;this.notify=notify;this.follows=follows;this.addresses=addresses;this.push=push;this.auditEnabled=auditEnabled;
    }
    public List<Map<String,Object>> categories(){return db.rows("select * from category where status='ENABLED' order by sort,id");}
    public Map<String,Object> get(long id){
        var item=db.one("select i.*,u.nickname owner_nickname,u.avatar owner_avatar,c.name category_name from item i join user u on u.id=i.owner_id join category c on c.id=i.category_id where i.id=?",id);
        require(item!=null,ITEM_NOT_FOUND);
        item.put("allTimeRentable", toBool(item.get("allTimeRentable")));
        return item;
    }
    public Map<String,Object> own(long id){var item=get(id);require(Objects.equals(item.get("ownerId"),UserContext.requireUserId()),FORBIDDEN);return item;}
    private static final String ACTIVE_ORDER_STATUSES = "('PENDING','RESERVED','PAID','RENTING','RETURNING','OVERDUE','DISPUTED')";

    public static boolean toBool(Object v) {
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        if (v == null) return false;
        String s = String.valueOf(v).trim();
        return "true".equalsIgnoreCase(s) || "1".equals(s);
    }

    public static String normalizeRentalMode(Object raw) {
        if (raw == null || String.valueOf(raw).isBlank()) return "LONG_TERM";
        String mode = String.valueOf(raw).trim().toUpperCase(Locale.ROOT);
        require("LONG_TERM".equals(mode) || "ONE_TIME".equals(mode), PARAM_ERROR);
        return mode;
    }

    public Map<String,Object> detail(long id){
        var item=get(id);
        Long viewerId=UserContext.getUserId();
        long ownerId=id(item.get("ownerId"));
        require("ON_SHELF".equals(item.get("status"))||Objects.equals(ownerId,viewerId)||UserContext.isAdmin(),ITEM_OFF_SHELF);
        Map<String, Object> activeOrder = db.one("select status, renter_id from orders where item_id=? and status in " + ACTIVE_ORDER_STATUSES + " order by id desc limit 1", id);
        String activeStatus = activeOrder != null && activeOrder.get("status") != null ? String.valueOf(activeOrder.get("status")) : null;
        if (activeStatus != null) {
            Long activeRenterId = activeOrder.get("renterId") != null ? id(activeOrder.get("renterId")) : null;
            boolean canViewRented = UserContext.isAdmin()
                    || Objects.equals(viewerId, ownerId)
                    || Objects.equals(viewerId, activeRenterId);
            if (!canViewRented) {
                throw BizException.of(PERIOD_OCCUPIED, "该物品已被其他用户租用，暂不可浏览或租赁");
            }
        }
        db.update("update item set view_count=view_count+1 where id=?",id);
        item.put("images",db.rows("select url from item_image where item_id=? order by sort,id",id).stream().map(r->r.get("url")).toList());
        item.put("availablePeriods",periods(id));
        item.put("occupiedPeriods",db.rows("select start_date,end_date from orders where item_id=? and status in "+ACTIVE_ORDER_STATUSES+" order by start_date",id));
        item.put("activeOrderStatus", activeStatus);
        item.put("rented", activeStatus != null);
        item.put("allTimeRentable", toBool(item.get("allTimeRentable")));
        item.put("ownerCredit",db.one("select credit_score from user where id=?",item.get("ownerId")).get("creditScore"));
        item.put("favorited",viewerId!=null&&db.count("select count(*) from favorite where item_id=? and user_id=?",id,viewerId)>0);
        item.put("ownerFollowed",viewerId!=null&&!Objects.equals(viewerId,ownerId)&&follows.isFollowing(viewerId,ownerId));
        Map<String, Object> ownerAddr = buildOwnerPickupAddress(ownerId, item);
        item.put("ownerDefaultAddress", ownerAddr);
        String itemCity = resolveItemCity(item, ownerAddr);
        String viewerCity = addresses.resolveCityForUser(viewerId);
        item.put("city", itemCity);
        item.put("viewerCity", viewerCity);
        item.put("sameCity", Objects.equals(itemCity, viewerCity));
        if (Objects.equals(viewerId, ownerId) || UserContext.isAdmin()) {
            item.put("rentalMode", normalizeRentalMode(item.get("rentalMode")));
        } else {
            item.remove("rentalMode");
        }
        return item;
    }

    private String resolveItemCity(Map<String, Object> item, Map<String, Object> ownerAddr) {
        if (item != null && item.get("city") != null && !String.valueOf(item.get("city")).isBlank()) {
            return String.valueOf(item.get("city")).trim();
        }
        String city = ownerAddr == null ? null : AddressService.extractCity(ownerAddr.get("region"), ownerAddr.get("address"), ownerAddr.get("location"));
        if (city == null && item != null) {
            city = AddressService.extractCity(item.get("address"), item.get("location"));
        }
        return city != null ? city : AddressService.DEFAULT_CITY;
    }

    /** 构建出租方默认取货地址（优先出租方地址簿默认地址，未设置时回退到物品取件地址） */
    private Map<String, Object> buildOwnerPickupAddress(long ownerId, Map<String, Object> item) {
        Map<String, Object> def = addresses.findDefaultForUser(ownerId);
        Map<String, Object> owner = db.one("select nickname, phone from user where id=?", ownerId);
        Map<String, Object> out = new LinkedHashMap<>();
        if (def != null && def.get("address") != null && !String.valueOf(def.get("address")).isBlank()) {
            String receiver = def.get("receiverName") != null && !String.valueOf(def.get("receiverName")).isBlank()
                    ? String.valueOf(def.get("receiverName"))
                    : (owner != null && owner.get("nickname") != null ? String.valueOf(owner.get("nickname")) : null);
            String phone = def.get("receiverPhone") != null && !String.valueOf(def.get("receiverPhone")).isBlank()
                    ? String.valueOf(def.get("receiverPhone"))
                    : (owner != null && owner.get("phone") != null ? String.valueOf(owner.get("phone")) : null);
            out.put("receiverName", receiver);
            out.put("receiverPhone", phone);
            out.put("region", def.get("region"));
            out.put("address", def.get("address"));
            out.put("postalCode", def.get("postalCode"));
            out.put("location", def.get("location") != null && !String.valueOf(def.get("location")).isBlank() ? def.get("location") : item.get("location"));
            out.put("fullAddress", AddressService.fullAddress(def.get("region"), def.get("address")));
            out.put("fromDefault", true);
            return out;
        }
        String fallbackAddr = item.get("address") != null && !String.valueOf(item.get("address")).isBlank()
                ? String.valueOf(item.get("address"))
                : (item.get("location") != null ? String.valueOf(item.get("location")) : "");
        if (fallbackAddr.isBlank()) return null;
        out.put("receiverName", owner != null ? owner.get("nickname") : null);
        out.put("receiverPhone", owner != null ? owner.get("phone") : null);
        out.put("region", null);
        out.put("address", fallbackAddr);
        out.put("postalCode", null);
        out.put("location", item.get("location"));
        out.put("fullAddress", fallbackAddr);
        out.put("fromDefault", false);
        return out;
    }
    public Map<String,Object> list(Map<String,String> q,String mode){
        String from="from item i join category c on c.id=i.category_id join user u on u.id=i.owner_id where 1=1";List<Object>a=new ArrayList<>();
        Long viewerId=UserContext.getUserId();
        String viewerCity = null;
        if(mode.equals("mine")){from+=" and i.owner_id=?";a.add(UserContext.requireUserId());}
        else if(mode.equals("favorites")){
            long uid = UserContext.requireUserId();
            from+=" and exists(select 1 from favorite f where f.item_id=i.id and f.user_id=?)";
            from+=" and (i.owner_id=? or not exists(select 1 from orders o where o.item_id=i.id and o.status in "+ACTIVE_ORDER_STATUSES+" and o.renter_id<>?))";
            a.add(uid);a.add(uid);a.add(uid);
        }
        else if(mode.equals("userPublic")){
            from+=" and i.status='ON_SHELF' and u.status='NORMAL' and not exists(select 1 from orders o where o.item_id=i.id and o.status in "+ACTIVE_ORDER_STATUSES+")";
        }
        else if(!mode.equals("admin")){
            from+=" and i.status='ON_SHELF' and u.status='NORMAL' and not exists(select 1 from orders o where o.item_id=i.id and o.status in "+ACTIVE_ORDER_STATUSES+")";
            // 全站仅展示当前用户所在城市的物品
            viewerCity = addresses.resolveCityForUser(viewerId);
            String cityLike = "%" + viewerCity + "%";
            from+=" and (i.city = ? or ((i.city is null or i.city = '') and (i.address like ? or i.location like ?)))";
            a.add(viewerCity);a.add(cityLike);a.add(cityLike);
        }
        if(q.containsKey("keyword")&&!q.get("keyword").isBlank()){String like="%"+q.get("keyword").trim()+"%";from+=" and (i.title like ? or i.location like ? or i.address like ? or i.description like ?)";a.add(like);a.add(like);a.add(like);a.add(like);}
        if(q.containsKey("categoryId")&&!q.get("categoryId").isBlank()){from+=" and i.category_id=?";a.add(id(q.get("categoryId")));}
        if(q.containsKey("ownerId")&&!q.get("ownerId").isBlank()){from+=" and i.owner_id=?";a.add(id(q.get("ownerId")));}
        if(q.containsKey("status")&&!q.get("status").isBlank()){from+=" and i.status=?";a.add(q.get("status"));}
        String sort=switch(q.getOrDefault("sort",mode)){case "priceAsc","price_asc"->"i.daily_price asc,i.id desc";case "priceDesc","price_desc"->"i.daily_price desc,i.id desc";case "hot"->"i.view_count desc,i.id desc";case "recommend"->"i.favorite_count desc,i.id desc";default->"i.id desc";};
        var page=new LinkedHashMap<>(db.page("i.*,c.name category_name,u.nickname owner_nickname",from,a,Integer.parseInt(q.getOrDefault("page","1")),Integer.parseInt(q.getOrDefault("size","12")),sort));
        if(viewerCity!=null) page.put("city", viewerCity);
        Set<Long> followedOwners=viewerId==null?Set.of():follows.listFollowingIds(viewerId);
        @SuppressWarnings("unchecked")
        var rows=(List<Map<String,Object>>)page.get("list");
        boolean checkActiveOrders = mode.equals("mine") || mode.equals("favorites") || mode.equals("admin");
        Map<Long, String> activeOrders = checkActiveOrders ? findActiveOrderStatuses(rows) : Map.of();
        for(var row:rows){
            long itemId=id(row.get("id"));
            long oid=id(row.get("ownerId"));
            String activeStatus = activeOrders.get(itemId);
            row.put("activeOrderStatus", activeStatus);
            row.put("rented", activeStatus != null);
            row.put("allTimeRentable", toBool(row.get("allTimeRentable")));
            row.put("ownerFollowed",viewerId!=null&&!Objects.equals(viewerId,oid)&&followedOwners.contains(oid));
            if (mode.equals("mine") || mode.equals("admin")) {
                row.put("rentalMode", normalizeRentalMode(row.get("rentalMode")));
            } else {
                row.remove("rentalMode");
            }
        }
        return page;
    }

    private Map<Long, String> findActiveOrderStatuses(List<Map<String, Object>> rows) {
        if (rows == null || rows.isEmpty()) return Map.of();
        List<Long> ids = rows.stream().map(r -> id(r.get("id"))).distinct().toList();
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Map<String, Object>> orders = db.rows(
                "select item_id, status from orders where item_id in (" + placeholders
                        + ") and status in " + ACTIVE_ORDER_STATUSES + " order by id desc",
                ids.toArray());
        Map<Long, String> out = new HashMap<>();
        for (Map<String, Object> o : orders) {
            if (o.get("itemId") != null && o.get("status") != null) {
                out.putIfAbsent(id(o.get("itemId")), String.valueOf(o.get("status")));
            }
        }
        return out;
    }
    @Transactional public Map<String,Object> save(Long itemId,Map<String,Object>b){
        long owner=UserContext.requireUserId();users.requireRealname(owner);credit.requireUsable(owner);boolean creating=itemId==null;
        if(!creating){
            db.one("select id from item where id=? for update",itemId);
            var merged=new LinkedHashMap<>(own(itemId));merged.putAll(b);b=merged;
            require(db.count("select count(*) from orders where item_id=? and status in "+ACTIVE_ORDER_STATUSES,itemId)==0,ITEM_HAS_ACTIVE_ORDER);
        }
        long category=id(b.get("categoryId"));var cat=db.one("select id,status from category where id=? for update",category);require(cat!=null&&"ENABLED".equals(cat.get("status")),PARAM_ERROR);
        Object latitude=coord(b.get("latitude"),-90,90),longitude=coord(b.get("longitude"),-180,180);
        Map<String, Object> ownerDef = addresses.findDefaultForUser(owner);
        String city = ownerDef == null ? null : AddressService.extractCity(ownerDef.get("region"), ownerDef.get("address"), ownerDef.get("location"));
        if (city == null) city = AddressService.extractCity(b.get("address"), b.get("location"));
        if (city == null) city = AddressService.DEFAULT_CITY;
        String rentalMode = normalizeRentalMode(b.get("rentalMode"));
        boolean allTimeRentable = toBool(b.get("allTimeRentable"));
        Object[] fields={category,text(b,"title",1,100),text(b,"description",0,10000),text(b,"location",0,100),city,money(b.get("dailyPrice"),false),money(b.getOrDefault("deposit",0),true),text(b,"coverImage",0,255),text(b,"address",0,200),latitude,longitude,rentalMode,allTimeRentable?1:0};
        if(itemId==null){var a=new ArrayList<>(Arrays.asList(fields));a.add(owner);itemId=db.insert("insert into item(category_id,title,description,location,city,daily_price,deposit,cover_image,address,latitude,longitude,rental_mode,all_time_rentable,owner_id) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",a.toArray());}
        else {var a=new ArrayList<>(Arrays.asList(fields));a.add(itemId);db.update("update item set category_id=?,title=?,description=?,location=?,city=?,daily_price=?,deposit=?,cover_image=?,address=?,latitude=?,longitude=?,rental_mode=?,all_time_rentable=? where id=?",a.toArray());}
        if(b.containsKey("images")){
            require(b.get("images") instanceof List<?>,PARAM_ERROR);var images=(List<?>)b.get("images");require(images.size()<=12,PARAM_ERROR);
            db.update("delete from item_image where item_id=?",itemId);
            int sort=0;
            String firstUrl=null;
            List<String> cleanUrls=new ArrayList<>(images.size());
            for(Object image:images){
                String url=String.valueOf(image).trim();
                require(url.startsWith("/uploads/")&&url.length()<=255&&!url.contains(".."),PARAM_ERROR);
                db.update("insert into item_image(item_id,url,sort) values(?,?,?)",itemId,url,sort++);
                cleanUrls.add(url);
                if(firstUrl==null)firstUrl=url;
            }
            String cover=text(b,"coverImage",0,255);
            if(firstUrl==null){
                db.update("update item set cover_image=null where id=?",itemId);
            }else if(cover==null||cover.isBlank()||!cleanUrls.contains(cover)){
                db.update("update item set cover_image=? where id=?",firstUrl,itemId);
            }
        }
        if(creating&&!allTimeRentable&&b.containsKey("availablePeriods")){
            require(b.get("availablePeriods") instanceof List<?>,PARAM_ERROR);
            var periods=(List<?>)b.get("availablePeriods");require(periods.size()<=50,PARAM_ERROR);
            for(Object value:periods){require(value instanceof Map<?,?>,PARAM_ERROR);var p=(Map<?,?>)value;addPeriod(itemId,Map.of("startDate",String.valueOf(p.get("startDate")),"endDate",String.valueOf(p.get("endDate"))));}
        }
        if(creating){
            String initial=auditEnabled?"PENDING_REVIEW":"ON_SHELF";
            db.update("update item set status=? where id=?",initial,itemId);
            if(auditEnabled){
                String title=String.valueOf(b.getOrDefault("title","物品"));
                notify.push(owner,"ITEM_AUDIT","物品已提交审核","「"+title+"」已提交上架申请，管理员会在 24 小时内完成审核","ITEM",itemId);
                publishItemAuditEvent(itemId,owner,title,initial,null,null,"物品已提交审核",true);
            }
        } else {
            String state=db.one("select status from item where id=?",itemId).get("status").toString();
            // 被驳回或被违规下架的物品修改后自动重新送审
            if("REJECTED_APPROVAL".equals(state) || "DELISTED".equals(state)){
                String nextStatus=auditEnabled?"PENDING_REVIEW":"ON_SHELF";
                String title=String.valueOf(b.getOrDefault("title","物品"));
                db.update("update item set status=?, audit_reason=null where id=?",nextStatus,itemId);
                if(auditEnabled){
                    notify.push(owner,"ITEM_AUDIT","物品已重新提交审核","「"+title+"」修改后已重新提交上架审核，请等待管理员核验","ITEM",itemId);
                    notifyAdminsPendingReview(itemId, owner, title);
                    publishItemAuditEvent(itemId,owner,title,nextStatus,null,null,"物品已重新提交审核",true);
                }
            }
        }
        return get(itemId);
    }

    /** 违规下架或审核驳回后，出租人重新发起上架审核 */
    @Transactional public Map<String,Object> resubmit(long id){
        long owner=UserContext.requireUserId();users.requireRealname(owner);credit.requireUsable(owner);
        var it=own(id);
        db.one("select id from item where id=? for update",id);
        require(db.count("select count(*) from orders where item_id=? and status in "+ACTIVE_ORDER_STATUSES,id)==0,ITEM_HAS_ACTIVE_ORDER);
        String state=String.valueOf(it.get("status"));
        require("DELISTED".equals(state)||"REJECTED_APPROVAL".equals(state),ORDER_STATUS_INVALID);
        String nextStatus=auditEnabled?"PENDING_REVIEW":"ON_SHELF";
        String title=String.valueOf(it.getOrDefault("title","物品"));
        db.update("update item set status=?, audit_reason=null where id=?",nextStatus,id);
        if(auditEnabled){
            notify.push(owner,"ITEM_AUDIT","物品已重新提交审核","「"+title+"」已重新发起上架审核，请等待管理员核验","ITEM",id);
            notifyAdminsPendingReview(id, owner, title);
            publishItemAuditEvent(id,owner,title,nextStatus,null,null,"物品已重新提交审核",true);
        }
        return get(id);
    }

    private void notifyAdminsPendingReview(long itemId, long ownerId, String title) {
        try {
            List<Map<String, Object>> admins = db.rows("select id from user where role='ADMIN' and status='NORMAL'");
            if (admins == null) return;
            for (Map<String, Object> row : admins) {
                if (row.get("id") instanceof Number n && n.longValue() != ownerId) {
                    notify.push(n.longValue(), "ITEM_AUDIT", "新的物品上架申请待审核",
                            "「" + title + "」已重新提交上架审核，请前往审核中心核验处理", "ITEM", itemId);
                }
            }
        } catch (RuntimeException ignored) {}
    }

    private static Object coord(Object value, double min, double max) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        double d;
        try { d = Double.parseDouble(String.valueOf(value)); } catch (NumberFormatException e) { require(false, PARAM_ERROR); return null; }
        require(Double.isFinite(d) && d >= min && d <= max, PARAM_ERROR);
        return Math.round(d * 1e7) / 1e7;
    }

    /** 后台：待审核物品列表 */
    public Map<String,Object> auditList(Map<String,String>q){
        var a=new ArrayList<Object>();
        String where="from item i join user u on u.id=i.owner_id join category c on c.id=i.category_id where 1=1";
        String status=q.getOrDefault("status","PENDING_REVIEW");
        if(!"ALL".equals(status)){where+=" and i.status=?";a.add(status);}
        if(q.containsKey("keyword")&&!q.get("keyword").isBlank()){where+=" and i.title like ?";a.add("%"+q.get("keyword")+"%");}
        return db.page("i.*,u.nickname owner_nickname,c.name category_name",where,a,Integer.parseInt(q.getOrDefault("page","1")),Integer.parseInt(q.getOrDefault("size","10")),"i.id asc");
    }

    /** 后台：审核通过或驳回（驳回理由 ≥5 字）；仅写入站内通知并推送实时 SSE 更新 */
    @Transactional public void audit(long id,boolean approved,String reason){
        require(UserContext.isAdmin(),FORBIDDEN);
        var it=db.one("select * from item where id=? for update",id);
        require(it!=null,ITEM_NOT_FOUND);
        require("PENDING_REVIEW".equals(it.get("status")),ORDER_STATUS_INVALID);
        long owner=Inputs.id(it.get("ownerId"));
        String title=String.valueOf(it.getOrDefault("title","物品"));
        if(approved){
            db.update("update item set status='ON_SHELF',audit_reason=null,audited_at=current_timestamp where id=?",id);
            String notice="「"+title+"」已通过平台审核，已自动上架至全部物品页";
            notify.push(owner,"ITEM_AUDIT","物品审核通过",notice,"ITEM",id);
            publishItemAuditEvent(id,owner,title,"ON_SHELF",true,null,notice,true);
        }else{
            require(reason!=null&&reason.trim().length()>=5,PARAM_ERROR);
            String trimmed=reason.trim();
            db.update("update item set status='REJECTED_APPROVAL',audit_reason=?,audited_at=current_timestamp where id=?",trimmed,id);
            String notice="「"+title+"」上架申请被驳回："+trimmed+"，请前往「我发布的闲置」修改后重新提交";
            notify.push(owner,"ITEM_AUDIT","物品审核未通过",notice,"ITEM",id);
            publishItemAuditEvent(id,owner,title,"REJECTED_APPROVAL",false,trimmed,notice,true);
        }
    }

    private void publishItemAuditEvent(long itemId, long ownerId, String title, String status,
                                       Boolean approved, String auditReason, String message, boolean notifyAdmins) {
        if (push == null) return;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("itemId", itemId);
        payload.put("ownerId", ownerId);
        payload.put("title", title);
        payload.put("status", status);
        if (approved != null) payload.put("approved", approved);
        if (auditReason != null) payload.put("auditReason", auditReason);
        payload.put("message", message);

        Set<Long> targets = new LinkedHashSet<>();
        targets.add(ownerId);
        if (notifyAdmins) {
            try {
                for (Map<String, Object> row : db.rows("select id from user where role='ADMIN' and status='NORMAL'")) {
                    if (row.get("id") instanceof Number n) targets.add(n.longValue());
                }
            } catch (RuntimeException ignored) {}
        }

        Runnable send = () -> {
            push.publishToUsers("item_audit", payload, targets);
            push.publishToUsers("notification", Map.of("type", "ITEM_AUDIT", "refId", itemId, "status", status), ownerId);
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    @Transactional public void delete(long id){own(id);db.one("select id from item where id=? for update",id);require(db.count("select count(*) from orders where item_id=? and status in ('PENDING','RESERVED','PAID','RENTING','RETURNING','OVERDUE','DISPUTED')",id)==0,ITEM_HAS_ACTIVE_ORDER);require(db.count("select count(*) from orders where item_id=?",id)==0,CONFLICT);db.update("delete from favorite where item_id=?",id);db.update("delete from item_image where item_id=?",id);db.update("delete from item_available_period where item_id=?",id);db.update("delete from item where id=?",id);}
    public void shelf(long id,boolean on){own(id);require(db.update("update item set status=? where id=? and owner_id=? and status in ('ON_SHELF','OFF_SHELF')",on?"ON_SHELF":"OFF_SHELF",id,UserContext.requireUserId())==1,FORBIDDEN);}
    @Transactional public Map<String,Object> updateRentalMode(long id,String rawMode){
        String mode = normalizeRentalMode(rawMode);
        var item = own(id);
        require(!"DELISTED".equals(item.get("status")), FORBIDDEN);
        db.one("select id from item where id=? for update", id);
        require(db.update("update item set rental_mode=? where id=? and owner_id=?", mode, id, UserContext.requireUserId()) == 1, FORBIDDEN);
        return Map.of("id", id, "rentalMode", mode);
    }
    public List<Map<String,Object>> periods(long id){get(id);return db.rows("select * from item_available_period where item_id=? order by start_date",id);}
    @Transactional public Map<String,Object> addPeriod(long id,Map<String,Object>b){own(id);db.one("select id from item where id=? for update",id);var start=date(b.get("startDate"));var end=date(b.get("endDate"));require(!end.isBefore(start),PARAM_ERROR);require(db.count("select count(*) from item_available_period where item_id=? and start_date<=? and end_date>=?",id,end,start)==0,CONFLICT);long pid=db.insert("insert into item_available_period(item_id,start_date,end_date) values(?,?,?)",id,start,end);return Map.of("id",pid,"itemId",id,"startDate",start,"endDate",end);}
    @Transactional public void deletePeriod(long id,long pid){own(id);db.one("select id from item where id=? for update",id);require(db.count("select count(*) from orders where item_id=? and status in ('PENDING','RESERVED','PAID','RENTING','RETURNING','OVERDUE','DISPUTED')",id)==0,ITEM_HAS_ACTIVE_ORDER);require(db.update("delete from item_available_period where id=? and item_id=?",pid,id)==1,NOT_PERIOD_OWNER);}
    @Transactional public void favorite(long id,boolean add){get(id);long uid=UserContext.requireUserId();db.one("select id from item where id=? for update",id);if(add){if(db.count("select count(*) from favorite where item_id=? and user_id=?",id,uid)==0)db.update("insert into favorite(item_id,user_id) values(?,?)",id,uid);}else db.update("delete from favorite where item_id=? and user_id=?",id,uid);db.update("update item set favorite_count=(select count(*) from favorite where item_id=?) where id=?",id,id);}
    @Transactional public void image(long id,String url){
        var item=own(id);
        db.one("select id from item where id=? for update",id);
        require(db.count("select count(*) from item_image where item_id=?",id)<12,PARAM_ERROR);
        var row=db.one("select coalesce(max(sort),-1) max_sort from item_image where item_id=?",id);
        int nextSort=row!=null&&row.get("maxSort")!=null?((Number)row.get("maxSort")).intValue()+1:0;
        db.update("insert into item_image(item_id,url,sort) values(?,?,?)",id,url,nextSort);
        Object curCover=item.get("coverImage");
        if(curCover==null||String.valueOf(curCover).isBlank()){
            db.update("update item set cover_image=? where id=?",url,id);
        }
    }
}
