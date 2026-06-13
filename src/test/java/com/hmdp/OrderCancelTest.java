package com.hmdp;

import com.hmdp.entity.VoucherOrder;
import com.hmdp.service.IVoucherOrderService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

/**
 * 订单自动取消功能测试
 */
@Slf4j
@SpringBootTest
public class OrderCancelTest {

    @Resource
    private IVoucherOrderService voucherOrderService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 测试1：模拟创建超时订单，验证是否被自动取消
     */
    @Test
    public void testOrderAutoCancel() throws InterruptedException {
        log.info("========== 开始测试订单自动取消 ==========");

        // 1. 创建一个测试订单（状态为未支付）
        VoucherOrder order = new VoucherOrder();
        order.setId(999999L);  // 测试订单ID
        order.setUserId(2L);
        order.setVoucherId(12L);
        order.setStatus(1);  // 1-未支付
        order.setCreateTime(LocalDateTime.now().minusMinutes(31));  // 31分钟前创建（已超时）

        // 保存订单到数据库
        boolean saved = voucherOrderService.save(order);
        log.info("测试订单创建结果: {}", saved ? "成功" : "失败");

        // 2. 将订单加入延迟队列（模拟下单时的操作）
        String zsetKey = "order:delay:queue";
        double score = System.currentTimeMillis() - 5 * 1000;  // 1分钟前到期（立即触发）
        stringRedisTemplate.opsForZSet().add(zsetKey, String.valueOf(order.getId()), score);
        log.info("订单已加入延迟队列: orderId={}", order.getId());

        // 3. 等待定时任务执行（最多等待 10 秒）
        log.info("等待定时任务执行...");
        for (int i = 0; i < 10; i++) {
            Thread.sleep(1000);

            // 检查订单状态
            VoucherOrder updatedOrder = voucherOrderService.getById(order.getId());
            if (updatedOrder != null && updatedOrder.getStatus() == 4) {
                log.info("✅ 订单已被自动取消！orderId={}, status={}",
                        updatedOrder.getId(), updatedOrder.getStatus());
                break;
            }
            log.info("第 {} 秒检查：订单状态仍为 {}", i + 1, updatedOrder.getStatus());
        }

        // 4. 验证结果
        VoucherOrder finalOrder = voucherOrderService.getById(order.getId());
        if (finalOrder.getStatus() == 4) {
            log.info("✅ 测试通过：订单已成功取消");
        } else {
            log.error("❌ 测试失败：订单状态为 {}，期望为 4", finalOrder.getStatus());
        }

        // 5. 清理测试数据
        cleanupTestData(order.getId());

        log.info("========== 测试结束 ==========");
    }

    /**
     * 测试2：模拟支付成功的订单，验证不会被取消
     */
    @Test
    public void testPaidOrderNotCancelled() throws InterruptedException {
        log.info("========== 开始测试已支付订单不会被取消 ==========");

        // 1. 创建一个已支付的测试订单
        VoucherOrder order = new VoucherOrder();
        order.setId(999998L);
        order.setUserId(1L);
        order.setVoucherId(1L);
        order.setStatus(2);  // 2-已支付
        order.setCreateTime(LocalDateTime.now().minusMinutes(31));

        voucherOrderService.save(order);
        log.info("测试订单创建结果: 已支付状态");

        // 2. 将订单加入延迟队列
        String zsetKey = "order:delay:queue";
        double score = System.currentTimeMillis() - 60 * 1000;
        stringRedisTemplate.opsForZSet().add(zsetKey, String.valueOf(order.getId()), score);
        log.info("订单已加入延迟队列: orderId={}", order.getId());

        // 3. 等待定时任务执行
        Thread.sleep(6000);

        // 4. 验证订单状态未改变
        VoucherOrder finalOrder = voucherOrderService.getById(order.getId());
        if (finalOrder.getStatus() == 2) {
            log.info("✅ 测试通过：已支付订单未被取消，status={}", finalOrder.getStatus());
        } else {
            log.error("❌ 测试失败：订单状态变为 {}", finalOrder.getStatus());
        }

        // 5. 清理测试数据
        cleanupTestData(order.getId());

        log.info("========== 测试结束 ==========");
    }

