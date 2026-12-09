/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.ratelimit;

import com.rain.danmaku.config.DanmakuProperties;
import com.rain.danmaku.metrics.MetricsCollector;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * 四层限流中的前两层（博客 8.1 表格）：
 *   用户级 —— 单用户发送频率，滑动窗口（5 条/10 秒）；
 *   房间级 —— 单房间总 QPS，令牌桶（按直播间热度可调，这里用固定配置）。
 * 网关级（单机连接数）与全局级（集群 QPS）在真实系统中由 LB/网关集群完成。
 */
@Service
public class RateLimiterService {

    private final SlidingWindowLimiter slidingWindow;
    private final DanmakuProperties props;
    private final MetricsCollector metrics;
    /** 每个房间一个令牌桶 */
    private final ConcurrentHashMap<Long, TokenBucket> roomBuckets = new ConcurrentHashMap<>();

    public RateLimiterService(SlidingWindowLimiter slidingWindow,
                              DanmakuProperties props,
                              MetricsCollector metrics) {
        this.slidingWindow = slidingWindow;
        this.props = props;
        this.metrics = metrics;
    }

    /**
     * @return true 放行；false 已限流（指标已记录）
     */
    public boolean tryAcquire(String userId, long roomId) {
        DanmakuProperties.RateLimit cfg = props.getRateLimit();
        // ① 用户级滑动窗口：防单人刷屏
        if (!slidingWindow.tryAcquire("rl:user:" + roomId + ":" + userId,
                cfg.getUserWindowMs(), cfg.getUserMaxPerWindow())) {
            metrics.droppedRateLimit.incrementAndGet();
            return false;
        }
        // ② 房间级令牌桶：防整个房间把下游打爆
        TokenBucket bucket = roomBuckets.computeIfAbsent(roomId,
                k -> new TokenBucket(cfg.getRoomBucketCapacity(), cfg.getRoomTokensPerSecond()));
        if (!bucket.tryAcquire()) {
            metrics.droppedRateLimit.incrementAndGet();
            return false;
        }
        return true;
    }
}
