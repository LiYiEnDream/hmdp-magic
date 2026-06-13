package com.hmdp;

import com.hmdp.service.caffineCache.VoucherCacheService;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
public class CaffeineTest {
    @Resource
    private VoucherCacheService voucherCacheService;
    @Test
    void testVoucherCaffeineCache() {
        voucherCacheService.invalidateAll();

    }
}