    /**
     * 测试3：模拟用户在超时前支付，验证订单从延迟队列中移除
     */
    @Test
    public void testOrderRemovedFromDelayQueueOnPayment() {
        log.info("========== 开始测试支付后从延迟队列移除 ==========");

        // 1. 创建测试订单
        VoucherOrder order = new VoucherOrder();
        order.setId(999997L);
        order.setUserId(1L);
        order.setVoucherId(1L);
        order.setStatus(1);  // 未支付
        order.setCreateTime(LocalDateTime.now());

        voucherOrderService.save(order);

        // 2. 加入延迟队列
        String zsetKey = "order:delay:queue";
        double score = System.currentTimeMillis() + 30 * 60 * 1000;  // 30分钟后
        stringRedisTemplate.opsForZSet().add(zsetKey, String.valueOf(order.getId()), score);
        log.info("订单已加入延迟队列");

        // 3. 模拟用户支付
        order.setStatus(2);  // 改为已支付
        voucherOrderService.updateById(order);

        // 4. 从延迟队列中移除
        stringRedisTemplate.opsForZSet().remove(zsetKey, String.valueOf(order.getId()));
        log.info("订单已从延迟队列移除（模拟支付回调）");

        // 5. 验证订单不在延迟队列中
        Double memberScore = stringRedisTemplate.opsForZSet().score(zsetKey, String.valueOf(order.getId()));
        if (memberScore == null) {
            log.info("✅ 测试通过：订单已成功从延迟队列移除");
        } else {
            log.error("❌ 测试失败：订单仍在延迟队列中");
        }

        // 6. 清理测试数据
        cleanupTestData(order.getId());

        log.info("========== 测试结束 ==========");
    }

    /**
     * 测试4：批量超时订单取消
     */
    @Test
    public void testBatchOrderCancel() throws InterruptedException {
        log.info("========== 开始测试批量订单取消 ==========");

        String zsetKey = "order:delay:queue";

        // 1. 创建 10 个超时订单
        for (int i = 0; i < 10; i++) {
            Long orderId = 999900L + i;
            VoucherOrder order = new VoucherOrder();
            order.setId(orderId);
            order.setUserId(1L + i);
            order.setVoucherId(1L);
            order.setStatus(1);  // 未支付
            order.setCreateTime(LocalDateTime.now().minusMinutes(31));

            voucherOrderService.save(order);

            // 加入延迟队列（已超时）
            double score = System.currentTimeMillis() - 60 * 1000;
            stringRedisTemplate.opsForZSet().add(zsetKey, String.valueOf(orderId), score);
        }
        log.info("已创建 10 个超时订单并加入延迟队列");

        // 2. 等待定时任务执行
        Thread.sleep(10000);

        // 3. 统计取消的订单数量
        int cancelledCount = 0;
        for (int i = 0; i < 10; i++) {
            Long orderId = 999900L + i;
            VoucherOrder order = voucherOrderService.getById(orderId);
            if (order != null && order.getStatus() == 4) {
                cancelledCount++;
            }
        }

        log.info("批量取消结果：{}/10 个订单已被取消", cancelledCount);

        if (cancelledCount == 10) {
            log.info("✅ 测试通过：所有超时订单都被成功取消");
        } else {
            log.warn("⚠️ 部分订单未被取消，可能需要更多等待时间");
        }

        // 4. 清理测试数据
        for (int i = 0; i < 10; i++) {
            cleanupTestData(999900L + i);
        }

        log.info("========== 测试结束 ==========");
    }

    /**
     * 清理测试数据
     */
    private void cleanupTestData(Long orderId) {
        try {
            // 删除数据库中的订单
            voucherOrderService.removeById(orderId);

            // 从延迟队列中移除
            String zsetKey = "order:delay:queue";
            stringRedisTemplate.opsForZSet().remove(zsetKey, String.valueOf(orderId));

            log.debug("测试数据已清理: orderId={}", orderId);
        } catch (Exception e) {
            log.warn("清理测试数据失败: orderId={}", orderId, e);
        }
    }
}
