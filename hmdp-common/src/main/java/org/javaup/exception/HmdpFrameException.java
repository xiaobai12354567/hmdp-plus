package org.javaup.exception;

import lombok.Data;
import lombok.EqualsAndHashCode;
import org.javaup.enums.BaseCode;

/**
 * @description: 业务异常类
 *             用于在秒杀系统业务层抛出可预期的业务异常（如库存不足、重复下单、用户不存在等）
 *             携带错误码和错误信息，便于前端识别错误类型并给出针对性提示
 *             配合全局异常处理器（@ControllerAdvice）统一处理，返回规范的错误响应
 **/
@EqualsAndHashCode(callSuper = true)
@Data
public class HmdpFrameException extends BaseException {

	/**
	 * 错误码
	 * 用于标识具体的错误类型，例如：
	 * 10001: 用户不存在
	 * 10002: 活动未开始
	 * 10003: 活动已结束
	 * 10004: 库存不存在
	 * 10005: 库存不足
	 * 10006: 重复下单
	 * 10007: 会员等级不满足
	 *
	 * 前端可根据错误码进行针对性处理（如显示不同提示、跳转不同页面）
	 */
	private Integer code;

	/**
	 * 错误信息
	 */
	private String message;

	/**
	 * 无参构造方法
	 * 主要用于序列化场景（如 JSON 反序列化）
	 */
	public HmdpFrameException() {
		super();
	}

	/**
	 * 只包含错误信息的构造方法
	 * 适用场景：不需要错误码的简单业务异常
	 * 缺点：前端无法根据错误码做针对性处理，只能展示错误信息
	 *
	 * @param message 错误信息
	 */
	public HmdpFrameException(String message) {
		super(message);
	}

	/**
	 * 包含错误码和错误信息的构造方法
	 * 适用场景：需要精确错误码的业务异常
	 *
	 * @param code 错误码
	 * @param message 错误信息
	 */
	public HmdpFrameException(Integer code, String message) {
		super(message);
		this.code = code;
		this.message = message;
	}

	/**
	 * 使用错误码枚举的构造方法（推荐使用）
	 * 优点：
	 * 1. 统一管理错误码，避免硬编码
	 * 2. 代码更清晰，语义更明确
	 * 3. 便于维护和扩展
	 *
	 * 使用示例：
	 * throw new HmdpFrameException(BaseCode.STOCK_INSUFFICIENT);
	 * throw new HmdpFrameException(BaseCode.REPEAT_ORDER);
	 *
	 * @param baseCode 错误码枚举对象
	 */
	public HmdpFrameException(BaseCode baseCode) {
		super(baseCode.getMsg());  // 调用父类构造，传递错误信息
		this.code = baseCode.getCode();   // 提取错误码
		this.message = baseCode.getMsg(); // 提取错误信息
	}

	/**
	 * 包装其他异常的构造方法
	 * 适用场景：将底层异常（如数据库异常、IO异常）包装成业务异常
	 * 用于异常链传递，保留原始异常信息
	 *
	 * @param cause 原始异常（cause）
	 */
	public HmdpFrameException(Throwable cause) {
		super(cause);
	}

	/**
	 * 包含错误信息和原始异常的构造方法
	 * 适用场景：业务异常有额外信息，同时需要保留原始异常链
	 *
	 * @param message 错误信息
	 * @param cause 原始异常
	 */
	public HmdpFrameException(String message, Throwable cause) {
		super(message, cause);
		this.message = message;
	}
}