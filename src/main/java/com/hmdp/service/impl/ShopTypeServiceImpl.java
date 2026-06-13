package com.hmdp.service.impl;

import cn.hutool.core.util.RandomUtil;
import cn.hutool.json.JSONUtil;
import com.hmdp.dto.Result;
import com.hmdp.entity.ShopType;
import com.hmdp.mapper.ShopTypeMapper;
import com.hmdp.service.IShopTypeService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.RedisConstants.CACHE_SHOP_TYPE_KEY;
import static com.hmdp.utils.RedisConstants.CACHE_SHOP_TYPE_TTL;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopTypeServiceImpl extends ServiceImpl<ShopTypeMapper, ShopType> implements IShopTypeService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Override
    public Result queryTypeList() {
        String key = CACHE_SHOP_TYPE_KEY;
        //从redis缓存中获取商铺列表
        String shopTypeJson = stringRedisTemplate.opsForValue().get(key);
        //缓存中有数据，直接返回
        if(shopTypeJson != null){
            List<ShopType> shopTypeList = JSONUtil.toList(shopTypeJson, ShopType.class);
            return Result.ok(shopTypeList);
        }
        //缓存中没有数据，查询数据库
        List<ShopType> shopTypeList = query().orderByAsc("sort").list();
        //将数据库中查询的数据直接写入缓存
        long ttl = CACHE_SHOP_TYPE_TTL*60 + RandomUtil.randomInt(0,300);
        stringRedisTemplate.opsForValue().set(key,JSONUtil.toJsonStr(shopTypeList),ttl, TimeUnit.SECONDS);
        //返回
        return Result.ok(shopTypeList);


    }


}
