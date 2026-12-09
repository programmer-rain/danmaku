/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.aggregator;

import com.rain.danmaku.config.DanmakuProperties;
import com.rain.danmaku.metrics.MetricsCollector;
import com.rain.danmaku.model.DanmakuMsg;
import com.rain.danmaku.mq.InMemoryMq;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 弹幕本地聚合器（Disruptor 思想）—— 博客"三级削峰"的第一级。
 *
 * 把单条写 MQ 的 10 万 QPS，聚合成批量写：
 * 环形数组 + CAS + 批量 flush，全程无锁，近乎零 GC。
 *
 * 面试加分的五个亮点（博客原话）：
 *   1. 位运算取模：(idx + 1) & (ring.length - 1)，容量必须是 2 的幂；
 *   2. CAS 无锁：多生产者并发 offer 不加锁；
 *   3. 满了直接丢：保实时性，宁可丢消息也不能阻塞 IO 线程（背压）；
 *   4. 批量 IO：一次发送数百条，网络调用次数降两个数量级；
 *   5. 及时置 null：避免跨代引用导致 GC 问题。
 */
@Component
public class DanmakuAggregator {

    private final DanmakuMsg[] ring;
    private final int mask;
    /** 写游标：生产者 CAS 推进 */
    private final AtomicInteger writeIndex = new AtomicInteger(0);
    /** flush 游标：单消费者（定时任务）推进 */
    private final AtomicInteger flushedIndex = new AtomicInteger(0);

    private final InMemoryMq mq;
    private final MetricsCollector metrics;

    public DanmakuAggregator(DanmakuProperties props, InMemoryMq mq, MetricsCollector metrics) {
        int size = props.getAggregator().getRingSize();
        if ((size & (size - 1)) != 0) {
            throw new IllegalArgumentException("ring-size 必须是 2 的幂，当前=" + size);
        }
        this.ring = new DanmakuMsg[size];
        this.mask = size - 1;
        this.mq = mq;
        this.metrics = metrics;
    }

    /**
     * 无锁入队。环形缓冲满时直接丢弃（背压机制）——
     * 弹幕是"高频短命的广播流"，宁可丢消息也不能阻塞调用方。
     */
    public boolean offer(DanmakuMsg msg) {
        while (true) {
            int idx = writeIndex.get();
            int next = (idx + 1) & mask;            // 位运算取模
            if (next == flushedIndex.get()) {       // 满了直接丢，保实时性
                metrics.droppedRingFull.incrementAndGet();
                return false;
            }
            if (writeIndex.compareAndSet(idx, next)) {  // CAS 无锁
                ring[idx] = msg;
                return true;
            }
        }
    }

    /**
     * 定时批量 flush：一次把窗口内消息全部写入 MQ。
     *
     * 教学细节：CAS 成功后生产者才写数组元素，因此 flush 可能读到尚未赋值的槽位，
     * 遇到 null 就停在原地等下一轮，保证不丢不乱。
     */
    @Scheduled(fixedDelayString = "${danmaku.aggregator.flush-interval-ms:10}")
    public void flush() {
        int end = writeIndex.get();
        int start = flushedIndex.get();
        if (end == start) {
            return;
        }
        List<DanmakuMsg> batch = new ArrayList<>(512);
        int i = start;
        while (i != end) {
            DanmakuMsg m = ring[i];
            if (m == null) {
                break;      // 生产者还没写完，下轮再收
            }
            batch.add(m);
            ring[i] = null; // 及时置 null，避免跨代引用导致 GC 问题
            i = (i + 1) & mask;
        }
        if (!batch.isEmpty()) {
            for (DanmakuMsg m : batch) {
                mq.publish(m.getRoomId(), m);   // roomId 即分区键，保序
            }
            metrics.mqPublished.addAndGet(batch.size());
        }
        flushedIndex.set(i);
    }
}
