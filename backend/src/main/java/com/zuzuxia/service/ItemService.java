package com.zuzuxia.service;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.zuzuxia.service.Inputs.*;
import static com.zuzuxia.common.ResultCode.*;

@Service
public class ItemService {
    private final Database db;public ItemService(Database db){this.db=db;}
    public List<Map<String,Object>> categories(){return db.rows("select * from category where status='ENABLED' order by sort,id");}
    public Map<String,Object> get(long id){var item=db.one("select i.*,u.nickname owner_nickname,c.name category_name from item i join user u on u.id=i.owner_id join category c on c.id=i.category_id where i.id=?",id);require(item!=null,ITEM_NOT_FOUND);return item;}
    public Map<String,Object> own(long id){var item=get(id);require(Objects.equals(item.get("ownerId"),UserContext.requireUserId()),FORBIDDEN);return item;}
    public Map<String,Object> detail(long id){
        var item=get(id);
        require("ON_SHELF".equals(item.get("status"))||Objects.equals(item.get("ownerId"),UserContext.getUserId())||UserContext.isAdmin(),ITEM_OFF_SHELF);
        db.update("update item set view_count=view_count+1 where id=?",id);
        item.put("images",db.rows("select url from item_image where item_id=? order by sort,id",id).stream().map(r->r.get("url")).toList());
        item.put("availablePeriods",periods(id));
        item.put("occupiedPeriods",db.rows("select start_date,end_date from orders where item_id=? and status in ('RESERVED','RENTING','RETURNING') order by start_date",id));
        item.put("ownerCredit",db.one("select credit_score from user where id=?",item.get("ownerId")).get("creditScore"));
        item.put("favorited",UserContext.getUserId()!=null&&db.count("select count(*) from favorite where item_id=? and user_id=?",id,UserContext.getUserId())>0);
        return item;
    }
    public Map<String,Object> list(Map<String,String> q,String mode){
        String from="from item i join category c on c.id=i.category_id join user u on u.id=i.owner_id where 1=1";List<Object>a=new ArrayList<>();
        if(mode.equals("mine")){from+=" and i.owner_id=?";a.add(UserContext.requireUserId());}
        else if(mode.equals("favorites")){from+=" and exists(select 1 from favorite f where f.item_id=i.id and f.user_id=?)";a.add(UserContext.requireUserId());}
        else if(!mode.equals("admin"))from+=" and i.status='ON_SHELF' and u.status='NORMAL'";
        if(q.containsKey("keyword")&&!q.get("keyword").isBlank()){from+=" and i.title like ?";a.add("%"+q.get("keyword")+"%");}
        if(q.containsKey("categoryId")&&!q.get("categoryId").isBlank()){from+=" and i.category_id=?";a.add(id(q.get("categoryId")));}
        if(q.containsKey("status")&&!q.get("status").isBlank()){from+=" and i.status=?";a.add(q.get("status"));}
        String sort=switch(q.getOrDefault("sort",mode)){case "priceAsc","price_asc"->"i.daily_price asc,i.id desc";case "priceDesc","price_desc"->"i.daily_price desc,i.id desc";case "hot"->"i.view_count desc,i.id desc";case "recommend"->"i.favorite_count desc,i.id desc";default->"i.id desc";};
        return db.page("i.*,c.name category_name,u.nickname owner_nickname",from,a,Integer.parseInt(q.getOrDefault("page","1")),Integer.parseInt(q.getOrDefault("size","12")),sort);
    }
    @Transactional public Map<String,Object> save(Long itemId,Map<String,Object>b){
        long owner=UserContext.requireUserId();boolean creating=itemId==null;
        if(!creating){
            db.one("select id from item where id=? for update",itemId);
            var merged=new LinkedHashMap<>(own(itemId));merged.putAll(b);b=merged;
            require(db.count("select count(*) from orders where item_id=? and status in ('RESERVED','RENTING','RETURNING')",itemId)==0,ITEM_HAS_ACTIVE_ORDER);
        }
        long category=id(b.get("categoryId"));var cat=db.one("select id,status from category where id=? for update",category);require(cat!=null&&"ENABLED".equals(cat.get("status")),PARAM_ERROR);
        Object latitude=coord(b.get("latitude"),-90,90),longitude=coord(b.get("longitude"),-180,180);
        Object[] fields={category,text(b,"title",1,100),text(b,"description",0,10000),text(b,"location",0,100),money(b.get("dailyPrice"),false),money(b.getOrDefault("deposit",0),true),text(b,"coverImage",0,255),text(b,"address",0,200),latitude,longitude};
        if(itemId==null){var a=new ArrayList<>(Arrays.asList(fields));a.add(owner);itemId=db.insert("insert into item(category_id,title,description,location,daily_price,deposit,cover_image,address,latitude,longitude,owner_id) values(?,?,?,?,?,?,?,?,?,?,?)",a.toArray());}
        else {var a=new ArrayList<>(Arrays.asList(fields));a.add(itemId);db.update("update item set category_id=?,title=?,description=?,location=?,daily_price=?,deposit=?,cover_image=?,address=?,latitude=?,longitude=? where id=?",a.toArray());}
        if(b.containsKey("images")){
            require(b.get("images") instanceof List<?>,PARAM_ERROR);var images=(List<?>)b.get("images");require(images.size()<=12,PARAM_ERROR);
            db.update("delete from item_image where item_id=?",itemId);
            for(Object image:images){String url=String.valueOf(image);require(url.startsWith("/uploads/")&&url.length()<=255&&!url.contains(".."),PARAM_ERROR);db.update("insert into item_image(item_id,url) values(?,?)",itemId,url);}
        }
        if(creating&&b.containsKey("availablePeriods")){
            require(b.get("availablePeriods") instanceof List<?>,PARAM_ERROR);
            var periods=(List<?>)b.get("availablePeriods");require(periods.size()<=50,PARAM_ERROR);
            for(Object value:periods){require(value instanceof Map<?,?>,PARAM_ERROR);var p=(Map<?,?>)value;addPeriod(itemId,Map.of("startDate",String.valueOf(p.get("startDate")),"endDate",String.valueOf(p.get("endDate"))));}
        }
        return get(itemId);
    }

