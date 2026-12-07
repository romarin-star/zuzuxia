package com.zuzuxia.controller;

import com.zuzuxia.common.Result;
import com.zuzuxia.service.AddressService;
import com.zuzuxia.service.GeoService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 常用取件地址：列表 / 保存 / 删除 / 粘贴解析 / IP 定位兜底 */
@RestController
@RequestMapping("/api")
public class AddressController {

    private final AddressService addresses;
    private final GeoService geo;

    public AddressController(AddressService addresses, GeoService geo) {
        this.addresses = addresses;
        this.geo = geo;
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

    @GetMapping("/geo/locate")
    public Result<?> locate(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        String ip = (forwarded != null && !forwarded.isBlank())
                ? forwarded.split(",")[0].trim()
                : request.getRemoteAddr();
        return Result.success(geo.locateByIp(ip));
    }

    @GetMapping("/geo/reverse")
    public Result<?> reverse(@RequestParam double lat, @RequestParam double lng) {
        return Result.success(geo.reverseGeocode(lat, lng));
    }

    @GetMapping("/geo/search")
    public Result<?> search(@RequestParam String q, @RequestParam(required = false, defaultValue = "") String region) {
        return Result.success(geo.searchPlaces(q, region));
    }
}
