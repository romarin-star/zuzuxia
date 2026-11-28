package com.zuzuxia.service;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.common.*;
import com.zuzuxia.security.*;
import org.springframework.stereotype.Service;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.zuzuxia.service.Inputs.*;
import static com.zuzuxia.common.ResultCode.*;

@Service
public class UserService {
    private final Database db;private final JwtUtil jwt;private final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder();
    public UserService(Database db,JwtUtil jwt){this.db=db;this.jwt=jwt;}
    public Map<String,Object> active(long id){var u=db.one("select * from user where id=?",id);require(u!=null,UNAUTHORIZED);require("NORMAL".equals(u.get("status")),USER_BANNED);return u;}
    public Map<String,Object> me(){return safe(active(UserContext.requireUserId()));}
    public Map<String,Object> safe(Map<String,Object> u){var copy=new LinkedHashMap<>(u);copy.remove("password");return copy;}
    @Transactional public Map<String,Object> register(Map<String,Object>b){
        String name=text(b,"username",4,50),pwd=text(b,"password",6,32);require(db.count("select count(*) from user where username=?",name)==0,USERNAME_EXISTS);
        long id=db.insert("insert into user(username,password,nickname,phone) values(?,?,?,?)",name,encoder.encode(pwd),b.containsKey("nickname")?text(b,"nickname",0,50):name,text(b,"phone",0,20));return safe(active(id));
    }
    public Map<String,Object> login(Map<String,Object>b){var u=db.one("select * from user where username=?",text(b,"username",1,50));require(u!=null&&encoder.matches(text(b,"password",1,72),String.valueOf(u.get("password"))),LOGIN_FAILED);active(id(u.get("id")));return Map.of("token",jwt.generate(id(u.get("id")),u.get("username").toString(),u.get("role").toString()),"userInfo",safe(u));}
    public void profile(Map<String,Object>b){db.update("update user set nickname=?,phone=?,avatar=? where id=?",text(b,"nickname",0,50),text(b,"phone",0,20),text(b,"avatar",0,255),UserContext.requireUserId());}
    public void password(Map<String,Object>b){var u=active(UserContext.requireUserId());require(encoder.matches(text(b,"oldPassword",1,72),u.get("password").toString()),LOGIN_FAILED);db.update("update user set password=? where id=?",encoder.encode(text(b,"newPassword",6,32)),u.get("id"));}
    public Map<String,Object> credit(long id){var u=db.one("select id,nickname,avatar,credit_score from user where id=?",id);require(u!=null,NOT_FOUND);u.put("completedOrders",db.count("select count(*) from orders where (owner_id=? or renter_id=?) and status='FINISHED'",id,id));u.putAll(db.one("select count(*) review_count,coalesce(avg(score),0) average_score from review where reviewee_id=?",id));return u;}
}
