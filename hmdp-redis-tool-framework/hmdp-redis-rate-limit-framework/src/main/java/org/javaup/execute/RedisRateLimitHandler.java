package org.javaup.execute;

import jakarta.servlet.http.HttpServletRequest;
import org.javaup.config.SeckillRateLimitConfigProperties;
import org.javaup.core.RedisKeyManage;
import org.javaup.enums.BaseCode;
import org.javaup.exception.HmdpFrameException;
import org.javaup.lua.SlidingRateLimitOperate;
import org.javaup.lua.TokenBucketRateLimitOperate;
import org.javaup.ratelimit.extension.RateLimitContext;
import org.javaup.ratelimit.extension.RateLimitEventListener;
import org.javaup.ratelimit.extension.RateLimitPenaltyPolicy;
import org.javaup.ratelimit.extension.RateLimitScene;
import org.javaup.redis.RedisCache;
import org.javaup.redis.RedisKeyBuild;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * @program: 黑马点评-plus升级版实战项目。添加 阿星不是程序员 微信，添加时备注 点评 来获取项目的完整资料
 * @description: 限流执行 接口实现
 * @author: 阿星不是程序员
 **/
public class RedisRateLimitHandler implements RateLimitHandler {

    private final SeckillRateLimitConfigProperties seckillRateLimitConfigProperties;
    private final RedisCache redisCache;
    private final SlidingRateLimitOperate slidingRateLimitOperate;
    private final TokenBucketRateLimitOperate tokenBucketRateLimitOperate;
    private final RateLimitEventListener rateLimitEventListener;
    private final RateLimitPenaltyPolicy rateLimitPenaltyPolicy;

    public RedisRateLimitHandler(SeckillRateLimitConfigProperties seckillRateLimitConfigProperties,
                                 RedisCache redisCache,
                                 SlidingRateLimitOperate slidingRateLimitOperate,
                                 TokenBucketRateLimitOperate tokenBucketRateLimitOperate,
                                 RateLimitEventListener rateLimitEventListener,
                                 RateLimitPenaltyPolicy rateLimitPenaltyPolicy) {
        this.seckillRateLimitConfigProperties = seckillRateLimitConfigProperties;
        this.redisCache = redisCache;
        this.slidingRateLimitOperate = slidingRateLimitOperate;
        this.tokenBucketRateLimitOperate = tokenBucketRateLimitOperate;
        this.rateLimitEventListener = rateLimitEventListener;
        this.rateLimitPenaltyPolicy = rateLimitPenaltyPolicy;
    }

    /**
     * 执行限流检查
     * 支持多维度限流：IP限流、用户限流、白名单、黑名单
     * 支持固定窗口和滑动窗口两种算法
     *
     * @param voucherId 优惠券ID（秒杀活动ID）
     * @param userId 用户ID
     * @param scene 限流场景（如秒杀下单、查询等，不同场景可配置不同阈值）
     */
    @Override
    public void execute(Long voucherId,
                        Long userId,
                        RateLimitScene scene) {
        // 1. 获取客户端真实IP（处理代理、负载均衡等场景）
        String clientIp = resolveClientIp();

        // 2. 白名单检查：白名单内的用户或IP不限流，直接放行
        //    常见场景：内部测试账号、运维人员、VIP用户、公司办公网IP等
        if (isWhitelisted(userId, clientIp)) {
            return;  // 直接返回，不进行任何限流检查
        }

        // 3. 黑名单检查：被封禁的用户或IP直接拒绝访问
        //    常见场景：检测到恶意刷单、爬虫、攻击等行为后临时或永久封禁
        checkBans(voucherId, userId, clientIp);

        // 4. 获取IP限流配置（支持动态配置，可从配置中心实时获取）
        int ipLimitWindowMillis = resolveIpWindow(scene);        // IP限流时间窗口，如 1000 毫秒
        int ipLimitMaxAttempts = resolveIpMaxAttempts(scene);    // IP限流最大次数，如 100 次

        // 5. 获取用户限流配置
        int userLimitWindowMillis = resolveUserWindow(scene);    // 用户限流时间窗口，如 1000 毫秒
        int userLimitMaxAttempts = resolveUserMaxAttempts(scene);// 用户限流最大次数，如 10 次

        // 6. 选择限流算法：true=滑动窗口（更精确），false=固定窗口（更简单）
        boolean useSliding = resolveSliding();

        // 7. 构建Redis限流Key
        //    例如：
        //    - 用户限流Key：rate_limit:user:123:seckill_order
        //    - IP限流Key：  rate_limit:ip:192.168.1.1:seckill_order
        List<String> keys = buildRateLimitKeys(voucherId, userId, clientIp, useSliding);

        // 8. 构建Lua脚本参数（限流阈值和窗口大小）
        String[] args = buildArgs(ipLimitWindowMillis, ipLimitMaxAttempts,
                userLimitWindowMillis, userLimitMaxAttempts);

        // 9. 构建限流上下文对象（用于传递限流过程中的各种信息）
        RateLimitContext ctx = buildContext(voucherId, userId, clientIp, keys, useSliding,
                ipLimitWindowMillis, ipLimitMaxAttempts, userLimitWindowMillis, userLimitMaxAttempts);

        // 10. 执行前置钩子（可用于记录开始时间、埋点等扩展操作）
        safeBeforeExecute(ctx);

        // 11. 执行Lua脚本进行原子性限流检查
        //     Lua脚本会在Redis中执行以下操作：
        //     - 检查IP在当前时间窗口内的请求次数是否超限
        //     - 检查用户在当前时间窗口内的请求次数是否超限
        //     - 如果超限，返回对应的错误码（1=IP超限，2=用户超限）
        //     - 如果未超限，计数器+1，返回0表示通过
        //     整个过程在Redis中是原子性的，不会有并发问题
        Integer result = executeLua(useSliding, keys, args);

        // 12. 保存限流结果到上下文
        ctx.setResult(result);

        // 13. 处理限流结果
        //     - result == 0：通过限流，正常返回
        //     - result == 1：IP限流触发，抛出异常或返回错误提示
        //     - result == 2：用户限流触发，抛出异常或返回错误提示
        //     同时会记录限流日志，用于后续分析和封禁决策
        handleResult(ctx);
    }
    
