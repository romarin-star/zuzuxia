package com.zuzuxia.service;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.common.*;
import com.zuzuxia.security.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import static com.zuzuxia.service.Inputs.*;
import static com.zuzuxia.common.ResultCode.*;

@Service
public class UserService {
    private final Database db;private final JwtUtil jwt;private final NotificationService notify;private final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder();
    public UserService(Database db,JwtUtil jwt,NotificationService notify){this.db=db;this.jwt=jwt;this.notify=notify;}
    public Map<String,Object> active(long id){var u=db.one("select * from user where id=?",id);require(u!=null,UNAUTHORIZED);require("NORMAL".equals(u.get("status")),USER_BANNED);return u;}
    public Map<String,Object> me(){return safe(active(UserContext.requireUserId()));}
    public Map<String,Object> safe(Map<String,Object> u){var copy=new LinkedHashMap<>(u);copy.remove("password");return copy;}
    @Transactional public Map<String,Object> register(Map<String,Object>b){
        String name=text(b,"username",4,50),pwd=text(b,"password",6,32);require(db.count("select count(*) from user where username=?",name)==0,USERNAME_EXISTS);
        String phone=b.get("phone")==null?"":b.get("phone").toString().trim();
        if(phone.isEmpty()) throw BizException.of(PARAM_ERROR,"请输入手机号");
        if(!phone.matches("\\d{11}")) throw BizException.of(PARAM_ERROR,"手机号必须为 11 位数字");
        long id=db.insert("insert into user(username,password,nickname,phone) values(?,?,?,?)",name,encoder.encode(pwd),b.containsKey("nickname")?text(b,"nickname",0,50):name,phone);return safe(active(id));
    }
    public Map<String,Object> login(Map<String,Object>b){var u=db.one("select * from user where username=?",text(b,"username",1,50));require(u!=null&&encoder.matches(text(b,"password",1,72),String.valueOf(u.get("password"))),LOGIN_FAILED);active(id(u.get("id")));return Map.of("token",jwt.generate(id(u.get("id")),u.get("username").toString(),u.get("role").toString()),"userInfo",safe(u));}
    /** 资料修改只覆盖昵称与电话；头像走独立的上传接口，避免表单漏传字段把头像清空 */
    public void profile(Map<String,Object>b){
        String phone=b.get("phone")==null?"":b.get("phone").toString().trim();
        if(phone.isEmpty()) throw BizException.of(PARAM_ERROR,"请输入手机号");
        if(!phone.matches("\\d{11}")) throw BizException.of(PARAM_ERROR,"手机号必须为 11 位数字");
        db.update("update user set nickname=?,phone=? where id=?",text(b,"nickname",0,50),phone,UserContext.requireUserId());
    }
    public void password(Map<String,Object>b){var u=active(UserContext.requireUserId());require(encoder.matches(text(b,"oldPassword",1,72),u.get("password").toString()),LOGIN_FAILED);db.update("update user set password=? where id=?",encoder.encode(text(b,"newPassword",6,32)),u.get("id"));}

    /* ---------- 头像 ---------- */

    /** 原图上限 5MB；入库前统一裁成 512×512 的 png，避免超大图拖慢列表页与聊天页 */
    private static final long AVATAR_MAX_BYTES=5L*1024*1024;
    private static final int AVATAR_EDGE=512;
    private static final Set<String> AVATAR_TYPES=Set.of("image/png","image/jpeg","image/webp");

    @Value("${upload.path:./uploads/}") private String uploadPath;

    /** 上传头像：居中裁正方形并缩放后落盘，写库后返回最新用户信息 */
    public Map<String,Object> avatar(MultipartFile file){
        require(file!=null&&!file.isEmpty()&&file.getSize()<=AVATAR_MAX_BYTES,PARAM_ERROR);
        require(AVATAR_TYPES.contains(String.valueOf(file.getContentType())),PARAM_ERROR);
        long uid=UserContext.requireUserId();
        BufferedImage src;
        try{src=ImageIO.read(file.getInputStream());}catch(IOException e){throw new BizException(SYSTEM_ERROR);}
        require(src!=null,PARAM_ERROR);
        String name="avatar-"+uid+"-"+UUID.randomUUID()+".png";
        try{
            Path dir=Paths.get(uploadPath).toAbsolutePath().normalize();Files.createDirectories(dir);
            ImageIO.write(square(src),"png",dir.resolve(name).toFile());
        }catch(IOException e){throw new BizException(SYSTEM_ERROR);}
        String old=avatarOf(uid);
        db.update("update user set avatar=? where id=?","/uploads/"+name,uid);
        deleteAvatarFile(old,uid);
        return me();
    }

    /** 移除头像，前端回落到昵称首字 */
    public Map<String,Object> clearAvatar(){
        long uid=UserContext.requireUserId();
        String old=avatarOf(uid);
        db.update("update user set avatar=null where id=?",uid);
        deleteAvatarFile(old,uid);
        return me();
    }

