/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.metrics;

/**
 * 滑动窗口 QPS 统计：按"秒槽"计数，取最近若干个完整秒的平均值。
 * 教学说明：生产上一般接入 Prometheus / Micrometer，这里用最朴素的实现讲清原理。
 */
public class RateMeter {

    private static final int SLOTS = 10;

    private final long[] counts = new long[SLOTS];
    private final long[] seconds = new long[SLOTS];

    public synchronized void mark(long n) {
        long sec = System.currentTimeMillis() / 1000;
        int idx = (int) (sec % SLOTS);
        if (seconds[idx] != sec) {
            seconds[idx] = sec;
            counts[idx] = 0;
        }
        counts[idx] += n;
    }

    /** 最近若干完整秒的平均每秒速率 */
    public synchronized double ratePerSecond() {
        long nowSec = System.currentTimeMillis() / 1000;
        long sum = 0;
        int span = 0;
        for (int i = 0; i < SLOTS; i++) {
            // 只统计"已完成的秒"，当前秒数据不完整不参与平均
            if (seconds[i] < nowSec && seconds[i] > nowSec - 6) {
                sum += counts[i];
                span++;
            }
        }
        return span == 0 ? 0 : (double) sum / span;
    }
}
