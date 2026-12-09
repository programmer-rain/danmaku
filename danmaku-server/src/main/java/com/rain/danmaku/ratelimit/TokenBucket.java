/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.ratelimit;

/**
 * 本地令牌桶 —— 博客 8.1 中的"网关本地 JVM 版预限流"：
 * 把明显超频的请求在入口就丢掉，连 Redis 都不用打。
 *
 * 特性：允许一定突发流量（桶容量），随后按恒定速率补充令牌。
 * 适合网关入口平滑限流（房间维度总 QPS 保护）。
 */
public class TokenBucket {

    private final long capacity;
    private final double ratePerSecond;
    private double tokens;
    private long lastRefillMs;

    public TokenBucket(long capacity, double ratePerSecond) {
        this.capacity = capacity;
        this.ratePerSecond = ratePerSecond;
        this.tokens = capacity;
        this.lastRefillMs = System.currentTimeMillis();
    }

    public synchronized boolean tryAcquire() {
        long now = System.currentTimeMillis();
        // 按经过时间补充令牌，不超过桶容量
        tokens = Math.min(capacity, tokens + (now - lastRefillMs) * ratePerSecond / 1000.0);
        lastRefillMs = now;
        if (tokens >= 1) {
            tokens -= 1;
            return true;
        }
        return false;
    }
}
