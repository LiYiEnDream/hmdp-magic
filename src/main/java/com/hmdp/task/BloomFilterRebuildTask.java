package com.hmdp.task;

import com.hmdp.entity.Shop;
import com.hmdp.service.IShopService;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.util.List;

@Slf4j
@Component
public class BloomFilterRebuildTask {

    @Resource
    private RedissonClient redissonClient;

    @Resource
    private IShopService shopService;

    /**
     * 每天凌晨2点重建商铺布隆过滤器
     */
    @Scheduled(cron = "0 0 2 * * ?")
    public void rebuildShopBloomFilter() {
        log.info("开始重建商铺布隆过滤器...");

        try {
            // 1. 创建新的布隆过滤器
            RBloomFilter<Long> newFilter = redissonClient.getBloomFilter("shop:bloom:filter:new");
            newFilter.tryInit(100000L, 0.01);

            // 2. 从数据库加载有效数据
            List<Shop> validShops = shopService.lambdaQuery()
                    .list();

            for (Shop shop : validShops) {
                newFilter.add(shop.getId());
            }

            // 3. 替换旧的布隆过滤器
            RBloomFilter<Long> oldFilter = redissonClient.getBloomFilter("shop:bloom:filter");
            oldFilter.delete();
            newFilter.rename("shop:bloom:filter");

            log.info("商铺布隆过滤器重建完成，共 {} 个有效商铺", validShops.size());

        } catch (Exception e) {
            log.error("商铺布隆过滤器重建失败", e);
        }
    }
}
