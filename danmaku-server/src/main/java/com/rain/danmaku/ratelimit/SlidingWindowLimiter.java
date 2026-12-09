/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.ratelimit;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 滑动窗口限流器 —— 博客 8.1 中"Redis ZSet + Lua"方案的单机内存版。
 *
 * 生产实现（博客 Lua 脚本）：
 *   ZREMRANGEBYSCORE 清理窗口外数据 -> ZCARD 计数 -> 未超限则 ZADD 当前时间戳。
 * 这里用 Deque&lt;Long&gt; 时间戳队列表达同样的语义，便于单机直接运行；
 * 换成 Redis 实现时接口不变。
 *
 * 对比三种限流算法（博客表格）：
 *   固定窗口：实现最简单，但窗口边界有突刺；
 *   滑动窗口：毫秒级精准、无边界突刺，适合用户级频控（本实现）；
 *   令牌桶：允许突发，适合网关入口平滑限流（见 TokenBucket）。
 */
@Component
public class SlidingWindowLimiter {

    private final ConcurrentHashMap<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    /**
     * @return true 放行 / false 限流
     */
    public boolean tryAcquire(String key, long windowMs, int maxPerWindow) {
        long now = System.currentTimeMillis();
        Deque<Long> dq = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (dq) {
            // 清理窗口外的过期时间戳（对应 ZREMRANGEBYSCORE）
            while (!dq.isEmpty() && dq.peekFirst() <= now - windowMs) {
                dq.pollFirst();
            }
            if (dq.size() >= maxPerWindow) {
                return false;   // 对应 Lua 脚本 return 0
            }
            dq.addLast(now);    // 对应 ZADD
            return true;
        }
    }

    /** 定期清理长期不活跃的 key，防止内存缓慢膨胀（对应 PEXPIRE） */
    @Scheduled(fixedDelay = 60_000)
    public void cleanup() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Deque<Long>>> it = windows.entrySet().iterator();
        while (it.hasNext()) {
            Deque<Long> dq = it.next().getValue();
            synchronized (dq) {
                if (dq.isEmpty() || dq.peekLast() < now - 120_000) {
                    it.remove();
                }
            }
        }
    }
}
