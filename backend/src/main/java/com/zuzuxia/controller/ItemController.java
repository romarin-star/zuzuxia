package com.zuzuxia.controller;
import com.zuzuxia.common.*;
import com.zuzuxia.service.ItemService;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import java.nio.file.*;
import javax.imageio.ImageIO;
import static com.zuzuxia.service.Inputs.*;
import static com.zuzuxia.common.ResultCode.*;
@RestController @RequestMapping("/api")
public class ItemController {
    private final ItemService items;@Value("${upload.path}")String uploads;public ItemController(ItemService items){this.items=items;}
    @GetMapping("/categories")public Result<?> categories(){return Result.success(items.categories());}
    @GetMapping("/items")public Result<?> list(@RequestParam Map<String,String>q){return Result.success(items.list(q,"public"));}
    @GetMapping("/items/{id}")public Result<?> detail(@PathVariable long id){return Result.success(items.detail(id));}
    @GetMapping("/items/mine")public Result<?> mine(@RequestParam Map<String,String>q){return Result.success(items.list(q,"mine"));}
    @GetMapping("/items/user/{ownerId}")public Result<?> byUser(@PathVariable long ownerId,@RequestParam Map<String,String>q){
        Map<String,String> params=new LinkedHashMap<>(q);
        params.put("ownerId",String.valueOf(ownerId));
        return Result.success(items.list(params,"userPublic"));
    }
    @GetMapping("/items/hot")public Result<?> hot(@RequestParam Map<String,String>q){return Result.success(items.list(q,"hot").get("list"));}
    @GetMapping("/items/recommend")public Result<?> recommend(@RequestParam Map<String,String>q){return Result.success(items.list(q,"recommend").get("list"));}
    @PostMapping("/items")public Result<?> create(@RequestBody Map<String,Object>b){return Result.success(items.save(null,b));}
    @PutMapping("/items/{id}")public Result<?> update(@PathVariable long id,@RequestBody Map<String,Object>b){return Result.success(items.save(id,b));}
    @DeleteMapping("/items/{id}")public Result<?> delete(@PathVariable long id){items.delete(id);return Result.success();}
    @PutMapping("/items/{id}/shelf")public Result<?> shelf(@PathVariable long id,@RequestParam boolean onShelf){items.shelf(id,onShelf);return Result.success();}
    @PutMapping("/items/{id}/resubmit")public Result<?> resubmit(@PathVariable long id){return Result.success(items.resubmit(id));}
    @PutMapping("/items/{id}/rental-mode")public Result<?> rentalMode(@PathVariable long id,@RequestParam String rentalMode){return Result.success(items.updateRentalMode(id,rentalMode));}
    @GetMapping("/items/{id}/available-periods")public Result<?> periods(@PathVariable long id){return Result.success(items.periods(id));}
    @PostMapping("/items/{id}/available-periods")public Result<?> period(@PathVariable long id,@RequestBody Map<String,Object>b){return Result.success(items.addPeriod(id,b));}
    @DeleteMapping("/items/{id}/available-periods/{pid}")public Result<?> deletePeriod(@PathVariable long id,@PathVariable long pid){items.deletePeriod(id,pid);return Result.success();}
    @GetMapping("/favorites")public Result<?> favorites(@RequestParam Map<String,String>q){return Result.success(items.list(q,"favorites"));}
    @PostMapping("/favorites/{id}")public Result<?> favorite(@PathVariable long id){items.favorite(id,true);return Result.success();}
    @DeleteMapping("/favorites/{id}")public Result<?> unfavorite(@PathVariable long id){items.favorite(id,false);return Result.success();}
    @PostMapping("/items/{id}/images")public Result<?> upload(@PathVariable long id,@RequestParam MultipartFile file)throws Exception{
        items.own(id);require(!file.isEmpty()&&file.getSize()<=10*1024*1024,PARAM_ERROR);
        require(Set.of("image/png","image/jpeg","image/webp").contains(String.valueOf(file.getContentType())),PARAM_ERROR);
        var image=ImageIO.read(file.getInputStream());require(image!=null&&(long)image.getWidth()*image.getHeight()<=25000000,PARAM_ERROR);
        Path dir=Paths.get(uploads).toAbsolutePath().normalize();Files.createDirectories(dir);String name=UUID.randomUUID()+".png";
        ImageIO.write(image,"png",dir.resolve(name).toFile());String url="/uploads/"+name;items.image(id,url);return Result.success(Map.of("url",url));
    }
}
