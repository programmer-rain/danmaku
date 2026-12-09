/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.seq;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * 房间维度单调递增 seq 发号器 —— 号段模式（博客 7.1）。
 *
 * 一个 seq 同时解决三件事：
 *   1. 客户端按 seq 排序渲染，不依赖到达顺序，网络轻微乱序无感知；
 *   2. 断线重连按 seq 去重补帧；
 *   3. 推拉结合按 seq 补漏。
 *
 * 号段模式：每次批量借 1000 个号缓存本地，把"每条弹幕打一次 Redis"
 * 降为"每 1000 条打一次"，发号 QPS 直降 1000 倍。
 * 锁粒度为单个房间，房间之间互不影响。
 *
 * 教学说明：这里的 globalCounter 模拟 Redis INCRBY；
 * 生产可换 Leaf / Snowflake（去中心化，但跨机器不严格连续）。
 */
@Component
public class SegmentSeqGenerator {

    private static final long SEGMENT_SIZE = 1000;

    /** 模拟 Redis 的全局计数器：roomId -> 当前已发出的最大 seq */
    private final ConcurrentHashMap<Long, AtomicLong> globalCounter = new ConcurrentHashMap<>();

    /** 本地号段缓存：roomId -> {cursor 当前游标, end 号段边界} */
    private final ConcurrentHashMap<Long, long[]> roomSegment = new ConcurrentHashMap<>();

    public long next(long roomId) {
        long[] seg = roomSegment.computeIfAbsent(roomId, k -> new long[]{0, 0});
        // 只锁单个房间，粒度极细；号段内发号无竞争
        synchronized (seg) {
            if (seg[0] + 1 >= seg[1]) {
                // 号段用尽，批量借号（模拟 redis.opsForValue().increment(key, 1000)）
                long end = globalCounter.computeIfAbsent(roomId, k -> new AtomicLong())
                        .addAndGet(SEGMENT_SIZE);
                seg[0] = end - SEGMENT_SIZE;
                seg[1] = end;
            }
            return ++seg[0];
        }
    }
}
