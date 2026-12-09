/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.metrics;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 端到端延迟采样器：环形数组记录最近 N 个延迟样本，按需算分位数。
 * 教学 Demo 中由压测机器人上报（同一 JVM 内时钟一致，可直接相减）。
 */
public class LatencyTracker {

    private static final int CAPACITY = 4096;

    private final long[] ring = new long[CAPACITY];
    private final AtomicInteger index = new AtomicInteger();
    private final AtomicLong count = new AtomicLong();

    public void record(long latencyMs) {
        if (latencyMs < 0) {
            return;
        }
        ring[Math.floorMod(index.getAndIncrement(), CAPACITY)] = latencyMs;
        count.incrementAndGet();
    }

    public Map<String, Long> snapshot() {
        int n = (int) Math.min(count.get(), CAPACITY);
        Map<String, Long> result = new LinkedHashMap<>();
        if (n == 0) {
            result.put("count", 0L);
            result.put("avg", 0L);
            result.put("p50", 0L);
            result.put("p99", 0L);
            return result;
        }
        long[] copy = Arrays.copyOf(ring, n);
        Arrays.sort(copy);
        long sum = 0;
        for (long v : copy) {
            sum += v;
        }
        result.put("count", count.get());
        result.put("avg", sum / n);
        result.put("p50", copy[n / 2]);
        result.put("p99", copy[Math.min(n - 1, (int) (n * 0.99))]);
        return result;
    }
}