    private int resolveIpWindow(RateLimitScene scene) {
        SeckillRateLimitConfigProperties.EndpointLimit ep = 
                scene == RateLimitScene.ISSUE_TOKEN 
                        ? 
                        seckillRateLimitConfigProperties.getIssue() 
                        : 
                        seckillRateLimitConfigProperties.getSeckill();
        
        Integer v = 
                ep != null
                        ? 
                        ep.getIpWindowMillis() 
                        : 
                        null;
        
        return v != null 
                ? 
                v 
                : 
                seckillRateLimitConfigProperties.getIpWindowMillis();
    }
    private int resolveIpMaxAttempts(RateLimitScene scene) {
        SeckillRateLimitConfigProperties.EndpointLimit ep = 
                scene == RateLimitScene.ISSUE_TOKEN 
                        ? 
                        seckillRateLimitConfigProperties.getIssue() 
                        : 
                        seckillRateLimitConfigProperties.getSeckill();
        
        Integer v = 
                ep != null 
                        ? 
                        ep.getIpMaxAttempts() 
                        : 
                        null;
        return v != null 
                ? 
                v 
                : 
                seckillRateLimitConfigProperties.getIpMaxAttempts();
    }
    private int resolveUserWindow(RateLimitScene scene) {
        SeckillRateLimitConfigProperties.EndpointLimit ep = 
                scene == RateLimitScene.ISSUE_TOKEN 
                        ? 
                        seckillRateLimitConfigProperties.getIssue() 
                        : 
                        seckillRateLimitConfigProperties.getSeckill();
        
        Integer v = 
                ep != null 
                        ? 
                        ep.getUserWindowMillis() 
                        : 
                        null;
        
        return v != null 
                ? 
                v 
                : 
                seckillRateLimitConfigProperties.getUserWindowMillis();
    }
    private int resolveUserMaxAttempts(RateLimitScene scene) {
        SeckillRateLimitConfigProperties.EndpointLimit ep = 
                scene == RateLimitScene.ISSUE_TOKEN 
                        ? 
                        seckillRateLimitConfigProperties.getIssue() 
                        : 
                        seckillRateLimitConfigProperties.getSeckill();
        
        Integer v = 
                ep != null 
                        ? 
                        ep.getUserMaxAttempts() 
                        : 
                        null;
        
        return v != null 
                ? 
                v 
                : 
                seckillRateLimitConfigProperties.getUserMaxAttempts();
    }

    private boolean resolveSliding() {
        return seckillRateLimitConfigProperties.getEnableSlidingWindow();
    }
    
    private String resolveClientIp(){
        try {
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs == null) {
                return null;
            }
            HttpServletRequest request = attrs.getRequest();
            String xff = request.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isEmpty()) {
                String[] parts = xff.split(",");
                if (parts.length > 0) {
                    String ip = parts[0].trim();
                    if (!ip.isEmpty()) {
                        return ip;
                    }
                }
            }
            String realIp = request.getHeader("X-Real-IP");
            if (realIp != null && !realIp.isEmpty()) {
                return realIp;
            }
            return request.getRemoteAddr();
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isWhitelisted(Long userId, 
                                  String clientIp) {
        try {
            return (clientIp != null && seckillRateLimitConfigProperties.getIpWhitelist() != null
                    && seckillRateLimitConfigProperties.getIpWhitelist().contains(clientIp))
                    || (userId != null && seckillRateLimitConfigProperties.getUserWhitelist() != null
                    && seckillRateLimitConfigProperties.getUserWhitelist().contains(userId));
        } catch (Exception e) {
            return false;
        }
    }

