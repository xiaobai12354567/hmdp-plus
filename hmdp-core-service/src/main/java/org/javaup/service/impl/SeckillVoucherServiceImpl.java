package org.javaup.service.impl;

import cn.hutool.core.date.LocalDateTimeUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.javaup.cache.SeckillVoucherLocalCache;
import org.javaup.core.RedisKeyManage;
import org.javaup.entity.SeckillVoucher;
import org.javaup.entity.Voucher;
import org.javaup.handler.BloomFilterHandlerFactory;
import org.javaup.mapper.SeckillVoucherMapper;
import org.javaup.model.SeckillVoucherFullModel;
import org.javaup.redis.RedisCache;
import org.javaup.redis.RedisKeyBuild;
import org.javaup.service.ISeckillVoucherService;
import org.javaup.service.IVoucherService;
import org.javaup.servicelock.LockType;
import org.javaup.servicelock.annotion.ServiceLock;
import org.javaup.util.ServiceLockTool;
import org.redisson.api.RLock;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.javaup.constant.Constant.BLOOM_FILTER_HANDLER_VOUCHER;
import static org.javaup.constant.DistributedLockConstants.UPDATE_SECKILL_VOUCHER_LOCK;
import static org.javaup.constant.DistributedLockConstants.UPDATE_SECKILL_VOUCHER_STOCK_LOCK;
import static org.javaup.utils.RedisConstants.CACHE_NULL_TTL;
import static org.javaup.utils.RedisConstants.LOCK_SECKILL_VOUCHER_KEY;
import static org.javaup.utils.RedisConstants.LOCK_SECKILL_VOUCHER_STOCK_KEY;

/**
 * @program: 黑马点评-plus升级版实战项目。添加 阿星不是程序员 微信，添加时备注 点评 来获取项目的完整资料
 * @description: 秒杀优惠券 接口实现
 * @author: 阿星不是程序员
 **/
@Slf4j
@Service
public class SeckillVoucherServiceImpl extends ServiceImpl<SeckillVoucherMapper, SeckillVoucher> implements ISeckillVoucherService {
    
    @Resource
    private ServiceLockTool serviceLockTool;
    
    @Resource
    private RedisCache redisCache;
    
    @Resource
    private BloomFilterHandlerFactory bloomFilterHandlerFactory;

    @Resource
    private SeckillVoucherLocalCache seckillVoucherLocalCache;
    
    @Resource
    private SeckillVoucherMapper seckillVoucherMapper;
    
    @Resource
    private IVoucherService voucherService;

