package com.hmdp.consumer;

import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.service.IVoucherService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
//还未实现恢复库存的功能
@Slf4j
@Component
public class OrderCancelConsumer {
    @Resource
    private IVoucherOrderService voucherOrderService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private IVoucherService voucherService;
    @Resource
    private ISeckillVoucherService seckillVoucher;

    @KafkaListener(topics = "order.cancel.topic", groupId = "order-cancel-group")
    public void handleOrderCancel(String orderIdStr){
        try {
            Long orderId = Long.parseLong(orderIdStr);
            log.info("[订单取消消费者]收到取消消息:orderId = {}",orderId);
            //对订单进行状态校验
            VoucherOrder order = voucherOrderService.getById(orderId);
            if(order == null){
                log.warn("[订单取消消费者]订单不存在:orderId = {}",orderId);
                return;
            }
            //如果订单状态不是未支付，直接跳过
            if(order.getStatus()!=1){
                log.info("[订单取消消费者]orderId={},status = {} 订单状态不是未支付，直接跳过取消操作",orderId,order.getStatus());
                return;
            }
            
            //✅ 利用乐观锁进行更新：把查和改放在同一次数据库操作中
            boolean updated = voucherOrderService.update()
                    .set("status",4)
                    .set("update_time", LocalDateTime.now())
                    .eq("id",orderId)
                    .eq("status",1)   // ✅ 关键：确保仍然是未支付状态
                    .update();
            if(updated){
                log.info("【订单自动取消】orderId={}, userId={}", orderId, order.getUserId());

                // ✅ 释放数据库库存（使用 seckill_voucher 表）
                boolean stockRestored = seckillVoucher.update()
                        .setSql("stock = stock + 1")
                        .eq("voucher_id", order.getVoucherId())
                        .update();

                if (stockRestored) {
                    log.info("【库存恢复】数据库库存已恢复: voucherId={}", order.getVoucherId());
                } else {
                    log.error("【库存恢复失败】数据库库存恢复失败: voucherId={}", order.getVoucherId());
                }

                // ✅ 释放 Redis 库存（key 与 Lua 脚本保持一致）
                String stockKey = "seckill:stock:" + order.getVoucherId();
                Long newStock = stringRedisTemplate.opsForValue().increment(stockKey);

                if (newStock != null) {
                    log.info("【库存恢复】Redis库存已恢复: voucherId={}, 当前库存={}",
                            order.getVoucherId(), newStock);
                } else {
                    log.error("【库存恢复失败】Redis库存恢复失败: voucherId={}", order.getVoucherId());
                }
                
                // TODO: 发送通知给用户
                // notifyUser(order.getUserId(), orderId);
            }else{
                log.info("【订单取消】订单已被其他线程处理（可能用户刚支付）: orderId={}", orderId);
            }
        } catch (NumberFormatException e) {
            log.error("【订单取消】处理失败: orderId={}", orderIdStr, e);
            //  抛异常，触发 Kafka 重试
            throw new RuntimeException(e);
        }


    }
}
