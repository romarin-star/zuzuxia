package com.zuzuxia.controller;

import com.zuzuxia.common.Result;
import com.zuzuxia.service.AddressService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 常用取件地址：列表 / 保存 / 删除 / 粘贴解析 */
@RestController
@RequestMapping("/api")
public class AddressController {

    private final AddressService addresses;

    public AddressController(AddressService addresses) {
        this.addresses = addresses;
    }

    @GetMapping("/addresses")
    public Result<?> list() {
        return Result.success(addresses.list());
    }

    @PostMapping("/addresses")
    public Result<?> save(@RequestBody Map<String, Object> body) {
        return Result.success(addresses.save(body));
    }

    @PutMapping("/addresses/{id}")
    public Result<?> update(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return Result.success(addresses.update(id, body));
    }

    @DeleteMapping("/addresses/{id}")
    public Result<?> delete(@PathVariable long id) {
        addresses.delete(id);
        return Result.success();
    }

    @PutMapping("/addresses/{id}/default")
    public Result<?> setDefault(@PathVariable long id, @RequestParam(defaultValue = "true") boolean on) {
        addresses.setDefault(id, on);
        return Result.success();
    }

    @PutMapping("/addresses/{id}/top")
    public Result<?> setTop(@PathVariable long id, @RequestParam(defaultValue = "true") boolean on) {
        addresses.setTop(id, on);
        return Result.success();
    }

    @PostMapping("/geo/parse")
    public Result<?> parse(@RequestBody Map<String, Object> body) {
        return Result.success(addresses.parse(String.valueOf(body.getOrDefault("text", ""))));
    }
}