    private void checkBans(Long voucherId, 
                           Long userId, 
                           String clientIp) {
        
        if (Objects.nonNull(clientIp)) {
            boolean ipBlocked = Boolean.TRUE.equals(redisCache.hasKey(
                    RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_BLOCK_IP_TAG_KEY, voucherId, clientIp)));
            if (ipBlocked) {
                throw new HmdpFrameException(BaseCode.SECKILL_RATE_LIMIT_IP_EXCEEDED);
            }
        }
        boolean userBlocked = Boolean.TRUE.equals(redisCache.hasKey(
                RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_BLOCK_USER_TAG_KEY, voucherId, userId)));
        if (userBlocked) {
            throw new HmdpFrameException(BaseCode.SECKILL_RATE_LIMIT_USER_EXCEEDED);
        }
    }

    private List<String> buildRateLimitKeys(Long voucherId, 
                                            Long userId, 
                                            String clientIp, 
                                            boolean useSliding) {
        List<String> keys = new ArrayList<>(2);
        if (Objects.nonNull(clientIp)) {
            String ipKey = useSliding
                    ? RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_LIMIT_IP_SW_TAG_KEY, voucherId, clientIp).getRelKey()
                    : RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_LIMIT_IP_TB_TAG_KEY, voucherId, clientIp).getRelKey();
            keys.add(ipKey);
        }
        String userKey = useSliding
                ? RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_LIMIT_USER_SW_TAG_KEY, voucherId, userId).getRelKey()
                : RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_LIMIT_USER_TB_TAG_KEY, voucherId, userId).getRelKey();
        keys.add(userKey);
        return keys;
    }

    private String[] buildArgs(int ipWindowMillis, 
                               int ipMaxAttempts, 
                               int userWindowMillis, 
                               int userMaxAttempts) {
        String[] args = new String[4];
        args[0] = String.valueOf(ipWindowMillis);
        args[1] = String.valueOf(ipMaxAttempts);
        args[2] = String.valueOf(userWindowMillis);
        args[3] = String.valueOf(userMaxAttempts);
        return args;
    }

    private RateLimitContext buildContext(Long voucherId, 
                                          Long userId, 
                                          String clientIp, 
                                          List<String> keys,
                                          boolean useSliding,
                                          int ipWindowMillis, int ipMaxAttempts,
                                          int userWindowMillis, int userMaxAttempts) {
        return new RateLimitContext(
                voucherId,
                userId,
                clientIp,
                keys,
                useSliding,
                ipWindowMillis,
                ipMaxAttempts,
                userWindowMillis,
                userMaxAttempts
        );
    }

    private void safeBeforeExecute(RateLimitContext ctx) {
        rateLimitEventListener.onBeforeExecute(ctx);
    }

    private Integer executeLua(boolean useSliding, List<String> keys, String[] args) {
        return useSliding 
                ?
                slidingRateLimitOperate.execute(keys, args).intValue() 
                :
                tokenBucketRateLimitOperate.execute(keys, args).intValue();
    }

    private void handleResult(RateLimitContext ctx) {
        Integer result = ctx.getResult();
        if (BaseCode.SUCCESS.getCode().equals(result)) {
            rateLimitEventListener.onAllowed(ctx);
            return;
        }
        if (BaseCode.SECKILL_RATE_LIMIT_IP_EXCEEDED.getCode().equals(result)) {
            rateLimitEventListener.onBlocked(ctx, BaseCode.SECKILL_RATE_LIMIT_IP_EXCEEDED);
            rateLimitPenaltyPolicy.apply(ctx, BaseCode.SECKILL_RATE_LIMIT_IP_EXCEEDED);
            throw new HmdpFrameException(BaseCode.SECKILL_RATE_LIMIT_IP_EXCEEDED);
        }
        if (BaseCode.SECKILL_RATE_LIMIT_USER_EXCEEDED.getCode().equals(result)) {
            rateLimitEventListener.onBlocked(ctx, BaseCode.SECKILL_RATE_LIMIT_USER_EXCEEDED);
            rateLimitPenaltyPolicy.apply(ctx, BaseCode.SECKILL_RATE_LIMIT_USER_EXCEEDED);
            throw new HmdpFrameException(BaseCode.SECKILL_RATE_LIMIT_USER_EXCEEDED);
        }
        throw new HmdpFrameException("操作频繁，请稍后再试");
    }
}
