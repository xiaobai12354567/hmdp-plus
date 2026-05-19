package org.javaup.enums;

import lombok.Getter;

/**
 * @program: 黑马点评-plus升级版实战项目。添加 阿星不是程序员 微信，添加时备注 点评 来获取项目的完整资料
 * @description: 库存操作记录类型枚举
 *             用于标识秒杀系统中库存变更的操作类型（扣减或恢复）
 *             配合库存流水表使用，用于对账、追溯、故障恢复等场景
 * @author: 阿星不是程序员
 **/
public enum LogType {
    /**
     * 记录类型
     * DEDUCT: 扣减库存（用户成功下单）
     * RESTORE: 恢复库存（订单取消、退款、对账修复等）
     */

    /**
     * 扣减操作
     * code = -1：方便数学运算，扣减时库存变化量为 -1
     * msg = "扣减"：中文描述，用于日志展示和前端显示
     */
    DEDUCT(-1, "扣减"),

    /**
     * 恢复操作
     * code = 1：方便数学运算，恢复时库存变化量为 +1
     * msg = "恢复"：中文描述，用于日志展示和前端显示
     */
    RESTORE(1, "恢复"),
    ;

    /**
     * 操作类型编码
     * -1: 扣减
     * 1: 恢复
     * 使用 -1 和 1 的好处：
     * 1. 可以直接累加计算净销量（sum(code * amount)）
     * 2. 与库存变化量对应，便于对账
     */
    @Getter
    private final Integer code;

    /**
     * 操作类型的中文描述
     * 用于日志输出、前端展示、运营报表等
     */
    private String msg = "";

    /**
     * 私有构造函数
     * 枚举类型构造器，初始化 code 和 msg
     *
     * @param code 操作类型编码（-1 或 1）
     * @param msg 操作类型中文描述
     */
    LogType(Integer code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    /**
     * 获取操作类型的中文描述
     * 带有空指针保护，如果 msg 为 null 则返回空字符串
     *
     * @return 操作类型的中文描述（"扣减" 或 "恢复"），不会返回 null
     */
    public String getMsg() {
        return this.msg == null ? "" : this.msg;
    }

    /**
     * 根据操作类型编码获取对应的中文描述
     * 静态工具方法，常用于：
     * - 从数据库查询出 code 后，转换为可读的中文
     * - 在日志中输出操作类型
     * - 前端需要展示操作类型名称时
     *
     * @param code 操作类型编码（-1 或 1）
     * @return 对应的中文描述，如果找不到则返回空字符串
     *
     * 使用示例：
     * String typeName = LogType.getMsg(-1);  // 返回 "扣减"
     * String typeName = LogType.getMsg(1);   // 返回 "恢复"
     */
    public static String getMsg(Integer code) {
        for (LogType re : LogType.values()) {
            if (re.code.intValue() == code.intValue()) {
                return re.msg;
            }
        }
        return "";
    }

    /**
     * 根据操作类型编码获取对应的枚举对象
     * 静态工具方法，常用于：
     * - 从数据库查询出 code 后，转换为枚举进行类型安全的业务逻辑判断
     * - 避免直接使用魔法数字（-1、1）分散在代码中
     *
     * @param code 操作类型编码（-1 或 1）
     * @return 对应的枚举对象（LogType.DEDUCT 或 LogType.RESTORE），如果找不到则返回 null
     *
     * 使用示例：
     * LogType type = LogType.getRc(-1);
     * if (type == LogType.DEDUCT) {
     *     // 执行扣减相关的业务逻辑
     * } else if (type == LogType.RESTORE) {
     *     // 执行恢复相关的业务逻辑
     * }
     */
    public static LogType getRc(Integer code) {
        for (LogType re : LogType.values()) {
            if (re.code.intValue() == code.intValue()) {
                return re;
            }
        }
        return null;
    }
}