    private static Object coord(Object value, double min, double max) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        double d;
        try { d = Double.parseDouble(String.valueOf(value)); } catch (NumberFormatException e) { require(false, PARAM_ERROR); return null; }
        require(Double.isFinite(d) && d >= min && d <= max, PARAM_ERROR);
        return Math.round(d * 1e7) / 1e7;
    }

    @Transactional public void delete(long id){own(id);db.one("select id from item where id=? for update",id);require(db.count("select count(*) from orders where item_id=? and status in ('PENDING','RESERVED','RENTING','RETURNING')",id)==0,ITEM_HAS_ACTIVE_ORDER);require(db.count("select count(*) from orders where item_id=?",id)==0,CONFLICT);db.update("delete from favorite where item_id=?",id);db.update("delete from item_image where item_id=?",id);db.update("delete from item_available_period where item_id=?",id);db.update("delete from item where id=?",id);}
    public void shelf(long id,boolean on){own(id);require(db.update("update item set status=? where id=? and owner_id=? and status<>'DELISTED'",on?"ON_SHELF":"OFF_SHELF",id,UserContext.requireUserId())==1,FORBIDDEN);}
    public List<Map<String,Object>> periods(long id){get(id);return db.rows("select * from item_available_period where item_id=? order by start_date",id);}
    @Transactional public Map<String,Object> addPeriod(long id,Map<String,Object>b){own(id);db.one("select id from item where id=? for update",id);var start=date(b.get("startDate"));var end=date(b.get("endDate"));require(!end.isBefore(start),PARAM_ERROR);require(db.count("select count(*) from item_available_period where item_id=? and start_date<=? and end_date>=?",id,end,start)==0,CONFLICT);long pid=db.insert("insert into item_available_period(item_id,start_date,end_date) values(?,?,?)",id,start,end);return Map.of("id",pid,"itemId",id,"startDate",start,"endDate",end);}
    @Transactional public void deletePeriod(long id,long pid){own(id);db.one("select id from item where id=? for update",id);require(db.count("select count(*) from orders where item_id=? and status in ('PENDING','RESERVED','RENTING','RETURNING')",id)==0,ITEM_HAS_ACTIVE_ORDER);require(db.update("delete from item_available_period where id=? and item_id=?",pid,id)==1,NOT_PERIOD_OWNER);}
    @Transactional public void favorite(long id,boolean add){get(id);long uid=UserContext.requireUserId();db.one("select id from item where id=? for update",id);if(add){if(db.count("select count(*) from favorite where item_id=? and user_id=?",id,uid)==0)db.update("insert into favorite(item_id,user_id) values(?,?)",id,uid);}else db.update("delete from favorite where item_id=? and user_id=?",id,uid);db.update("update item set favorite_count=(select count(*) from favorite where item_id=?) where id=?",id,id);}
    public void image(long id,String url){own(id);db.update("insert into item_image(item_id,url) values(?,?)",id,url);db.update("update item set cover_image=? where id=? and (cover_image is null or cover_image='')",url,id);}
}
