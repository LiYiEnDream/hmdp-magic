package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.RandomUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.TokenDTO;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.User;
import com.hmdp.mapper.UserMapper;
import com.hmdp.service.IUserService;
import com.hmdp.utils.JwtUtil;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RegexUtils;
import com.hmdp.utils.UserHolder;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.RedisConstants.*;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private JwtUtil jwtUtil;
    @Resource
    private TokenBlacklistService blacklistService;
    @Override
    public Result sendCode(String phone) {
        if(RegexUtils.isPhoneInvalid(phone)){
            return Result.fail("手机号格式错误");
        }

        //符合格式，生成验证码
        String code = RandomUtil.randomNumbers(6);
        //保存验证码到redis
        stringRedisTemplate.opsForValue().set( LOGIN_CODE_KEY+phone,code,LOGIN_CODE_TTL, TimeUnit.MINUTES);
        //发送验证码
        log.debug("发送验证码成功，验证码：{}",code);
        //返回ok
        return Result.ok("发送验证码成功");
    }

    @Override
    public Result login(LoginFormDTO loginForm) {
        //校验手机号
        String phone = loginForm.getPhone();
        if(RegexUtils.isPhoneInvalid( phone)){
            return Result.fail("手机号格式错误");
        }

        //从redis获取验证码，校验验证码
        Object cacheCode = stringRedisTemplate.opsForValue().get(LOGIN_CODE_KEY+phone);
        String code = loginForm.getCode();
        if(cacheCode == null|| !cacheCode.toString().equals(code)){
            //不一致
            return Result.fail("验证码错误");
        }
        //一致，根据手机号查询用户 select * from tb_user where phone = ?
        User user = query().eq("phone",phone).one();

        //判断用户是否存在
        if (user == null){
            //不存在创建新用户并保存
            user = createUserWithPhone(phone);
        }

        //保存用户信息到redis
        //随机生成token，作为登录令牌
       // String token = UUID.randomUUID().toString(true);

        //将user对象作为hash存储
        UserDTO userDTO = BeanUtil.copyProperties(user, UserDTO.class);
        Map<String,Object> userMap = BeanUtil.beanToMap(userDTO,new HashMap<>(),
                CopyOptions.create()
                        .setIgnoreNullValue(true)
                        .setFieldValueEditor((fieldName,fildValue)-> fildValue.toString()));

        //返回token
        //stringRedisTemplate.opsForHash().putAll("login:token:"+token,userMap);
        //设置token有效期
        //String tokenKey = LOGIN_USER_KEY+token;
        //stringRedisTemplate.expire(tokenKey,LOGIN_USER_TTL,TimeUnit.MINUTES);
        //log.debug("用户登录成功：{}",user);
        String accessToken = jwtUtil.generateAccessToken(userDTO.getId());
        String refreshToken = jwtUtil.generateRefreshToken(userDTO.getId());
        stringRedisTemplate.opsForValue().set(
                REFRESH_TOKEN_KEY+user.getId(),
                refreshToken,
                REFRESH_TOKEN_TTL,
                TimeUnit.MINUTES
        );
        Long expireTime = System.currentTimeMillis() + jwtUtil.getRemainingTime(accessToken);
        TokenDTO tokenDTO = new TokenDTO(accessToken, refreshToken, expireTime,"Bearer");
        log.debug("用户登录成功：userId={}",user.getId());

        return Result.ok(tokenDTO);
    }

    @Override
    public Result sign() {
        // 获取当前登录用户
        Long userId = UserHolder.getUser().getId();
        //获取日期
        LocalDateTime now = LocalDateTime.now();
        //拼接key
        String keySuffix = now.format(DateTimeFormatter.ofPattern(":yyyyMM"));
        String key = "sign:"+userId+keySuffix;
        //获取今天是本月的第几天
        int dayOfMonth = now.getDayOfMonth();
        //写入redis SETBIT key offset 1
        stringRedisTemplate.opsForValue().setBit(key,dayOfMonth-1,true);
        return Result.ok();
    }

    /**
     * 签到功能
     * 是统计连续签到的天数，不是累计签到次数
     * @return
     */

    @Override
    public Result signCount() {
        // 获取当前登录用户
        Long userId = UserHolder.getUser().getId();
        //获取日期
        LocalDateTime now = LocalDateTime.now();
        //拼接key
        String keySuffix = now.format(DateTimeFormatter.ofPattern(":yyyyMM"));
        String key = "sign:"+userId+keySuffix;
        //获取今天是本月的第几天
        int dayOfMonth = now.getDayOfMonth();
        //获取本月截止今天为止的所有的签到记录，返回的是一个十进制数字
        List<Long> result = stringRedisTemplate.opsForValue().bitField(
                key,
                BitFieldSubCommands.create()
                        .get(BitFieldSubCommands.BitFieldType.unsigned(dayOfMonth)).valueAt(0));
        if(result == null|| result.isEmpty()){
            return Result.ok(0);
        }
        //子命令1的结果，获取的数字，如果结果为0说明，没有一天是签到的
        Long num = result.get(0);
        if(num == null || num == 0){
            return Result.ok(0);
        }
        //循环遍历
        int count = 0;
        while(true){
            if((num & 1) == 0){
                break;
            }else{
                count++;
            }
            //把数字右移一位，抛弃最后一个bit位，继续下一个bit位
            num >>>= 1;

        }
        return Result.ok(count);

        //让这个数字与1做与运算，得到数字的最后一个bit位

        //判断这个bit位是否为0

        //如果为0，说明未签到，结束

        //如果不为0，说明已签到，计数器+1

        //把数字右移一位，抛弃最后一个bit位，继续下一个bit位



    }

    @Override
    public Result logout() {
        Long userId = UserHolder.getUser().getId();
        stringRedisTemplate.delete(RedisConstants.REFRESH_TOKEN_KEY + userId);
        
        try {
            ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attributes != null) {
                HttpServletRequest request = attributes.getRequest();
                String authHeader = request.getHeader("Authorization");
                
                if (authHeader != null && authHeader.startsWith("Bearer ")) {
                    String token = authHeader.substring(7);
                    String jti = jwtUtil.getJtiFromToken(token);
                    blacklistService.addToBlacklist(jti, jwtUtil.getRemainingTime(token));
                }
            }
        } catch (Exception e) {
            log.warn("获取请求头失败", e);
        }

        return Result.ok("登出成功");

    }

    private User createUserWithPhone(String phone) {
        User user = new User();
        user.setPhone(phone);
        user.setNickName("user_"+RandomUtil.randomString(10));
        save( user);
       return user;
    }

}
