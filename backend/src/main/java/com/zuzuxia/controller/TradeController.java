package com.zuzuxia.controller;
import com.zuzuxia.common.Result;
import com.zuzuxia.service.*;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.Map;
@RestController @RequestMapping("/api")
public class TradeController {
    private final OrderService orders;private final WalletService wallet;private final ReviewService reviews;
    public TradeController(OrderService orders,WalletService wallet,ReviewService reviews){this.orders=orders;this.wallet=wallet;this.reviews=reviews;}
    @PostMapping("/orders")public Result<?> create(@RequestBody Map<String,Object>b){return Result.success(orders.create(b));}
    @GetMapping("/orders")public Result<?> list(@RequestParam Map<String,String>q){return Result.success(orders.list(q,false));}
    @GetMapping("/orders/summary")public Result<?> summary(@RequestParam(defaultValue="rented")String type){return Result.success(orders.summary(type));}
    @GetMapping("/orders/{id}")public Result<?> detail(@PathVariable long id){return Result.success(orders.detail(id));}
    @PutMapping("/orders/{id}/{action}")public Result<?> action(@PathVariable long id,@PathVariable String action,@RequestParam(required=false)String reason){return Result.success(orders.action(id,action,reason));}
    @GetMapping("/wallet")public Result<?> wallet(){return Result.success(wallet.wallet());}
    @PostMapping("/wallet/recharge")public Result<?> recharge(@RequestParam BigDecimal amount){return Result.success(wallet.recharge(amount));}
    @GetMapping("/wallet/transactions")public Result<?> ledger(@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="10")int size){return Result.success(wallet.transactions(page,size));}
    @PostMapping("/reviews")public Result<?> review(@RequestBody Map<String,Object>b){return Result.success(reviews.create(b));}
    @GetMapping("/reviews/item/{id}")public Result<?> itemReviews(@PathVariable long id,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="10")int size){return Result.success(reviews.list(id,true,page,size));}
    @GetMapping("/reviews/user/{id}")public Result<?> userReviews(@PathVariable long id,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="10")int size){return Result.success(reviews.list(id,false,page,size));}
}
