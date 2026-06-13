package com.hmdp.service.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.Voucher;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IVoucherService;
import com.hmdp.service.caffineCache.VoucherCacheService;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

import java.util.List;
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
public class VoucherServiceImpl extends ServiceImpl<VoucherMapper, Voucher> implements IVoucherService {

    @Resource
    private ISeckillVoucherService seckillVoucherService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private VoucherCacheService voucherCacheService;
    @Resource
    private RBloomFilter<Long> shopBloomFilter;
    @Override
    public Result queryVoucherOfShop(Long shopId) {
        //List<Voucher> vouchers = getBaseMapper().queryVoucherOfShop(shopId);
        //+redis
        // 查询优惠券信息
//        String key = CACHE_SHOP_VOUCHER_KEY+shopId;
//        String shopVouchersJson = stringRedisTemplate.opsForValue().get(key);
//        if(shopVouchersJson != null){
//            List<Voucher> shopVouchers = JSONUtil.toList(shopVouchersJson, Voucher.class);
//            return Result.ok(shopVouchers);
//        }
//        // 缓存中没有数据，查询数据库
//        List<Voucher> vouchers = getBaseMapper().queryVoucherOfShop(shopId);
//        //写入redis缓存
//        if(vouchers!=null && !vouchers.isEmpty()){
//            stringRedisTemplate.opsForValue().set(key,JSONUtil.toJsonStr(vouchers),CACHE_SHOP_VOUCHER_TTL, TimeUnit.MINUTES);
//        }
//        // 返回结果
//        return Result.ok(vouchers);
        //+redis+caffeine
        if(!shopBloomFilter.contains(shopId)){
            return Result.fail("布隆判定店铺不存在");
        }
        List<Voucher> vouchers = voucherCacheService.queryVoucherOfShop(shopId);
        return Result.ok(vouchers);
    }

    @Override
    @Transactional
    public void addSeckillVoucher(Voucher voucher) {
        // 保存优惠券
        save(voucher);
        // 保存秒杀信息
        SeckillVoucher seckillVoucher = new SeckillVoucher();
        seckillVoucher.setVoucherId(voucher.getId());
        seckillVoucher.setStock(voucher.getStock());
        seckillVoucher.setBeginTime(voucher.getBeginTime());
        seckillVoucher.setEndTime(voucher.getEndTime());
        seckillVoucherService.save(seckillVoucher);
        
        //添加秒杀劵的同时把秒杀库存添加到redis中
        stringRedisTemplate.opsForValue().set(SECKILL_STOCK_KEY+voucher.getId(),voucher.getStock().toString());
        
        // ✅ 删除 Caffeine 缓存（下次查询时会重新加载）
        voucherCacheService.invalidate(voucher.getShopId());
        
        // ✅ 删除 Redis 优惠券列表缓存（下次查询时会重新从数据库加载）
        String redisKey = CACHE_SHOP_VOUCHER_KEY + voucher.getShopId();
        stringRedisTemplate.delete(redisKey);
        
        log.info("添加秒杀券成功，已清除缓存: shopId={}, voucherId={}", 
            voucher.getShopId(), voucher.getId());
    }


}
