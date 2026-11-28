package com.zuzuxia;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@AutoConfigureMockMvc
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="RUN_DEMO_INTEGRATION_TESTS", matches="true")
class CourseDemoTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired com.zuzuxia.mapper.Database db;
    JsonNode response(String method,String path,String token,Object data) throws Exception {
        var req=MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method),path).contentType("application/json");
        if(token!=null)req.header("Authorization","Bearer "+token);
        if(data!=null)req.content(json.writeValueAsString(data));
        return json.readTree(mvc.perform(req).andReturn().getResponse().getContentAsString());
    }
    String admin()throws Exception{return call("POST","/api/auth/login",null,Map.of("username","admin","password","admin123"),200).path("token").asText();}
    long testItem(String owner)throws Exception{return call("POST","/api/items",owner,Map.of("title","测试租赁设备","categoryId",1,"dailyPrice",10,"deposit",100,"availablePeriods",java.util.List.of(Map.of("startDate","2026-01-01","endDate","2028-12-31"))),200).path("id").asLong();}
    Map<String,Object> rental(long id){return Map.of("itemId",id,"startDate","2026-11-01","endDate","2026-11-02");}
    JsonNode call(String method,String path,String token,Object data,int expected) throws Exception {
        var req=MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method),path).contentType("application/json");
        if(token!=null) req.header("Authorization","Bearer "+token);
        if(data!=null) req.content(json.writeValueAsString(data));
        var res=mvc.perform(req).andReturn().getResponse();
        assertEquals(200,res.getStatus(),res.getContentAsString());
        var node=json.readTree(res.getContentAsString());
        assertEquals(expected,node.path("code").asInt(),node.toString()); return node.path("data");
    }
    String register(String name) throws Exception {
        call("POST","/api/auth/register",null,Map.of("username",name,"password","123456","nickname",name),200);
        return call("POST","/api/auth/login",null,Map.of("username",name,"password","123456"),200).path("token").asText();
    }
    @Test void registrationAndPermissions() throws Exception {
        String name="u"+System.nanoTime();String t=register(name);
        assertFalse(call("GET","/api/auth/me",t,null,200).has("password"));
        call("POST","/api/auth/register",null,Map.of("username",name,"password","123456"),1001);
        call("GET","/api/admin/stats",t,null,403);
        call("POST","/api/items",null,Map.of(),401);
        call("GET","/api/items/mine",null,null,401);
        call("GET","/api/items",null,null,200);
    }
    @Test void itemContractAndPartialEdit() throws Exception {
        String owner=register("p"+System.nanoTime());
        var item=call("POST","/api/items",owner,Map.of("title","便携投影仪","categoryId",2,"dailyPrice",12,"images",java.util.List.of("/uploads/demo.png"),"availablePeriods",java.util.List.of(Map.of("startDate","2026-01-01","endDate","2028-12-31"))),200);
        long id=item.path("id").asLong();
        var detail=call("GET","/api/items/"+id,owner,null,200);
        assertEquals(1,detail.path("availablePeriods").size());
        assertEquals("/uploads/demo.png",detail.path("images").get(0).asText());
        assertTrue(detail.has("occupiedPeriods"));
        call("PUT","/api/items/"+id,owner,Map.of("title","修改后的投影仪"),200);
        assertEquals("修改后的投影仪",call("GET","/api/items/"+id,owner,null,200).path("title").asText());
    }
    @Test void refundsAndDepositDeductionAreAtomic()throws Exception{
        String n="m"+System.nanoTime(),owner=register(n+"o"),renter=register(n+"r");long item=testItem(owner);
        call("POST","/api/wallet/recharge?amount=1000",renter,null,200);
        long rejected=call("POST","/api/orders",renter,rental(item),200).path("id").asLong();
        call("PUT","/api/orders/"+rejected+"/reject?reason=no",owner,null,200);
        assertEquals(1000,call("GET","/api/wallet",renter,null,200).path("balance").asDouble());
        long cancelled=call("POST","/api/orders",renter,rental(item),200).path("id").asLong();
        call("PUT","/api/orders/"+cancelled+"/confirm",owner,null,200);
        call("PUT","/api/orders/"+cancelled+"/cancel",renter,null,200);
        assertEquals(1000,call("GET","/api/wallet",renter,null,200).path("balance").asDouble());
        long oid=call("POST","/api/orders",renter,rental(item),200).path("id").asLong();
        call("PUT","/api/orders/"+oid+"/confirm",owner,null,200);
        call("PUT","/api/orders/"+oid+"/pick",renter,null,200);
        String admin=admin();call("PUT","/api/admin/orders/"+oid+"/deduct",admin,Map.of("amount",30,"remark","损坏赔付"),200);
        call("PUT","/api/admin/orders/"+oid+"/deduct",admin,Map.of("amount",80,"remark","不应超额"),400);
        call("PUT","/api/orders/"+oid+"/return",renter,null,200);call("PUT","/api/orders/"+oid+"/finish",owner,null,200);
        assertEquals(950,call("GET","/api/wallet",renter,null,200).path("balance").asDouble());
        assertEquals(50,call("GET","/api/wallet",owner,null,200).path("balance").asDouble());
        assertEquals(0,call("GET","/api/wallet",renter,null,200).path("frozenBalance").asDouble());
        call("PUT","/api/orders/"+oid+"/finish",owner,null,1005);
    }
    @Test void competingConfirmationsCannotDoubleBook()throws Exception{
        String n="c"+System.nanoTime(),owner=register(n+"o"),a=register(n+"a"),b=register(n+"b");long item=testItem(owner);
        call("POST","/api/wallet/recharge?amount=1000",a,null,200);call("POST","/api/wallet/recharge?amount=1000",b,null,200);
        long first=call("POST","/api/orders",a,rental(item),200).path("id").asLong(),second=call("POST","/api/orders",b,rental(item),200).path("id").asLong();
        var gate=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var one=pool.submit(()->{gate.await();return response("PUT","/api/orders/"+first+"/confirm",owner,null).path("code").asInt();});
            var two=pool.submit(()->{gate.await();return response("PUT","/api/orders/"+second+"/confirm",owner,null).path("code").asInt();});
            gate.countDown();var codes=new java.util.ArrayList<>(java.util.List.of(one.get(),two.get()));codes.sort(Integer::compareTo);assertEquals(java.util.List.of(200,1004),codes);
        }
        assertEquals(1,db.count("select count(*) from orders where item_id=? and status='RESERVED'",item));
    }
    @Test void adminBanAndCategoryManagement() throws Exception {
        String token=register("b"+System.nanoTime());long uid=call("GET","/api/auth/me",token,null,200).path("id").asLong();
        String admin=call("POST","/api/auth/login",null,Map.of("username","admin","password","admin123"),200).path("token").asText();
        call("PUT","/api/admin/users/"+uid+"/status?banned=true",admin,null,200);
        call("GET","/api/wallet",token,null,1009);
        call("POST","/api/auth/login",token,Map.of("username","admin","password","admin123"),200);
        call("PUT","/api/admin/users/"+uid+"/status?banned=false",admin,null,200);
        call("GET","/api/wallet",token,null,200);
        long category=call("POST","/api/admin/categories",admin,Map.of("name","测试分类"+System.nanoTime()),200).path("id").asLong();
        call("PUT","/api/admin/categories/"+category,admin,Map.of("name","已修改"+System.nanoTime(),"status","DISABLED"),200);
        call("DELETE","/api/admin/categories/"+category,admin,null,200);
        call("GET","/api/admin/stats",admin,null,200);
    }
    @Test void concurrentPeriodCreationDoesNotOverlap()throws Exception{
        String owner=register("v"+System.nanoTime());long item=call("POST","/api/items",owner,Map.of("title","时段测试","categoryId",1,"dailyPrice",1),200).path("id").asLong();
        var gate=new java.util.concurrent.CountDownLatch(1);var range=Map.of("startDate","2026-11-01","endDate","2026-11-03");
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{gate.await();return response("POST","/api/items/"+item+"/available-periods",owner,range).path("code").asInt();});
            var b=pool.submit(()->{gate.await();return response("POST","/api/items/"+item+"/available-periods",owner,range).path("code").asInt();});
            gate.countDown();var codes=new java.util.ArrayList<>(java.util.List.of(a.get(),b.get()));codes.sort(Integer::compareTo);assertEquals(java.util.List.of(200,409),codes);
        }
        call("PUT","/api/admin/items/"+item+"/status?delisted=true",admin(),null,200);
        call("PUT","/api/items/"+item+"/shelf?onShelf=true",owner,null,403);
    }
    @Test void completeRentalAndMoneyConservation() throws Exception {
        String n="x"+System.nanoTime(),owner=register(n+"o"),renter=register(n+"r");
        var item=call("POST","/api/items",owner,Map.of("title","集成测试相机","categoryId",1,"dailyPrice",10,"deposit",100),200);
        long id=item.path("id").asLong();assertTrue(id>0);
        call("POST","/api/items/"+id+"/available-periods",owner,Map.of("startDate","2026-01-01","endDate","2028-12-31"),200);
        var request=Map.of("itemId",id,"startDate","2026-11-01","endDate","2026-11-02");
        call("POST","/api/orders",owner,request,1006);
        call("POST","/api/orders",renter,request,1003);
        call("POST","/api/wallet/recharge?amount=1000",renter,null,200);
        call("POST","/api/wallet/recharge?amount=-1",renter,null,400);
        var order=call("POST","/api/orders",renter,request,200);long oid=order.path("id").asLong();assertTrue(oid>0);
        call("PUT","/api/orders/"+oid+"/confirm",renter,null,1014);
        call("POST","/api/reviews",renter,Map.of("orderId",oid,"score",5),1007);
        call("PUT","/api/orders/"+oid+"/confirm",owner,null,200);
        call("PUT","/api/orders/"+oid+"/confirm",owner,null,1005);
        call("POST","/api/orders",renter,request,1004);
        assertEquals(880,call("GET","/api/wallet",renter,null,200).path("balance").asDouble());
        call("PUT","/api/orders/"+oid+"/pick",renter,null,200);
        call("PUT","/api/orders/"+oid+"/return",renter,null,200);
        call("PUT","/api/orders/"+oid+"/finish",owner,null,200);
        assertEquals(980,call("GET","/api/wallet",renter,null,200).path("balance").asDouble());
        assertEquals(0,call("GET","/api/wallet",renter,null,200).path("frozenBalance").asDouble());
        assertEquals(20,call("GET","/api/wallet",owner,null,200).path("balance").asDouble());
        call("POST","/api/reviews",renter,Map.of("orderId",oid,"score",5,"content","很好"),200);
        call("POST","/api/reviews",renter,Map.of("orderId",oid,"score",5),1013);
        call("POST","/api/favorites/"+id,renter,null,200);
        assertTrue(call("GET","/api/favorites",renter,null,200).path("total").asInt()>0);
        call("DELETE","/api/favorites/"+id,renter,null,200);
    }
}
