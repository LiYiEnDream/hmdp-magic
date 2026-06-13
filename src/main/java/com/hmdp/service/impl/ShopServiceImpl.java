package com.hmdp.service.impl;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.IShopService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisData;
import com.hmdp.utils.SystemConstants;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.RedisConstants.*;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
public  class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private CacheClient cacheClient;
    @Resource
    private RBloomFilter <Long> shopBloomFilter;

    @Override
    public Result queryById(Long id) {
        //Shop shop = cacheClient.queryWithPassThrough(CACHE_SHOP_KEY,id,Shop.class,this::getById,CACHE_SHOP_TTL,TimeUnit.MINUTES);
        //缓存穿透
        //Shop shop = queryWithPassThrough(id);
        //互斥锁解决缓存击穿
        //  Shop shop = queryWithMutex(id);
        //逻辑过期解决缓存击穿
        //Shop shop = queryWithLogicalExpire(id);
        if(!shopBloomFilter.contains(id)){
            return Result.fail("布隆判定商铺不存在");
        }
        Shop shop = cacheClient.queryWithLogicalExpire(CACHE_SHOP_KEY,id,Shop.class,this::getById,CACHE_SHOP_TTL,TimeUnit.MINUTES);
        if(shop == null){
            return Result.fail("店铺不存在");
        }
        return Result.ok(shop);
    }

    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);
    public Shop queryWithLogicalExpire(Long id){
        String key = CACHE_SHOP_KEY + id;
        //从redis查询商铺缓存
        String shopJson = stringRedisTemplate.opsForValue().get(key);
        //判断是否存在
        //isNotBlank()判断字符串是否为空或者空字符串或者null
        if(StrUtil.isBlank(shopJson)){
            //不存在直接返回null
            return null;
        }
        //4、命中，需要将json反序列化为对象
        RedisData redisData = JSONUtil.toBean(shopJson,RedisData.class);
        Shop shop = JSONUtil.toBean((JSONObject) redisData.getData(), Shop.class);
        LocalDateTime expireTime = redisData.getExpireTime();
        //判断是否过期
        if(expireTime.isAfter(LocalDateTime.now())){
            //未过期直接返回商铺信息
            return shop;
        }
        //已过期，需要缓存重建
        //获取互斥锁
        String lockKey = LOCK_SHOP_KEY + id;
        boolean isLock = tryLock(lockKey);
        //判断是否获取成功
        if(isLock){
            //成功，则开启独立线程，实现缓存重建
            CACHE_REBUILD_EXECUTOR.submit(() -> {
                try {
                    this.saveShop2Redis(id, 20L);
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                } finally {
                    unLock(lockKey);
                }
            });

            //失败, 返回旧的商铺信息

        }
        //返回
        return shop;

    }
    public Shop queryWithMutex(Long id){
        String key = CACHE_SHOP_KEY + id;
        //从redis查询商铺缓存
        String shopJson = stringRedisTemplate.opsForValue().get(key);
        //判断是否存在
        //isNotBlank()判断字符串是否为空或者空字符串或者null
        if(StrUtil.isNotBlank(shopJson)){
            //存在直接返回

            return JSONUtil.toBean(shopJson, Shop.class);
        }
        //判断命中的是否是空值,shopJson != null说明是空字符串"",是为缓存穿透所设计的
        if(shopJson != null){
            return null;
        }
        //实现缓存重建，防止缓存击穿
        String lockKey = null;
        Shop shop = null;
        try {
            //1、获取互斥锁
            lockKey =  LOCK_SHOP_KEY + id;
            boolean isLock = tryLock(lockKey);
            //2、判断是否获取成功
            if(!isLock){
                //3、失败则休眠后重试
                Thread.sleep(50);
                queryWithMutex(id);
            }

            //4、成功，根据id查询数据库
            shop = getById(id);
            //因为数据库在本地所以重建查询会很快就结束
            //为模拟较复杂的重建过程可以使用休眠sleep来模拟延迟
            Thread.sleep(200);

            //数据库也没有返回错误
            long ttl = CACHE_SHOP_TTL*60 + RandomUtil.randomInt(0,300);
            if(shop == null){
                //将key的空值传入redis,同时设定时间限制自动清除，防止高并发恶意的缓存穿透
                stringRedisTemplate.opsForValue().set(key,"",ttl, TimeUnit.SECONDS);
                return null;
            }
            //存在，写入redis
            stringRedisTemplate.opsForValue().set(key,JSONUtil.toJsonStr(shop),ttl, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            //释放互斥锁
            unLock(lockKey);
            //unlock放finally块，是为了避免死锁
        }

        //返回
        return shop;

    }

     public Shop queryWithPassThrough(Long id){
         String key = CACHE_SHOP_KEY + id;
         //从redis查询商铺缓存
         String shopJson = stringRedisTemplate.opsForValue().get(key);
         //判断是否存在
         //isNotBlank()判断字符串是否为空或者空字符串或者null
         if(StrUtil.isNotBlank(shopJson)){
             //存在直接返回

             return JSONUtil.toBean(shopJson, Shop.class);
         }
         //判断命中的是否是空值,shopJson != null说明是空字符串"",是为缓存穿透所设计的
         if(shopJson != null){
             return null;
         }

         //不存在，根据ID查询数据库
         Shop shop = getById(id);
         //数据库也没有返回错误
         long ttl = CACHE_SHOP_TTL*60 + RandomUtil.randomInt(0,300);
         if(shop == null){
             //将key的空值传入redis,同时设定时间限制自动清除，防止高并发恶意的缓存穿透
             stringRedisTemplate.opsForValue().set(key,"",ttl, TimeUnit.SECONDS);
             return null;
         }
         //存在，写入redis
         stringRedisTemplate.opsForValue().set(key,JSONUtil.toJsonStr(shop),ttl, TimeUnit.SECONDS);
         //返回
         return shop;

     }
    private boolean tryLock(String key){
        //因为setIfAbsent()返回值是Boolean对象，这个对象有可能是空的
        // 所以用BooleanUtil.isTrue()转换成boolean避免空指针异常
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key,"1",10,TimeUnit.SECONDS);
        return BooleanUtil.isTrue(flag);
    }

    private void unLock(String key){
        stringRedisTemplate.delete(key);
    }

    public void saveShop2Redis(Long id,Long expireSeconds) throws InterruptedException {
        //模拟重建过程，添加缓存延迟
        Thread.sleep(200);
        //1、查询店铺数据
        Shop shop = getById(id);
        //2、封装逻辑过期时间
        RedisData redisData = new RedisData();
        redisData.setData(shop);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(expireSeconds));
        //3、保存到redis
        stringRedisTemplate.opsForValue().set(CACHE_SHOP_KEY + id,JSONUtil.toJsonStr(redisData));


    }
    @Override
    @Transactional
    public Result update(Shop shop){
        Long id = shop.getId();
        if(id == null){
            return Result.fail("店铺ID不能为空");
        }
        //更新数据库
        updateById( shop);
        //删除缓存
        stringRedisTemplate.delete(CACHE_SHOP_KEY + id);

        return Result.ok("店铺更新成功");


    }

    @Override
    public Result queryShopByType(Integer typeId, Integer current, Double x, Double y) {
        //是判断是否根据坐标查询
        if(x==null||y==null){
            //无需按照坐标查询，直接查数据库
            Page<Shop> page = query()
                    .eq("type_id", typeId)
                    .page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE));
            return Result.ok(page.getRecords());
        }

        //计算分页参数
        int from = (current - 1) * SystemConstants.DEFAULT_PAGE_SIZE;
        int end = current * SystemConstants.DEFAULT_PAGE_SIZE;

        //查询redis，按照距离排序，分页，结果：shopId,distance
        String key = SHOP_GEO_KEY + typeId;
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = stringRedisTemplate.opsForGeo().search(
                key,
                GeoReference.fromCoordinate(x, y),
                new Distance(5000),
                RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().limit(end)
        );
        //解析出id
        if(results == null){
            return Result.ok(Collections.emptyList());
        }
        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> list = results.getContent();
        //截取从from到end的部分
        List<Long> ids = new ArrayList<>(list.size());
        Map<String,Distance> distanceMap = new HashMap<>(list.size());
        if(list.size() <= from){
            return Result.ok(Collections.emptyList());
        }
        list.stream().skip(from).forEach(result -> {
            //获取店铺id
            String shopIdStr = result.getContent().getName();
            ids.add(Long.valueOf(shopIdStr));
            //获取距离
            Distance distance = result.getDistance();
            distanceMap.put(shopIdStr,distance);
        });
        //根据id查询商铺
        String idStr = StrUtil.join(",", ids);
        List<Shop> shops =  query().in("id",ids).last("ORDER BY FIELD(id,"+idStr +")").list();
        for (Shop shop : shops) {
            shop.setDistance(distanceMap.get(shop.getId().toString()).getValue());
            
        }
        return Result.ok(shops);
    }

    @Override
    public Result saveShop(Shop shop) {
      boolean result =  save(shop);
      if(!result){
          return Result.fail("保存商铺失败");
      }
      Long shopId = shop.getId();
      if(shopId != null){
          shopBloomFilter.add(shopId);
          log.info("商铺Id{}已添加到布隆过滤器",shopId);

      }
      return Result.ok(shopId);

    }
}
