/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.mq;

import com.rain.danmaku.metrics.MetricsCollector;
import com.rain.danmaku.model.DanmakuMsg;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 内存版消息队列 —— 模拟 Kafka 的两个核心语义（博客第四章）：
 *
 * ① 按 roomId 哈希分区：同一直播间消息进同一分区，单线程消费，房内天然有序；
 * ② 消费组广播：每个消费组独立拥有一份全量数据（对应"独立 consumer group"）。
 *
 * 博客中最容易踩的坑：
 *   如果每个网关节点用同一个 consumer group 消费 Kafka，分区会被负载均衡给
 *   不同节点，一条弹幕只会被一个节点消费——其他节点上的用户就收不到弹幕了。
 *   正确姿势是每个网关节点用独立的 consumer group（或 assign 全部分区）。
 *
 * 本 Demo 为单进程，两个消费组分别是：
 *   - "gateway-dispatch"：分发服务，扇出到网关连接（对应生产链路）；
 *   - "cold-archive"   ：冷存储归档，模拟 Kafka -> ClickHouse 的异步入库。
 * 两个组各自收到全量消息，直观演示"广播语义"。
 */
@Component
public class InMemoryMq {

    private static final Logger log = LoggerFactory.getLogger(InMemoryMq.class);

    /** 分区数：生产上随流量水平扩容，吞吐线性增长 */
    private static final int PARTITION_COUNT = 8;
    /** 每个"分区 x 消费组"的堆积队列容量：满了触发背压丢弃（模拟 MQ 堆积保护） */
    private static final int QUEUE_CAPACITY = 20_000;

    private static class Partition {
        final int id;
        /** groupId -> 该组在本分区的独立队列 */
        final Map<String, BlockingQueue<DanmakuMsg>> groupQueues = new ConcurrentHashMap<>();

        Partition(int id) {
            this.id = id;
        }
    }

    private final List<Partition> partitions = new ArrayList<>();
    private final MetricsCollector metrics;
    private final ExecutorService consumers = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "mq-consumer");
        t.setDaemon(true);
        return t;
    });
    private volatile boolean running = true;

    public InMemoryMq(MetricsCollector metrics) {
        this.metrics = metrics;
        for (int i = 0; i < PARTITION_COUNT; i++) {
            partitions.add(new Partition(i));
        }
    }

    /** 按 roomId 哈希分区发布（对应 Kafka partition key = roomId，保序） */
    public void publish(long roomId, DanmakuMsg msg) {
        Partition p = partitions.get(partition(roomId));
        for (BlockingQueue<DanmakuMsg> q : p.groupQueues.values()) {
            if (!q.offer(msg)) {
                metrics.mqDropped.incrementAndGet();
            }
        }
    }

    /**
     * 以独立消费组订阅全部分区（广播语义）。
     * 每个分区一个消费线程：单线程消费保证房内严格有序（博客"分区与优先级"）。
     * 回调以批量形式交付，呼应"批量消费"设计。
     */
    public void subscribe(String groupId, Consumer<List<DanmakuMsg>> batchHandler) {
        for (Partition p : partitions) {
            BlockingQueue<DanmakuMsg> queue = new LinkedBlockingQueue<>(QUEUE_CAPACITY);
            p.groupQueues.put(groupId, queue);
            consumers.submit(() -> consumeLoop(p.id, queue, batchHandler));
        }
        log.info("[MQ] consumer group [{}] subscribed {} partitions", groupId, PARTITION_COUNT);
    }

    private void consumeLoop(int partitionId, BlockingQueue<DanmakuMsg> queue,
                             Consumer<List<DanmakuMsg>> batchHandler) {
        List<DanmakuMsg> batch = new ArrayList<>(256);
        while (running) {
            try {
                DanmakuMsg first = queue.poll(200, TimeUnit.MILLISECONDS);
                if (first == null) {
                    continue;
                }
                batch.add(first);
                queue.drainTo(batch, 255);    // 攒够一批再处理，不是来一条推一条
                batchHandler.accept(batch);
                batch.clear();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.error("[MQ] partition {} consume error", partitionId, e);
                batch.clear();
            }
        }
    }

    /** 当前总堆积量（监控指标之一） */
    public int backlog() {
        int sum = 0;
        for (Partition p : partitions) {
            for (BlockingQueue<DanmakuMsg> q : p.groupQueues.values()) {
                sum += q.size();
            }
        }
        return sum;
    }

    private int partition(long roomId) {
        return (int) (Long.hashCode(roomId) & 0x7FFF_FFFF) % PARTITION_COUNT;
    }

    @PreDestroy
    public void shutdown() {
        running = false;
        consumers.shutdownNow();
    }
}
