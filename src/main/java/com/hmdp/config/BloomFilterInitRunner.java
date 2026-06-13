package com.hmdp.config;

import com.hmdp.mapper.ShopMapper;
import com.hmdp.mapper.UserMapper;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.entity.Shop;
import com.hmdp.entity.User;
import com.hmdp.entity.Voucher;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.util.List;

@Slf4j
@Component
public class BloomFilterInitRunner implements CommandLineRunner {
//    Spring Boot 启动流程：
//            1. 加载配置
//2. 创建 Bean
//3. 初始化上下文
//4.  执行所有 CommandLineRunner
//5. 应用启动完成，开始接收请求


    @Resource
    private RBloomFilter<Long> shopBloomFilter;

    @Resource
    private RBloomFilter<Long> voucherBloomFilter;

    @Resource
    private ShopMapper shopMapper;

    @Resource
    private VoucherMapper voucherMapper;

    @Override
    public void run(String... args) {
        log.info("开始初始化所有布隆过滤器...");

        // 初始化商铺布隆过滤器
        initShopBloomFilter();

        // 初始化用户布隆过滤器
       // initUserBloomFilter();

        // 初始化优惠券布隆过滤器
        initVoucherBloomFilter();

        log.info("所有布隆过滤器初始化完成！");
    }

    private void initShopBloomFilter() {
        List<Shop> shops = shopMapper.selectList(null);
        List<Long> ids = shops.stream().map(Shop::getId).toList();

        for (Long id : ids) {
            shopBloomFilter.add(id);
        }

        log.info("商铺布隆过滤器初始化完成，共加载 {} 个商铺ID", ids.size());
    }

//    private void initUserBloomFilter() {
//        List<User> users = userMapper.selectList(null);
//        List<Long> ids = users.stream().map(User::getId).toList();
//
//        for (Long id : ids) {
//            userBloomFilter.add(id);
//        }
//
//        log.info("用户布隆过滤器初始化完成，共加载 {} 个用户ID", ids.size());
//    }

    private void initVoucherBloomFilter() {
        List<Voucher> vouchers = voucherMapper.selectList(null);
        List<Long> ids = vouchers.stream().map(Voucher::getId).toList();

        for (Long id : ids) {
            voucherBloomFilter.add(id);
        }

        log.info("优惠券布隆过滤器初始化完成，共加载 {} 个优惠券ID", ids.size());
    }
}
