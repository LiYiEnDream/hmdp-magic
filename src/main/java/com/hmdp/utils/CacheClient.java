package com.hmdp.utils;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.hmdp.entity.Shop;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static com.hmdp.utils.RedisConstants.*;

@Slf4j
@Component
public class CacheClient {
    //由于这个类只有一个构造期所以不需要注解引用stringRedisTemplate,
    //因为Spring底层会自动根据类型查找对应的bean对象
    private final StringRedisTemplate stringRedisTemplate;

    public CacheClient(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public void set (String key, Object value, Long time, TimeUnit unit){
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value), time, unit);
    }
    public void setWithLogicalExpire(String key, Object value, Long time, TimeUnit unit) {
        RedisData redisData = new RedisData();
        redisData.setData(value);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(unit.toSeconds(time)));
        //写入redis
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(redisData));
    }

    public <R,ID> R queryWithPassThrough(String keyPrefix , ID id, Class<R> type, Function<ID,R> dbFallback, Long time, TimeUnit unit){
        String key = keyPrefix + id;
        //从redis查询商铺缓存
        String json = stringRedisTemplate.opsForValue().get(key);
        //判断是否存在
        //isNotBlank()判断字符串是否为空或者空字符串或者null
        if(StrUtil.isNotBlank(json)){
            //存在直接返回

            return JSONUtil.toBean(json, type);
        }
        //判断命中的是否是空值,shopJson != null说明是空字符串"",是为缓存穿透所设计的
        if(json != null){
            return null;
        }

        //不存在，根据ID查询数据库
        R r = dbFallback.apply(id);
        //数据库也没有返回错误
        long ttl = CACHE_NULL_TTL*60 + RandomUtil.randomInt(0,300);
        if(r == null){
            //将key的空值传入redis,同时设定时间限制自动清除，防止高并发恶意的缓存穿透
            stringRedisTemplate.opsForValue().set(key,"",ttl, TimeUnit.SECONDS);
            return null;
        }
        //存在，写入redis
        this.set(key,r,time,unit);
        //返回
        return r;

    }
    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);
    public <R,ID> R queryWithLogicalExpire(String keyPrefix, ID id, Class<R> type,Function<ID,R> dbFallback, Long time, TimeUnit unit){
        String key = CACHE_SHOP_KEY + id;
        //从redis查询商铺缓存
        String json = stringRedisTemplate.opsForValue().get(key);
        //判断是否存在
        //isNotBlank()判断字符串是否为空或者空字符串或者null
        if(StrUtil.isBlank(json)){
            //不存在直接返回null
            return null;
        }
        //4、命中，需要将json反序列化为对象
        RedisData redisData = JSONUtil.toBean(json,RedisData.class);
        R r = JSONUtil.toBean((JSONObject) redisData.getData(), type);
        LocalDateTime expireTime = redisData.getExpireTime();
        //判断是否过期
        if(expireTime.isAfter(LocalDateTime.now())){
            //未过期直接返回商铺信息
            return r;
        }
        //已过期，需要缓存重建
        //获取互斥锁
        String lockKey = LOCK_SHOP_KEY + id;
        boolean isLock = tryLock(lockKey);
        //判断是否获取成功
        if(isLock){
            CACHE_REBUILD_EXECUTOR.submit(() -> {
                try {
                    R newData = dbFallback.apply(id);
                    if(newData != null){
                        this.setWithLogicalExpire(key, newData, time, unit);
                    }else{
                        // 【核心】数据库为空，缓存空值，防止缓存穿透
                        // 注意：这里设置较短的物理过期时间，比如 2 分钟
                        stringRedisTemplate.opsForValue().set(key,"",CACHE_NULL_TTL, TimeUnit.MINUTES);
                    }
                } catch (Exception e) {
                    log.error("缓存重建失败 - key: {}, id: {}", key, id, e);
                } finally {
                    unLock(lockKey);
                }
            });

            //失败, 返回旧的商铺信息

        }
        //返回
        return r;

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



}