    @Override
// 加读锁：同一个 voucherId 查询时进行并发控制
    @ServiceLock(
            lockType = LockType.Read,
            name = UPDATE_SECKILL_VOUCHER_LOCK,
            keys = {"#voucherId"}
    )
    public SeckillVoucherFullModel queryByVoucherId(Long voucherId) {

        // =========================
        // 1. 构建 Redis key
        // =========================

        // 获取正常优惠券缓存key
        RedisKeyBuild seckillVoucherRedisKey =
                RedisKeyBuild.createRedisKey(
                        RedisKeyManage.SECKILL_VOUCHER_TAG_KEY,
                        voucherId
                );

        // 空值缓存key（用于防止缓存穿透）
        RedisKeyBuild seckillVoucherNullRedisKey =
                RedisKeyBuild.createRedisKey(
                        RedisKeyManage.SECKILL_VOUCHER_NULL_TAG_KEY,
                        voucherId
                );

        // =========================
        // 2. 先查本地缓存（JVM缓存）
        // =========================

        SeckillVoucherFullModel localCacheHit =
                seckillVoucherLocalCache.get(
                        seckillVoucherRedisKey.getRelKey()
                );

        // 本地缓存命中直接返回
        if (Objects.nonNull(localCacheHit)) {
            return localCacheHit;
        }

        // =========================
        // 3. 查 Redis 缓存
        // =========================

        SeckillVoucherFullModel seckillVoucherFullModel =
                redisCache.get(
                        seckillVoucherRedisKey,
                        SeckillVoucherFullModel.class
                );

        // Redis命中
        if (Objects.nonNull(seckillVoucherFullModel)) {

            // 回填本地缓存
            seckillVoucherLocalCache.put(
                    seckillVoucherRedisKey.getRelKey(),
                    seckillVoucherFullModel
            );

            return seckillVoucherFullModel;
        }

        log.info(
                "查询秒杀优惠券 从Redis缓存没有查询到 秒杀优惠券的优惠券id : {}",
                voucherId
        );

        // =========================
        // 4. 布隆过滤器校验
        // =========================
        // 如果布隆过滤器认为不存在
        // 直接拦截
        // 防止缓存穿透攻击
        // =========================

        if (!bloomFilterHandlerFactory
                .get(BLOOM_FILTER_HANDLER_VOUCHER)
                .contains(String.valueOf(voucherId))) {

            log.info(
                    "查询秒杀优惠券 布隆过滤器判断不存在 秒杀优惠券id : {}",
                    voucherId
            );

            throw new RuntimeException("查询秒杀优惠券不存在");
        }

        // =========================
        // 5. 检查空值缓存
        // =========================
        // 如果之前已经查过数据库发现不存在
        // Redis中会存一个空值标记
        // 直接返回
        // 防止缓存穿透
        // =========================

        Boolean existResult =
                redisCache.hasKey(seckillVoucherNullRedisKey);

        if (existResult){
            throw new RuntimeException("查询秒杀优惠券不存在");
        }

        // =========================
        // 6. 获取分布式锁
        // =========================
        // 防止缓存击穿
        // 高并发下只允许一个线程查数据库
        // =========================

        RLock lock =
                serviceLockTool.getLock(
                        LockType.Reentrant,
                        LOCK_SECKILL_VOUCHER_KEY,
                        new String[]{String.valueOf(voucherId)}
                );

        lock.lock();

        try {

            // =========================
            // 7. 双重检查 Redis
            // =========================
            // 防止别的线程已经回填缓存
            // =========================

            seckillVoucherFullModel =
                    redisCache.get(
                            seckillVoucherRedisKey,
                            SeckillVoucherFullModel.class
                    );

            if (Objects.nonNull(seckillVoucherFullModel)) {

                // 回填本地缓存
                seckillVoucherLocalCache.put(
                        seckillVoucherRedisKey.getRelKey(),
                        seckillVoucherFullModel
                );

                return seckillVoucherFullModel;
            }

            // =========================
            // 8. 再次检查空值缓存
            // =========================

            existResult =
                    redisCache.hasKey(seckillVoucherNullRedisKey);

            if (existResult){
                throw new RuntimeException("查询优惠券不存在");
            }

            // =========================
            // 9. 查询数据库
            // =========================

            SeckillVoucher seckillVoucher =
                    lambdaQuery()
                            .eq(SeckillVoucher::getVoucherId, voucherId)
                            .one();

            // =========================
            // 10. 数据库不存在
            // 写入空值缓存
            // =========================

            if (Objects.isNull(seckillVoucher)) {

                redisCache.set(
                        seckillVoucherNullRedisKey,
                        "这是一个空值",
                        CACHE_NULL_TTL,
                        TimeUnit.MINUTES
                );

                throw new RuntimeException("查询秒杀优惠券不存在");
            }

            // =========================
            // 11. 计算缓存TTL
            // =========================
            // 缓存时间 = 当前时间 到 秒杀结束时间
            // =========================

            long ttlSeconds = Math.max(
                    LocalDateTimeUtil
                            .between(
                                    LocalDateTimeUtil.now(),
                                    seckillVoucher.getEndTime()
                            )
                            .getSeconds(),
                    1L
            );

            // =========================
            // 12. 查询普通优惠券信息
            // =========================

            Voucher voucher =
                    voucherService.lambdaQuery()
                            .eq(Voucher::getId, voucherId)
                            .one();

            // =========================
            // 13. 组装返回对象
            // =========================

            seckillVoucherFullModel =
                    new SeckillVoucherFullModel();

            BeanUtils.copyProperties(
                    seckillVoucher,
                    seckillVoucherFullModel
            );

            seckillVoucherFullModel.setShopId(voucher.getShopId());

            seckillVoucherFullModel.setStatus(voucher.getStatus());

            // 库存不返回
            // 防止库存提前暴露
            seckillVoucherFullModel.setStock(null);

            // =========================
            // 14. 写入 Redis 缓存
            // =========================

            redisCache.set(
                    seckillVoucherRedisKey,
                    seckillVoucherFullModel,
                    ttlSeconds,
                    TimeUnit.SECONDS
            );

            // =========================
            // 15. 回填本地缓存
            // =========================

            seckillVoucherLocalCache.put(
                    seckillVoucherRedisKey.getRelKey(),
                    seckillVoucherFullModel
            );

            return seckillVoucherFullModel;

        } finally {

            // =========================
            // 16. 释放锁
            // =========================

            lock.unlock();
        }
    }
    //缓存未命中 → 查询数据库 → 写入缓存
    @Override
    @ServiceLock(lockType= LockType.Read,name = UPDATE_SECKILL_VOUCHER_STOCK_LOCK,keys = {"#voucherId"})
    public void loadVoucherStock(Long voucherId){
        if (!bloomFilterHandlerFactory.get(BLOOM_FILTER_HANDLER_VOUCHER).contains(String.valueOf(voucherId))) {
            log.info("加载库存 布隆过滤器判断不存在 秒杀优惠券id : {}",voucherId);
            throw new RuntimeException("查询秒杀优惠券不存在");
        }
        String stock = 
                redisCache.get(RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_STOCK_TAG_KEY, voucherId), String.class);
        //查看缓存是否命中,已经命中就不用往下搞了直接返回
        if (Objects.nonNull(stock)) {
            return;
        }
        RLock lock = serviceLockTool.getLock(LockType.Reentrant, LOCK_SECKILL_VOUCHER_STOCK_KEY, 
                new String[]{String.valueOf(voucherId)});
        //获取锁
        lock.lock();
        try {
            //二次判断，防止在等待锁期间其他线程已加载缓存,导致缓存击穿
            stock = redisCache.get(RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_STOCK_TAG_KEY, voucherId), String.class);
            if (Objects.nonNull(stock)) {
                return;
            }
            //缓存中依旧没有,那就去数据库里面去查优惠券信息
            SeckillVoucher seckillVoucher = lambdaQuery().eq(SeckillVoucher::getVoucherId,voucherId).one();
            //查到了就写入缓存
            if (Objects.nonNull(seckillVoucher)) {

                //根据秒杀活动的剩余时间动态计算 Redis 缓存的过期时间
                long ttlSeconds = Math.max(
                        LocalDateTimeUtil.between(LocalDateTimeUtil.now(), seckillVoucher.getEndTime()).getSeconds(),
                        1L
                );
                redisCache.set(
                        RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_STOCK_TAG_KEY, voucherId),
                        String.valueOf(seckillVoucher.getStock()),
                        ttlSeconds,
                        TimeUnit.SECONDS
                );
            }
        }finally {
            lock.unlock();
        }
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean rollbackStock(final Long voucherId) {
        return seckillVoucherMapper.rollbackStock(voucherId) > 0;
    }
}
