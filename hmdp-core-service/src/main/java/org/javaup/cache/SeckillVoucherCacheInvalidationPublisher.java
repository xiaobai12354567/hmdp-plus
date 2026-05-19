package org.javaup.cache;

import jakarta.annotation.Resource;
import org.javaup.core.RedisKeyManage;
import org.javaup.kafka.message.SeckillVoucherInvalidationMessage;
import org.javaup.kafka.producer.SeckillVoucherInvalidationProducer;
import org.javaup.redis.RedisCache;
import org.javaup.redis.RedisKeyBuild;
import org.javaup.core.SpringUtil;
import org.springframework.stereotype.Component;

import static org.javaup.constant.Constant.SECKILL_VOUCHER_CACHE_INVALIDATION_TOPIC;

/**
 * 秒杀券缓存失效发布器
 *
 * 作用：
 * 1. 删除本地 JVM 缓存
 * 2. 删除 Redis 缓存
 * 3. 发送 Kafka 消息通知其它服务节点同步删除缓存
 *
 * 使用场景：
 * 当秒杀券信息发生修改、删除、库存变化时，
 * 需要保证所有机器缓存一致。
 */
@Component
public class SeckillVoucherCacheInvalidationPublisher {

    /**
     * Redis 操作工具类
     */
    @Resource
    private RedisCache redisCache;

    /**
     * Kafka 消息生产者
     * 用于广播缓存失效消息
     */
    @Resource
    private SeckillVoucherInvalidationProducer invalidationProducer;

    /**
     * JVM 本地缓存
     * Caffeine
     */
    @Resource
    private SeckillVoucherLocalCache seckillVoucherLocalCache;

    /**
     * 发布缓存失效通知
     *
     * @param voucherId 秒杀券ID
     * @param reason    失效原因（update/delete等）
     */
    public void publishInvalidate(Long voucherId, String reason) {

        // =========================
        // 1. 构建秒杀券 Redis Key
        // =========================
        RedisKeyBuild seckillVoucherRedisKey =
                RedisKeyBuild.createRedisKey(
                        RedisKeyManage.SECKILL_VOUCHER_TAG_KEY,
                        voucherId
                );

        // =========================
        // 2. 删除当前机器的本地缓存
        // =========================
        // 避免当前 JVM 继续读取旧数据
        seckillVoucherLocalCache.invalidate(
                seckillVoucherRedisKey.getRelKey()
        );

        // =========================
        // 3. 删除 Redis 中的秒杀券缓存
        // =========================
        // 删除后，下次查询会重新加载最新数据
        redisCache.del(
                RedisKeyBuild.createRedisKey(
                        RedisKeyManage.SECKILL_VOUCHER_TAG_KEY,
                        voucherId
                )
        );

        // =========================
        // 4. 删除 Redis 中的库存缓存
        // =========================
        // 因为券信息更新时库存也可能变化
        redisCache.del(
                RedisKeyBuild.createRedisKey(
                        RedisKeyManage.SECKILL_STOCK_TAG_KEY,
                        voucherId
                )
        );

        // =========================
        // 5. 删除空值缓存
        // =========================
        // 用于防止缓存穿透
        // 防止之前缓存了 null
        redisCache.del(
                RedisKeyBuild.createRedisKey(
                        RedisKeyManage.SECKILL_VOUCHER_NULL_TAG_KEY,
                        voucherId
                )
        );

        // =========================
        // 6. 构建缓存失效消息
        // =========================
        SeckillVoucherInvalidationMessage payload =
                new SeckillVoucherInvalidationMessage(
                        voucherId,
                        reason
                );

        // =========================
        // 7. 发送 Kafka 广播消息
        // =========================
        // 通知其它服务节点：
        // “这个券缓存失效了，请同步删除本地缓存”
        invalidationProducer.sendPayload(
                SpringUtil.getPrefixDistinctionName()
                        + "-"
                        + SECKILL_VOUCHER_CACHE_INVALIDATION_TOPIC,
                payload
        );
    }
}