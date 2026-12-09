/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.dispatch;

import com.rain.danmaku.config.DanmakuProperties;
import com.rain.danmaku.gateway.ChannelAttrs;
import com.rain.danmaku.metrics.MetricsCollector;
import com.rain.danmaku.model.DanmakuMsg;
import com.rain.danmaku.protocol.WsFrames;
import io.netty.channel.Channel;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.util.AttributeKey;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jctools.queues.MpscArrayQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 弹幕聚合下发器 —— 博客 6.3"整个系统最核心的一段代码"。
 *
 * 为什么不能直接 channelGroup.writeAndFlush(msg)？
 *   DefaultChannelGroup 的 writeAndFlush 是同步遍历所有 channel 逐个写入，
 *   在线超过 5000、弹幕频率一高，IO 线程直接阻塞，EventLoop 积压到抛
 *   RejectedExecutionException。
 *
 * 正确姿势的三大亮点：
 *   ① 脏连接队列 —— 只遍历"有数据"的连接，百万连接下从 O(总连接) 降到 O(活跃数)；
 *   ② MPSC 无锁入队 —— 业务线程不加锁（jctools 多生产者单消费者队列）；
 *   ③ 背压感知 —— 慢客户端直接丢弃，绝不拖垮服务端。
 *
 * 聚合收益（博客表格）：write 次数从千亿级降到千万级，服务端 CPU 下降 70%+。
 */
@Component
public class DanmuFlusher {

    private static final Logger log = LoggerFactory.getLogger(DanmuFlusher.class);

    /** 每连接下行缓冲：MPSC 无锁队列（多业务线程写，flush 线程读） */
    static final AttributeKey<MpscArrayQueue<DanmakuMsg>> QUEUE = AttributeKey.valueOf("dm.queue");
    /** 脏标记：CAS 保证同一连接在脏队列中只出现一次 */
    static final AttributeKey<AtomicBoolean> DIRTY = AttributeKey.valueOf("dm.dirty");

    private final int maxBatch;
    private final int queueCapacity;
    private final MetricsCollector metrics;

    /** 脏连接队列：只有队列里有数据的连接才会出现在这里 */
    private final ConcurrentLinkedQueue<Channel> dirtyQueue = new ConcurrentLinkedQueue<>();

    public DanmuFlusher(DanmakuProperties props, MetricsCollector metrics) {
        this.maxBatch = props.getDownstream().getMaxBatchPerFlush();
        this.queueCapacity = props.getDownstream().getChannelQueueCapacity();
        this.metrics = metrics;
    }

    /** 确保连接初始化了下行缓冲与脏标记 */
    public void initChannel(Channel ch) {
        ch.attr(QUEUE).setIfAbsent(new MpscArrayQueue<>(queueCapacity));
        ch.attr(DIRTY).setIfAbsent(new AtomicBoolean(false));
    }

    /**
     * 入队 O(1)。队列满则丢 —— 弹幕允许丢，绝不能 OOM。
     * P0 消息（礼物/公告）走 force：挤掉一条普通弹幕也要进队。
     */
    public boolean offer(Channel ch, DanmakuMsg d) {
        MpscArrayQueue<DanmakuMsg> q = ch.attr(QUEUE).get();
        if (q == null) {
            return false;
        }
        if (!q.offer(d)) {
            if (d.isReliable()) {
                q.poll();               // 可靠消息：腾出一个位置
                q.offer(d);
            } else {
                metrics.droppedBackpressure.incrementAndGet();
                return false;
            }
        }
        // CAS 保证同一连接在脏队列中只出现一次
        if (ch.attr(DIRTY).get().compareAndSet(false, true)) {
            dirtyQueue.offer(ch);
        }
        return true;
    }

    /**
     * 每个聚合窗口 flush 一次：把时间窗内的弹幕合并成 1 次 write。
     * 窗口选择（博客）：人眼对 100ms 内延迟无感；小房间 10~30ms 保体验，
     * 热点房间可拉到 100ms+ 保吞吐。
     */
    @Scheduled(fixedDelayString = "${danmaku.downstream.flush-window-ms:30}")
    public void flush() {
        Channel ch;
        while ((ch = dirtyQueue.poll()) != null) {
            ch.attr(DIRTY).get().set(false);
            if (!ch.isActive()) {
                continue;
            }
            MpscArrayQueue<DanmakuMsg> q = ch.attr(QUEUE).get();

            // 背压：TCP 发送缓冲区积压 = 客户端慢/弱网 -> 清空队列保命
            if (!ch.isWritable()) {
                int dropped = q.size();
                q.clear();
                metrics.droppedBackpressure.addAndGet(dropped);
                continue;
            }

            List<DanmakuMsg> batch = new ArrayList<>(maxBatch);
            q.drain(batch::add, maxBatch);
            if (!batch.isEmpty()) {
                Long roomId = ChannelAttrs.roomId(ch);
                String json = WsFrames.batch(roomId == null ? 0 : roomId, batch);
                // voidPromise：省掉 listener 对象分配（博客 6.4 细节）
                ch.writeAndFlush(new TextWebSocketFrame(json), ch.voidPromise());
                metrics.batchFlushCount.incrementAndGet();
                metrics.recordDelivered(batch.size());
            }
            // 窗口内积压未发完，重新标脏，下个窗口继续
            if (!q.isEmpty() && ch.attr(DIRTY).get().compareAndSet(false, true)) {
                dirtyQueue.offer(ch);
            }
        }
    }
}
