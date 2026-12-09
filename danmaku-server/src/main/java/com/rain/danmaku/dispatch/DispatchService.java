/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.dispatch;

import com.rain.danmaku.cache.HotDanmakuCache;
import com.rain.danmaku.config.DanmakuProperties;
import com.rain.danmaku.gateway.ChannelAttrs;
import com.rain.danmaku.metrics.MetricsCollector;
import com.rain.danmaku.model.DanmakuMsg;
import com.rain.danmaku.mq.InMemoryMq;
import com.rain.danmaku.room.RoomRegistry;
import io.netty.channel.Channel;
import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 弹幕分发服务 —— 博客第五章消息分发层的"分发"角色。
 *
 * 链路（模式 A：网关直接消费，链路最短、延迟最低）：
 *   MQ 广播 -> 按房间分组 -> 加权采样控量 -> 写热缓存 -> 查本地房间表 -> 逐连接投递
 *
 * 这里体现了博客 6.1 的三级降压思想：
 *   节点级扇出（消息只到持有连接的节点）
 *   -> 本地房间表（精准投递而非全量扫描）
 *   -> 时间窗聚合（DanmuFlusher 合并成一个包发出）。
 */
@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);

    private final InMemoryMq mq;
    private final RoomRegistry roomRegistry;
    private final DanmuFlusher flusher;
    private final HotDanmakuCache hotCache;
    private final MetricsCollector metrics;
    private final DanmakuProperties props;

    public DispatchService(InMemoryMq mq, RoomRegistry roomRegistry, DanmuFlusher flusher,
                           HotDanmakuCache hotCache, MetricsCollector metrics,
                           DanmakuProperties props) {
        this.mq = mq;
        this.roomRegistry = roomRegistry;
        this.flusher = flusher;
        this.hotCache = hotCache;
        this.metrics = metrics;
        this.props = props;
    }

    @PostConstruct
    public void init() {
        // 独立消费组 = 广播语义（博客"最容易踩的坑"）
        mq.subscribe("gateway-dispatch", this::onDispatchBatch);
        // 第二个消费组：模拟 Kafka -> ClickHouse 的冷存储异步归档，与分发互不影响
        mq.subscribe("cold-archive", this::onColdBatch);
    }

    private void onDispatchBatch(List<DanmakuMsg> batch) {
        // 按房间分组：消费端按房间喂给下行管道（博客"消费端批量聚合"）
        Map<Long, List<DanmakuMsg>> byRoom =
                batch.stream().collect(Collectors.groupingBy(DanmakuMsg::getRoomId));

        byRoom.forEach((roomId, list) -> {
            // ① 加权采样：超过房间窗口上限时，高等级保底、普通弹幕按权重抽样
            int maxPerWindow = props.getDownstream().getMaxPerRoomWindow();
            List<DanmakuMsg> out = WeightedSampler.sample(list, maxPerWindow);
            if (out.size() < list.size()) {
                metrics.droppedSampling.addAndGet(list.size() - out.size());
            }

            // ② 写热缓存：进房补全 / 断线补齐 / 推拉结合的"拉"数据源
            hotCache.addAll(roomId, out);

            // ③ 查本地房间表扇出：没有本房间连接的节点，一条消息都不浪费
            Set<Channel> viewers = roomRegistry.localViewers(roomId);
            if (viewers.isEmpty()) {
                return;
            }

            // ④ 热度采样：稳定分桶，同一用户始终看同一个桶，画面不忽闪
            int sampleRate = Sampler.sampleRate(viewers.size());
            for (Channel ch : viewers) {
                int uidHash = ChannelAttrs.uidHash(ch);
                for (DanmakuMsg d : out) {
                    if (Sampler.shouldDeliver(d, uidHash, sampleRate)) {
                        flusher.offer(ch, d);
                    }
                }
            }
        });
    }

    /** 冷存储归档：只计数留痕，模拟异步入冷库，绝不拖慢热链路 */
    private void onColdBatch(List<DanmakuMsg> batch) {
        metrics.coldArchived.addAndGet(batch.size());
        if (log.isDebugEnabled()) {
            log.debug("[cold-archive] archived {} danmaku", batch.size());
        }
    }
}
