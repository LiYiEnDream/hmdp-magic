package com.hmdp.service.caffineCache;

import cn.hutool.json.JSONUtil;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.CacheLoader;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hmdp.dto.Result;
import com.hmdp.entity.Voucher;
import com.hmdp.mapper.VoucherMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.RedisConstants.*;

@Slf4j
@Component
public class VoucherCacheService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private VoucherMapper voucherMapper;

    private final Cache<Long, List<Voucher>> voucherCache;

    public VoucherCacheService() {
        this.voucherCache = Caffeine.newBuilder()
                .initialCapacity(50)
                .maximumSize(500)
                .expireAfterWrite(30, TimeUnit.MINUTES)
                .refreshAfterWrite(5, TimeUnit.SECONDS)
                .recordStats()
                .build(new CacheLoader<Long, List<Voucher>>() {
                    @Override
                    public List<Voucher> load(Long shopId) throws Exception {
                        log.debug("Caffeine缓存加载 - 店铺ID: {}", shopId);
                        return loadFromRedisOrDB(shopId);
                    }

                    @Override
                    public List<Voucher> reload(Long shopId, List<Voucher> oldValue) throws Exception {
                        log.info("异步刷新Caffeine缓存 - 店铺ID: {}", shopId);
                        try {
                            List<Voucher> newValue = loadFromRedisOrDB(shopId);
                            if (newValue != null && !newValue.isEmpty()) {
                                return newValue;
                            }
                        } catch (Exception e) {
                            log.error("异步刷新缓存失败 - 店铺ID: {}", shopId, e);
                        }
                        return oldValue;
                    }
                });
    }

    private List<Voucher> loadFromRedisOrDB(Long shopId) {
        String key = CACHE_SHOP_VOUCHER_KEY + shopId;

        // 从 Redis 查询
        String shopVouchersJson = stringRedisTemplate.opsForValue().get(key);
        if (shopVouchersJson != null && !shopVouchersJson.isEmpty()) {
            log.debug("Redis缓存命中 - 店铺ID: {}", shopId);
            List<Voucher> vouchers = JSONUtil.toList(shopVouchersJson, Voucher.class);
            return vouchers;
        }

        // 从数据库查询
        log.debug("从数据库查询店铺 {} 的优惠券列表", shopId);
        List<Voucher> vouchers = voucherMapper.queryVoucherOfShop(shopId);

        // ✅ 无论是否有数据，都写入 Redis（防止缓存穿透）
        if (vouchers != null && !vouchers.isEmpty()) {
            stringRedisTemplate.opsForValue().set(
                    key,
                    JSONUtil.toJsonStr(vouchers),
                    CACHE_SHOP_VOUCHER_TTL,
                    TimeUnit.MINUTES
            );
            log.debug("已写入Redis缓存 - 店铺ID: {}, 数量: {}", shopId, vouchers.size());
        } else {
            // 缓存空值，设置较短的过期时间（比如 5 分钟）
            stringRedisTemplate.opsForValue().set(
                    key,
                    "[]",  // 缓存空列表
                    5,     // 较短的过期时间
                    TimeUnit.MINUTES
            );
            log.debug("缓存空值 - 店铺ID: {}（防止缓存穿透）", shopId);
        }

        return vouchers;
    }

    public List<Voucher> queryVoucherOfShop(Long shopId) {
        return voucherCache.get(shopId, key -> loadFromRedisOrDB(key));
    }

    public void invalidate(Long shopId) {
        voucherCache.invalidate(shopId);
        log.debug("已清除Caffeine缓存 - 店铺ID: {}", shopId);
    }

    public void invalidateAll() {
        voucherCache.invalidateAll();
        log.debug("已清除所有Caffeine缓存");
    }

    public Object getStats() {
        return voucherCache.stats();
    }
}
