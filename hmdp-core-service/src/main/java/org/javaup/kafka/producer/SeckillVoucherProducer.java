package org.javaup.kafka.producer;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.javaup.AbstractProducerHandler;
import org.javaup.enums.SeckillVoucherOrderOperate;
import org.javaup.kafka.message.SeckillVoucherMessage;
import org.javaup.kafka.redis.RedisVoucherData;
import org.javaup.message.MessageExtend;
import org.javaup.toolkit.SnowflakeIdGenerator;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * @description: Kafka 生产者：发送秒杀券消息
 *             秒杀成功后，将订单信息发送到 Kafka 队列，由消费者异步创建订单
 *             如果发送失败，会自动回滚 Redis 中的库存和用户记录（补偿机制）
 **/
@Slf4j
@Component
public class SeckillVoucherProducer extends AbstractProducerHandler<MessageExtend<SeckillVoucherMessage>> {

    /**
     * 雪花算法ID生成器
     * 用于生成 traceId（追踪ID），在消息发送失败时用于日志追踪和补偿操作
     */
    @Resource
    private SnowflakeIdGenerator snowflakeIdGenerator;

    /**
     * Redis 库存操作工具类
     * 用于在消息发送失败时，回滚 Redis 中已经扣减的库存和已记录的用户
     * 保证数据最终一致性
     */
    @Resource
    private RedisVoucherData redisVoucherData;

    /**
     * 构造方法
     * 通过构造函数注入 KafkaTemplate，并调用父类构造器初始化
     *
     * @param kafkaTemplate Kafka 消息发送模板，用于发送消息到指定 Topic
     */
    public SeckillVoucherProducer(final KafkaTemplate<String, MessageExtend<SeckillVoucherMessage>> kafkaTemplate) {
        super(kafkaTemplate);
    }

    /**
     * 消息发送失败后的回调方法（重写父类方法）
     * 当 Kafka 消息发送失败时，执行补偿逻辑：
     * 1. 生成新的 traceId 用于本次补偿操作
     * 2. 调用 Redis 回滚方法，恢复已扣减的库存，移除已记录的用户
     *
     * 为什么需要回滚？
     * - 秒杀流程：Lua脚本扣减Redis库存 → 发送Kafka消息 → 消费者创建订单
     * - 如果 Kafka 消息发送失败，消费者永远无法创建订单
     * - 但 Redis 中的库存已经被扣减，用户已经被记录
     * - 这会导致：用户抢到了但订单没生成、库存被白白扣减
     * - 所以必须回滚，将数据恢复到扣减前的状态
     *
     * @param topic    目标 Topic（消息主题）
     * @param message  发送失败的消息对象（包含秒杀订单信息）
     * @param throwable 发送失败时抛出的异常
     */
    @Override
    protected void afterSendFailure(final String topic,
                                    final MessageExtend<SeckillVoucherMessage> message,
                                    final Throwable throwable) {
        // 调用父类方法，记录失败日志等基础处理
        super.afterSendFailure(topic, message, throwable);

        // 1. 生成新的追踪ID，用于本次补偿操作的日志追踪
        //    注意：不能用原消息中的 traceId，因为可能已经被使用
        long traceId = snowflakeIdGenerator.nextId();

        // 2. 回滚 Redis 数据（恢复库存、移除已购用户记录）
        //    参数说明：
        //    - SeckillVoucherOrderOperate.YES: 表示这是一次回滚操作
        //    - traceId: 本次补偿操作的追踪ID
        //    - voucherId: 优惠券ID（哪个活动的库存）
        //    - userId: 用户ID（哪个用户的购买记录）
        //    - orderId: 订单ID（用于日志记录）
        //    - afterQty: 扣减后的库存（需要恢复到 beforeQty）
        //    - changeQty: 扣减数量（恢复时增加回去的量）
        //    - beforeQty: 扣减前的库存（恢复的目标值）
        redisVoucherData.rollbackRedisVoucherData(
                SeckillVoucherOrderOperate.YES,           // 操作类型：回滚
                traceId,                                   // 追踪ID
                message.getMessageBody().getVoucherId(),   // 优惠券ID
                message.getMessageBody().getUserId(),      // 用户ID
                message.getMessageBody().getOrderId(),     // 订单ID
                message.getMessageBody().getAfterQty(),    // 当前库存（扣减后）
                message.getMessageBody().getChangeQty(),   // 需要恢复的数量
                message.getMessageBody().getBeforeQty()    // 目标库存（恢复后）
        );

        // 记录回滚完成日志
        log.info("Kafka消息发送失败，已触发Redis回滚。traceId={}, voucherId={}, userId={}, orderId={}",
                traceId,
                message.getMessageBody().getVoucherId(),
                message.getMessageBody().getUserId(),
                message.getMessageBody().getOrderId()
        );
    }
}