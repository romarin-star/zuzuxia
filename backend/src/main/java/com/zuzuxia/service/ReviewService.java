package com.zuzuxia.service;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.zuzuxia.service.Inputs.*;
import static com.zuzuxia.common.ResultCode.*;
@Service
public class ReviewService {
    private final Database db;private final OrderService orders;private final CreditService credit;
    public ReviewService(Database db,OrderService orders,CreditService credit){this.db=db;this.orders=orders;this.credit=credit;}
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public Map<String,Object> create(Map<String,Object>b){long uid=UserContext.requireUserId(),oid=id(b.get("orderId"));var o=orders.lock(oid);require(Objects.equals(uid,o.get("ownerId"))||Objects.equals(uid,o.get("renterId")),NO_PERMISSION_FOR_ORDER);require("FINISHED".equals(o.get("status")),ORDER_NOT_FINISHED);require(db.count("select count(*) from review where order_id=? and reviewer_id=?",oid,uid)==0,REVIEW_ALREADY_EXISTS);long score=id(b.get("score"));require(score<=5,PARAM_ERROR);boolean lender=Objects.equals(uid,o.get("ownerId"));Object other=lender?o.get("renterId"):o.get("ownerId");long id=db.insert("insert into review(order_id,reviewer_id,reviewee_id,role,score,content) values(?,?,?,?,?,?)",oid,uid,other,lender?"LENDER":"RENTER",score,text(b,"content",0,500));credit.change(Inputs.id(other),score>=4?1:score<=2?-1:0,"订单评价 "+score+" 分","ORDER",oid);return Map.of("id",id);}
    public Map<String,Object> list(long id,boolean item,int page,int size){return db.page("r.*,u.nickname reviewer_nickname","from review r join user u on u.id=r.reviewer_id join orders o on o.id=r.order_id where "+(item?"o.item_id=?":"r.reviewee_id=?"),List.of(id),page,size,"r.id desc");}
}
