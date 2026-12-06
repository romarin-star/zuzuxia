package com.zuzuxia.controller;
import com.zuzuxia.common.Result;
import com.zuzuxia.service.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestController @RequestMapping("/api/admin")
public class AdminController {
    private final AdminService admin;private final ItemService items;private final OrderService orders;
    public AdminController(AdminService admin,ItemService items,OrderService orders){this.admin=admin;this.items=items;this.orders=orders;}
    @GetMapping("/stats")public Result<?> stats(){return Result.success(admin.stats());}
    @GetMapping("/users")public Result<?> users(@RequestParam Map<String,String>q){return Result.success(admin.users(q));}
    @PutMapping("/users/{id}/status")public Result<?> ban(@PathVariable long id,@RequestParam boolean banned){admin.ban(id,banned);return Result.success();}
    @GetMapping("/items")public Result<?> items(@RequestParam Map<String,String>q){return Result.success(items.list(q,"admin"));}
    @PutMapping("/items/{id}/status")public Result<?> delist(@PathVariable long id,@RequestParam boolean delisted){admin.delist(id,delisted);return Result.success();}
    @GetMapping("/item-audits")public Result<?> audits(@RequestParam Map<String,String>q){return Result.success(items.auditList(q));}
    @PutMapping("/item-audits/{id}")public Result<?> audit(@PathVariable long id,@RequestParam boolean approved,@RequestParam(required=false) String reason){items.audit(id,approved,reason);return Result.success();}
    @GetMapping("/realnames")public Result<?> realnames(@RequestParam Map<String,String>q){return Result.success(admin.realnames(q));}
    @PutMapping("/realnames/{id}")public Result<?> auditRealname(@PathVariable long id,@RequestParam boolean approved,@RequestParam(required=false) String reason){admin.auditRealname(id,approved,reason);return Result.success();}
    @GetMapping("/orders")public Result<?> orders(@RequestParam Map<String,String>q){return Result.success(orders.list(q,true));}
    @PutMapping("/orders/{id}/deduct")public Result<?> deduct(@PathVariable long id,@RequestBody Map<String,Object>b){orders.deduct(id,b);return Result.success();}
    @PutMapping("/orders/{id}/resolve")public Result<?> resolve(@PathVariable long id,@RequestBody(required=false) Map<String,Object>b){return Result.success(orders.resolveDispute(id,b==null?Map.of():b));}
    @GetMapping("/categories")public Result<?> categories(){return Result.success(admin.categories());}
    @PostMapping("/categories")public Result<?> category(@RequestBody Map<String,Object>b){return Result.success(admin.category(null,b));}
    @PutMapping("/categories/{id}")public Result<?> category(@PathVariable long id,@RequestBody Map<String,Object>b){return Result.success(admin.category(id,b));}
    @DeleteMapping("/categories/{id}")public Result<?> delete(@PathVariable long id){admin.deleteCategory(id);return Result.success();}
}
