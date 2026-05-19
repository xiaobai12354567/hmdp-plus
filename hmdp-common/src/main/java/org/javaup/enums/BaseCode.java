package org.javaup.enums;

import lombok.Getter;

/**
 * @description: 接口返回码枚举
 *              统一管理系统中的所有业务错误码和响应码
 *              用于规范前后端交互，前端可根据不同错误码做针对性处理
 **/
public enum BaseCode {

    // ==================== 通用成功码 ====================
    /**
     * 成功
     * code: 0 - 请求处理成功
     */
    SUCCESS(0, "OK"),

    // ==================== 秒杀优惠券相关错误码（10001-10099） ====================
    /**
     * 秒杀优惠券不存在
     * code: 10001 - 请求的优惠券ID在数据库中不存在
     */
    SECKILL_VOUCHER_NOT_EXIST(10001, "秒杀优惠券不存在"),

    /**
     * 秒杀优惠券未开始
     * code: 10002 - 当前时间 < 活动开始时间
     */
    SECKILL_VOUCHER_NOT_BEGIN(10002, "秒杀优惠券未开始"),

    /**
     * 秒杀优惠券已结束
     * code: 10003 - 当前时间 > 活动结束时间
     */
    SECKILL_VOUCHER_IS_OVER(10003, "秒杀优惠券已结束"),

    /**
     * 秒杀优惠券库存不存在
     * code: 10004 - Redis 中没有该优惠券的库存缓存
     */
    SECKILL_VOUCHER_STOCK_NOT_EXIST(10004, "秒杀优惠券库存不存在"),

    /**
     * 秒杀优惠券库存不足
     * code: 10005 - 当前库存 ≤ 0，无法继续扣减
     */
    SECKILL_VOUCHER_STOCK_INSUFFICIENT(10005, "秒杀优惠券库存不足"),

    /**
     * 秒杀优惠券已领取
     * code: 10006 - 用户已经抢购过该优惠券（一人一单限制）
     */
    SECKILL_VOUCHER_CLAIM(10006, "秒杀优惠券已领取"),

    /**
     * IP限流触发
     * code: 10007 - 同一IP请求频率超过限制
     */
    SECKILL_RATE_LIMIT_IP_EXCEEDED(10007, "请求过于频繁，请稍后再试"),

    /**
     * 用户限流触发
     * code: 10008 - 同一用户请求频率超过限制
     */
    SECKILL_RATE_LIMIT_USER_EXCEEDED(10008, "操作过于频繁，请稍后再试"),

    /**
     * 优惠券订单不存在
     * code: 10009 - 查询的订单ID不存在
     */
    SECKILL_VOUCHER_ORDER_NOT_EXIST(10009, "优惠券订单不存在"),

    /**
     * 修改后的剩余库存不能为负数
     * code: 10010 - 运营后台修改库存时，新库存不能小于0
     */
    AFTER_SECKILL_VOUCHER_REMAIN_STOCK_NOT_NEGATIVE_NUMBER(10010, "修改后的剩余库存不能为负数"),

    /**
     * 优惠券已下架
     * code: 10011 - 优惠券被运营手动下架，不可购买
     */
    VOUCHER_UNAVAILABLE(10011, "优惠券已下架"),

    /**
     * 优惠券已过期
     * code: 10012 - 优惠券的有效期已过
     */
    VOUCHER_EXPIRED(10012, "优惠券已过期"),

    /**
     * 优惠券订单已存在
     * code: 10013 - 重复创建订单时检测到订单已存在
     */
    VOUCHER_ORDER_EXIST(10013, "优惠券订单已存在"),

    /**
     * 优惠券订单已取消
     * code: 10014 - 操作的订单已被取消
     */
    VOUCHER_ORDER_CANCEL(10014, "优惠券订单已取消"),

    // ==================== 用户相关错误码（20000-20099） ====================
    /**
     * 用户不存在
     * code: 20000 - 用户ID对应的用户不存在
     */
    USER_NOT_EXIST(20000, "用户不存在"),

    /**
     * 用户已经购买
     * code: 20001 - 用户已经购买过该商品/优惠券
     */
    USER_ALREADY_PURCHASE(20001, "用户已经购买"),
    ;

    // ==================== 字段定义 ====================
    /**
     * 错误码/响应码
     * 用于唯一标识错误类型，前端可根据该码做针对性处理
     *
     * 码段规划：
     * 0      : 成功
     * 10001-10099 : 秒杀优惠券相关错误
     * 20000-20099 : 用户相关错误
     * 30000-30099 : 订单相关错误（预留）
     * 40000-40099 : 支付相关错误（预留）
     * 50000-50099 : 系统相关错误（预留）
     */
    @Getter
    private final Integer code;

    /**
     * 错误信息/响应信息
     * 用户友好的中文描述，直接展示给用户
     */
    private String msg = "";

    // ==================== 构造方法 ====================
    /**
     * 枚举构造方法
     *
     * @param code 错误码
     * @param msg 错误信息
     */
    BaseCode(Integer code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    // ==================== 实例方法 ====================
    /**
     * 获取错误信息
     * 带有空指针保护，如果 msg 为 null 则返回空字符串
     *
     * @return 错误信息，不会返回 null
     */
    public String getMsg() {
        return this.msg == null ? "" : this.msg;
    }

    // ==================== 静态工具方法 ====================
    /**
     * 根据错误码获取对应的错误信息
     * 适用场景：
     * - 从 Redis/Lua 脚本返回的是数字错误码，需要转换成中文提示返回给前端
     * - 记录日志时，同时记录错误码和错误信息
     *
     * @param code 错误码
     * @return 对应的错误信息，如果找不到则返回空字符串
     */
    public static String getMsg(Integer code) {
        for (BaseCode re : BaseCode.values()) {
            if (re.code.intValue() == code.intValue()) {
                return re.msg;
            }
        }
        return "";
    }

    /**
     * 根据错误码获取对应的枚举对象
     * 适用场景：
     * - 从数据库/Redis 获取到错误码后，需要转换为枚举进行类型安全的业务逻辑判断
     * - 避免使用魔法数字（10005、10006）散落在代码中
     *
     * 使用示例：
     * BaseCode baseCode = BaseCode.getRc(10005);
     * if (baseCode == BaseCode.SECKILL_VOUCHER_STOCK_INSUFFICIENT) {
     *     // 库存不足时执行特殊逻辑
     * }
     *
     * @param code 错误码
     * @return 对应的枚举对象，如果找不到则返回 null
     */
    public static BaseCode getRc(Integer code) {
        for (BaseCode re : BaseCode.values()) {
            if (re.code.intValue() == code.intValue()) {
                return re;
            }
        }
        return null;
    }
}