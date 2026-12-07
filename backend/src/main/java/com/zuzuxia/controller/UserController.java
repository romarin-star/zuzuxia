package com.zuzuxia.controller;
import com.zuzuxia.common.Result;
import com.zuzuxia.service.UserService;
import com.zuzuxia.security.UserContext;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.Map;
@RestController @RequestMapping("/api")
public class UserController {
    private final UserService users;public UserController(UserService users){this.users=users;}
    @PostMapping("/auth/register") public Result<?> register(@RequestBody Map<String,Object>b){return Result.success(users.register(b));}
    @PostMapping("/auth/login") public Result<?> login(@RequestBody Map<String,Object>b){return Result.success(users.login(b));}
    @GetMapping("/auth/me") public Result<?> me(){return Result.success(users.me());}
    @PutMapping("/user/profile") public Result<?> profile(@RequestBody Map<String,Object>b){users.profile(b);return Result.success();}
    @PutMapping("/user/password") public Result<?> password(@RequestBody Map<String,Object>b){users.password(b);return Result.success();}
    @PostMapping("/user/avatar") public Result<?> avatar(@RequestParam MultipartFile file){return Result.success(users.avatar(file));}
    @DeleteMapping("/user/avatar") public Result<?> clearAvatar(){return Result.success(users.clearAvatar());}
    @GetMapping("/user/me/credit") public Result<?> credit(){return Result.success(users.credit(UserContext.requireUserId()));}
    @GetMapping("/user/realname") public Result<?> realname(){return Result.success(users.realname());}
    @PostMapping("/user/realname") public Result<?> submitRealname(@RequestBody Map<String,Object>b){return Result.success(users.submitRealname(b));}
    @GetMapping("/user/{id}/credit") public Result<?> credit(@PathVariable long id){return Result.success(users.credit(id));}
    @GetMapping("/users/search") public Result<?> search(@RequestParam String keyword, @RequestParam(defaultValue = "8") int limit){return Result.success(users.search(keyword, limit));}
}
