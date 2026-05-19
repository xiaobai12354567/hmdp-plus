---@diagnostic disable: undefined-global
-- ============================================
-- 秒杀扣减库存 Lua 脚本（原子操作）
-- 功能：时间校验、状态校验、库存扣减、用户记录、日志记录
-- ============================================

-- ========== KEYS 参数（Redis Key） ==========
local stockKey = KEYS[1]           -- 库存Key：seckill:stock:{voucherId}
local seckillUserKey = KEYS[2]     -- 已购用户集合Key：seckill:user:{voucherId}
local traceLogKey = KEYS[3]        -- 追踪日志Key：seckill:trace:log:{voucherId}

-- ========== ARGV 参数（业务参数） ==========
local voucherId = ARGV[1]          -- 优惠券ID
local userId = ARGV[2]             -- 用户ID
local beginTime = tonumber(ARGV[3]) -- 秒杀开始时间（毫秒时间戳）
local endTime = tonumber(ARGV[4])   -- 秒杀结束时间（毫秒时间戳）
local status = tonumber(ARGV[5])    -- 活动状态（1待开始 2进行中 3已结束 4已关闭 5库存不足）
local orderId = ARGV[6]            -- 订单ID（雪花算法生成）
local traceId = ARGV[7]            -- 追踪ID（全链路追踪标识）
local logType = ARGV[8]            -- 日志类型（扣减/恢复）
local ttlSeconds = tonumber(ARGV[9]) -- 日志过期时间（秒）

-- ========== 获取当前时间（Redis服务器时间） ==========
-- 使用 Redis 的 TIME 命令获取服务器时间，保证分布式环境下时间一致性
local timeArr = redis.call('TIME')  -- TIME 返回 {秒数, 微秒数}
local nowMillis = tonumber(timeArr[1]) * 1000 + math.floor(tonumber(timeArr[2]) / 1000)

-- ========== 1. 校验：活动是否开始 ==========
-- 如果当前时间 < 开始时间，活动未开始
if nowMillis < beginTime then
    return string.format('{"%s": %d}', 'code', 10002)  -- code=10002: 活动未开始
end

-- ========== 2. 校验：活动是否已结束 ==========
-- 如果当前时间 > 结束时间，活动已结束
if nowMillis > endTime then
    return string.format('{"%s": %d}', 'code', 10003)  -- code=10003: 活动已结束
end

-- ========== 3. 校验：活动状态是否正常 ==========
-- status == 2 表示活动已关闭（运营手动关闭）
if (status == 2) then
    return string.format('{"%s": %d}', 'code', 10011)  -- code=10011: 活动已关闭
end

-- status == 3 表示活动已结束（另一种状态标识）
if (status == 3) then
    return string.format('{"%s": %d}', 'code', 10012)  -- code=10012: 活动已结束
end

-- ========== 4. 获取当前库存 ==========
local stock = redis.call('get', stockKey);
if not stock then
    -- 库存Key不存在（可能未初始化）
    return string.format('{"%s": %d}', 'code', 10004)  -- code=10004: 库存不存在
end

-- ========== 5. 校验：库存是否充足 ==========
if (tonumber(stock) <= 0) then
    return string.format('{"%s": %d}', 'code', 10005)  -- code=10005: 库存不足
end

-- ========== 6. 校验：用户是否已经购买过（一人一单） ==========
if (redis.call('sismember', seckillUserKey, userId) == 1) then
    return string.format('{"%s": %d}', 'code', 10006)  -- code=10006: 用户已购买，重复下单
end

-- ========== 7. 执行扣减库存 ==========
local beforeQty = tonumber(stock)   -- 扣减前库存
local changeQty = 1                 -- 扣减数量（秒杀一次只能买一个）
local afterQty = beforeQty - changeQty  -- 扣减后库存

redis.call('incrby', stockKey, -changeQty)  -- 原子性扣减库存
redis.call('sadd', seckillUserKey, userId)  -- 将用户加入已购集合

-- ========== 8. 记录追踪日志（HSET + 过期时间） ==========
-- 再次获取当前时间（用于日志记录）
local timeArr2 = redis.call('TIME')
local logNowMillis = tonumber(timeArr2[1]) * 1000 + math.floor(tonumber(timeArr2[2]) / 1000)

-- 构建日志JSON对象
local logEntry = cjson.encode({
  logType = logType,        -- 日志类型（扣减/恢复）
  ts = logNowMillis,        -- 日志时间戳（毫秒）
  orderId = orderId,        -- 订单ID
  traceId = traceId,        -- 追踪ID
  userId = userId,          -- 用户ID
  voucherId = voucherId,    -- 优惠券ID
  beforeQty = beforeQty,    -- 操作前库存
  changeQty = changeQty,    -- 变更数量
  afterQty = afterQty       -- 操作后库存
})

-- 将日志存储到 Hash 中，field 为 traceId，value 为 JSON 字符串
-- 这样可以通过 traceId 快速查询单次请求的完整日志
redis.call('hset', traceLogKey, traceId, logEntry)

-- 设置 Hash 的过期时间（避免内存无限增长）
-- 过期时间通常是秒杀结束时间 + 1天，保证活动结束后还能对账
if ttlSeconds and ttlSeconds > 0 then
  redis.call('expire', traceLogKey, ttlSeconds)
end

-- ========== 9. 返回成功结果（JSON格式） ==========
-- 返回完整的库存变化信息，方便业务层记录对账
return string.format('{"%s": %d, "%s": %s, "%s": %s, "%s": %s}',
    'code', 0,                    -- code=0: 成功
    'beforeQty', beforeQty,       -- 操作前库存
    'deductQty', changeQty,       -- 扣减数量
    'afterQty', afterQty          -- 操作后库存
)
