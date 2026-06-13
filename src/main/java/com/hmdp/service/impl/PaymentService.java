package com.hmdp.service.impl;

import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.service.IVoucherOrderService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class PaymentService {

    @Resource
    private IVoucherOrderService voucherOrderService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    
    @Resource
    private RedissonClient redissonClient;  // ✅ 注入 Redisson

    /**
     * 用户支付成功
     */
    @Transactional
    public Result payOrder(Long orderId) {
        String lockKey = "lock:order:pay:" + orderId;
        RLock lock = redissonClient.getLock(lockKey);
        
        try {
            // ✅ 尝试获取锁，最多等待 3 秒，锁定 10 秒
            boolean isLocked = lock.tryLock(3, 10, TimeUnit.SECONDS);
            if (!isLocked) {
                log.warn("【支付失败】系统繁忙，请稍后重试: orderId={}", orderId);
                return Result.fail("系统繁忙，请稍后重试");
            }
            
            try {
                // ✅ 在锁的保护下执行支付逻辑
                
                // 1. 先从延迟队列删除（防止定时任务扫描到）
                String zsetKey = "order:delay:queue";
                Long removedCount = stringRedisTemplate.opsForZSet().remove(zsetKey, String.valueOf(orderId));
                
                // ✅ 判断返回值：如果返回 0，说明订单不在延迟队列中
                if (removedCount == null || removedCount == 0) {
                    log.warn("【支付失败】订单不在延迟队列中，可能已超时取消: orderId={}", orderId);
                    
                    // ✅ 二次确认：检查订单状态
                    VoucherOrder order = voucherOrderService.getById(orderId);
                    if (order != null && order.getStatus() == 4) {
                        return Result.fail("订单已超时取消，无法支付");
                    }
                    return Result.fail("订单状态异常，支付失败，请查看订单状态");
                } else {
                    log.info("【支付回调】订单已从延迟队列移除: orderId={}", orderId);
                    //移除了为什么不返回支付失败
                }
                
                // 2. 更新订单状态为已支付
                boolean updated = voucherOrderService.update()
                    .set("status", 2)  // 2-已支付
                    .eq("id", orderId)
                    .eq("status", 1)   // 确保当前是未支付状态
                    .update();
                
                if (!updated) {
                    log.warn("【支付失败】订单状态异常，可能已被取消: orderId={}", orderId);
                    
                    // ✅ 查询当前状态，给用户明确提示
                    VoucherOrder order = voucherOrderService.getById(orderId);
                    if (order != null) {
                        log.info("【支付失败】订单状态异常，可能已被取消: orderId={}, status={}", orderId, order.getStatus());
                        return Result.fail("订单状态:"+order.getStatus()+"，不是待支付状态，支付失败.");
                    }
                    
                    return Result.fail("订单状态异常，支付失败，请查看订单状态");
                }
                
                log.info("【支付成功】orderId={}", orderId);
                return Result.ok("支付成功");
                
            } finally {
                // ✅ 确保锁被释放
                if (lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
            }
            
        } catch (InterruptedException e) {
            log.error("【支付失败】获取锁被中断: orderId={}", orderId, e);
            Thread.currentThread().interrupt();
            return Result.fail("系统异常");
        }
    }
}
