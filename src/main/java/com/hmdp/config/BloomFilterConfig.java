package com.hmdp.config;

import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.Resource;

@Configuration
public class BloomFilterConfig {

    @Resource
    private RedissonClient redissonClient;

    /**
     * 商铺布隆过滤器
     */
    @Bean
    public RBloomFilter<Long> shopBloomFilter() {
        RBloomFilter<Long> bloomFilter = redissonClient.getBloomFilter("shop:bloom:filter");
        bloomFilter.tryInit(100000L, 0.01);
        return bloomFilter;
    }

//    /**
//     * 用户布隆过滤器
//     */
//    @Bean
//    public RBloomFilter<Long> userBloomFilter() {
//        RBloomFilter<Long> bloomFilter = redissonClient.getBloomFilter("user:bloom:filter");
//        bloomFilter.tryInit(50000L, 0.01);
//        return bloomFilter;
//    }

    /**
     * 优惠券布隆过滤器
     */
    @Bean
    public RBloomFilter<Long> voucherBloomFilter() {
        RBloomFilter<Long> bloomFilter = redissonClient.getBloomFilter("voucher:bloom:filter");
        bloomFilter.tryInit(200000L, 0.001); // 更高精度
        return bloomFilter;
    }
}
