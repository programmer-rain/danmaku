/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.metrics;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * 全链路指标收集器 —— 对应博客"监控先行"：
 * 单机连接数、MQ 堆积、端到端延迟、丢弃率，这四个指标必须有大盘和告警。
 */
@Component
public class MetricsCollector {

    // ---- 上行 ----
    /** 校验通过、进入聚合器（即将写 MQ）的弹幕数 */
    public final AtomicLong received = new AtomicLong();
    /** 幂等拦截（重复消息）数 */
    public final AtomicLong droppedIdempotent = new AtomicLong();
    /** 限流拦截数 */
    public final AtomicLong droppedRateLimit = new AtomicLong();
    /** 敏感词拦截数 */
    public final AtomicLong droppedFilter = new AtomicLong();
    /** 环形缓冲满丢弃数（第一级削峰背压） */
    public final AtomicLong droppedRingFull = new AtomicLong();

    // ---- MQ ----
    public final AtomicLong mqPublished = new AtomicLong();
    public final AtomicLong mqDropped = new AtomicLong();
    public final AtomicLong coldArchived = new AtomicLong();

    // ---- 下行 ----
    /** 房间窗口加权采样丢弃数 */
    public final AtomicLong droppedSampling = new AtomicLong();
    /** 慢客户端背压丢弃数 */
    public final AtomicLong droppedBackpressure = new AtomicLong();
    /** 下行聚合批次数量（对比弹幕条数可直观看出聚合收益） */
    public final AtomicLong batchFlushCount = new AtomicLong();
    /** 实际写入连接的弹幕条数 */
    public final AtomicLong delivered = new AtomicLong();

    private final RateMeter receiveMeter = new RateMeter();
    private final RateMeter deliverMeter = new RateMeter();
    private final LatencyTracker latency = new LatencyTracker();

    public void recordReceived(long n) {
        received.addAndGet(n);
        receiveMeter.mark(n);
    }

    public void recordDelivered(long n) {
        delivered.addAndGet(n);
        deliverMeter.mark(n);
    }

    public void recordLatency(long ms) {
        latency.record(ms);
    }

    public double receiveQps() {
        return receiveMeter.ratePerSecond();
    }

    public double deliverQps() {
        return deliverMeter.ratePerSecond();
    }

    /** 汇总快照，供 /api/stats 输出 */
    public Map<String, Object> snapshot(Map<Long, Long> onlineByRoom, int mqBacklog, long totalConnections) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("onlineByRoom", onlineByRoom);
        map.put("totalConnections", totalConnections);
        map.put("receiveQps", Math.round(receiveMeter.ratePerSecond()));
        map.put("deliverQps", Math.round(deliverMeter.ratePerSecond()));
        map.put("received", received.get());
        map.put("delivered", delivered.get());
        map.put("batchFlushCount", batchFlushCount.get());
        map.put("mqPublished", mqPublished.get());
        map.put("mqBacklog", mqBacklog);
        map.put("coldArchived", coldArchived.get());

        Map<String, Long> drops = new LinkedHashMap<>();
        drops.put("idempotent", droppedIdempotent.get());
        drops.put("rateLimit", droppedRateLimit.get());
        drops.put("filter", droppedFilter.get());
        drops.put("ringFull", droppedRingFull.get());
        drops.put("sampling", droppedSampling.get());
        drops.put("backpressure", droppedBackpressure.get());
        drops.put("mqFull", mqDropped.get());
        map.put("dropped", drops);

        map.put("latency", latency.snapshot());
        return map;
    }
}
