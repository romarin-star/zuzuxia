package com.zuzuxia.service;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;
import static com.zuzuxia.service.Inputs.*;
import static com.zuzuxia.common.ResultCode.*;
@Service
public class WalletService {
    private final Database db;public WalletService(Database db){this.db=db;}
    public Map<String,Object> wallet(){return db.one("select balance,frozen_balance,(balance+frozen_balance) total_assets from user where id=?",UserContext.requireUserId());}
    public void lockUsers(long a,long b){db.rows("select id from user where id in (?,?) order by id for update",a,b);}
    public void change(long user,BigDecimal available,BigDecimal frozen,String type,Long order,String remark){
        require(db.update("update user set balance=balance+?,frozen_balance=frozen_balance+? where id=? and balance+?>=0 and frozen_balance+?>=0",available,frozen,user,available,frozen)==1,BALANCE_NOT_ENOUGH);
        var balance=db.one("select balance from user where id=?",user).get("balance");
        db.update("insert into wallet_transaction(user_id,type,amount,balance_after,order_id,remark) values(?,?,?,?,?,?)",user,type,type.equals("DEPOSIT_DEDUCT")?frozen:available,balance,order,remark);
    }
    @Transactional public Map<String,Object> recharge(BigDecimal amount){amount=money(amount,false);require(amount.compareTo(BigDecimal.valueOf(100000))<=0,PARAM_ERROR);long uid=UserContext.requireUserId();lockUsers(uid,uid);change(uid,amount,BigDecimal.ZERO,"RECHARGE",null,"课程演示模拟充值");return wallet();}
    public Map<String,Object> transactions(int page,int size){return db.page("*","from wallet_transaction where user_id=?",List.of(UserContext.requireUserId()),page,size,"id desc");}
}
