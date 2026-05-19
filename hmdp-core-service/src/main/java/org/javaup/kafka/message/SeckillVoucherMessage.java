package org.javaup.kafka.message;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Data;

/**
 * @description: 秒杀券消息
 *              Kafka 消息体，用于在秒杀成功后异步创建订单
 *              生产者（秒杀服务）发送此消息，消费者（订单服务）消费并创建订单
 */
@Data
@AllArgsConstructor  // 生成全参构造方法
@NoArgsConstructor   // 生成无参构造方法
public class SeckillVoucherMessage {

    /**
     * 用户ID
     * 标识哪个用户抢购成功
     * 用于：创建订单时关联用户、判断一人一单、发送通知等
     */
    private Long userId;

    /**
     * 优惠券ID（秒杀活动ID）
     * 标识哪个秒杀活动被抢购
     * 用于：创建订单时关联优惠券、扣减数据库库存等
     */
    private Long voucherId;

    /**
     * 订单ID
     * 雪花算法生成的全局唯一订单号
     * 用于：作为订单表主键、后续支付/退款查询、对账等
     */
    private Long orderId;

    /**
     * 追踪ID
     * 全链路追踪标识，贯穿整个请求生命周期
     * 用于：串联日志、排查问题、定位故障
     * 同一个秒杀请求的 traceId 在 控制器 → Service → Redis → Kafka → 消费者 中保持一致
     */
    private Long traceId;

    /**
     * 操作前库存
     * Redis 扣减库存前的库存数量
     * 用于：对账、日志记录、库存变化追踪
     * 示例：beforeQty = 100
     */
    private Integer beforeQty;

    /**
     * 变更数量（扣减数量）
     * 本次操作扣减的库存数量
     * 秒杀场景通常为 1（一人一次只能买一个）
     * 用于：记录扣减量、对账计算
     */
    private Integer changeQty;

    /**
     * 操作后库存
     * Redis 扣减库存后的剩余库存数量
     * 用于：对账、库存监控、前端展示剩余库存
     * 示例：afterQty = 99
     */
    private Integer afterQty;

    /**
     * 是否自动发放
     * true：秒杀成功后自动发放优惠券到用户账户
     * false：需要用户手动领取（或待后续处理）
     * 用于：控制优惠券的发放策略
     * 典型场景：秒杀成功后立即发券，或等支付完成后发券
     */
    private Boolean autoIssue;
}