    /** 取最小边居中裁正方形，再等比缩放到 AVATAR_EDGE，非正方形原图不会被拉伸 */
    private static BufferedImage square(BufferedImage src){
        BufferedImage out=new BufferedImage(AVATAR_EDGE,AVATAR_EDGE,BufferedImage.TYPE_INT_ARGB);
        int edge=Math.min(src.getWidth(),src.getHeight()),sx=(src.getWidth()-edge)/2,sy=(src.getHeight()-edge)/2;
        Graphics2D g=out.createGraphics();
        try{
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING,RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src,0,0,AVATAR_EDGE,AVATAR_EDGE,sx,sy,sx+edge,sy+edge,null);
        }finally{g.dispose();}
        return out;
    }

    private String avatarOf(long uid){var row=db.one("select avatar from user where id=?",uid);return row==null?null:(String)row.get("avatar");}

    /** 只删本站为本人生成的头像文件，防止借 URL 删掉他人文件 */
    private void deleteAvatarFile(String url,long uid){
        if(url==null||!url.startsWith("/uploads/avatar-"+uid+"-")||url.contains(".."))return;
        try{Files.deleteIfExists(Paths.get(uploadPath).toAbsolutePath().normalize().resolve(url.substring("/uploads/".length())));}catch(IOException ignored){}
    }
    /* ---------- 实名认证 ---------- */

    /** 证件号脱敏：保留前 4 位与后 4 位 */
    private static String maskId(String id){
        if(id==null||id.isBlank()) return null;
        if(id.length()<=8) return "****";
        return id.substring(0,4)+"**********"+id.substring(id.length()-4);
    }

    public Map<String,Object> realname(){
        long uid=UserContext.requireUserId();
        var u=db.one("select real_name,id_card,realname_status,realname_reason,realname_at from user where id=?",uid);
        require(u!=null,NOT_FOUND);
        u.put("idCardMasked",maskId((String)u.remove("idCard")));
        return u;
    }

    @Transactional public Map<String,Object> submitRealname(Map<String,Object>b){
        long uid=UserContext.requireUserId();
        String name=text(b,"realName",2,30);
        String card=b.get("idCard")==null?"":b.get("idCard").toString().trim().toUpperCase(Locale.ROOT);
        if(!card.matches("\\d{17}[\\dX]")) throw BizException.of(PARAM_ERROR,"身份证号必须为 18 位");
        var u=db.one("select realname_status from user where id=? for update",uid);
        require(!"PENDING".equals(u.get("realnameStatus")),AUDIT_PENDING);
        db.update("update user set real_name=?,id_card=?,realname_status='PENDING',realname_reason=null where id=?",name,card,uid);
        notify.push(uid,"REALNAME_AUDIT","实名认证已提交","资料已提交，管理员通常会在 24 小时内完成审核","USER",uid);
        var admins = db.rows("select id from user where role='ADMIN' and status='NORMAL' and id<>?", uid);
        if (admins != null) {
            for (var adminRow : admins) {
                long adminId = id(adminRow.get("id"));
                notify.push(adminId, "REALNAME_AUDIT", "新的实名认证申请", "用户「" + name + "」提交了实名认证申请，请前往审核中心核验", "USER", uid);
            }
        }
        return realname();
    }

    /** 发布与申请前的实名闸门 */
    public void requireRealname(long uid){
        var u=db.one("select realname_status from user where id=?",uid);
        require(u!=null&&"APPROVED".equals(u.get("realnameStatus")),REALNAME_REQUIRED);
    }

    public Map<String,Object> credit(long id){var u=db.one("select id,nickname,avatar,credit_score from user where id=?",id);require(u!=null,NOT_FOUND);u.put("completedOrders",db.count("select count(*) from orders where (owner_id=? or renter_id=?) and status='FINISHED'",id,id));u.putAll(db.one("select count(*) review_count,coalesce(avg(score),0) average_score from review where reviewee_id=?",id));return u;}

    /** 按昵称或用户名检索正常用户（公开安全字段，供全站搜索与联想使用） */
    public java.util.List<Map<String,Object>> search(String keyword, int limit){
        String kw = keyword == null ? "" : keyword.trim();
        if(kw.isEmpty()) return java.util.List.of();
        int safeLimit = Math.min(Math.max(limit, 1), 20);
        String like = "%" + kw + "%";
        return db.rows("""
                select u.id, u.username, u.nickname, u.avatar, u.credit_score, u.realname_status,
                       (select count(*) from item i where i.owner_id=u.id and i.status='ON_SHELF') item_count
                  from user u
                 where u.status='NORMAL'
                   and (u.nickname like ? or u.username like ?)
                 order by (case when u.nickname = ? or u.username = ? then 0 else 1 end), item_count desc, u.credit_score desc, u.id asc
                 limit ?
                """, like, like, kw, kw, safeLimit);
    }
}
