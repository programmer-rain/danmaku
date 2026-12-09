/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.room;

import com.rain.danmaku.gateway.ChannelAttrs;
import com.rain.danmaku.util.HyperLogLog;
import io.netty.channel.Channel;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 网关本地房间表 —— 博客 6.2"精准投递的基石"。
 *
 * 内存维护 roomId -> 本地 Channel 集合，扇出时只投递给
 * "持有该房间观众连接"的节点/连接，而不是全量扫描。
 *
 * 两个没踩过坑写不出来的细节：
 *   1. remove(roomId, set) CAS 双参删除：防"判断为空"和"删除"之间
 *      恰好有新连接加入导致误删的并发问题；
 *   2. 空房间及时移除：否则百万房间累积 -> 内存泄漏。
 *
 * 百万连接下推荐 ConcurrentHashMap.newKeySet() 或分片 Set；
 * CopyOnWriteArraySet 在写多场景有复制开销。
 */
@Component
public class RoomRegistry {

    /** roomId -> 本机该房间的连接集合 */
    private final ConcurrentHashMap<Long, Set<Channel>> roomChannels = new ConcurrentHashMap<>();

    /** roomId -> HyperLogLog 累计观看 UV（博客"冷知识"：12KB 统计百万 UV） */
    private final ConcurrentHashMap<Long, HyperLogLog> uvCounters = new ConcurrentHashMap<>();

    public void join(long roomId, Channel ch) {
        roomChannels.computeIfAbsent(roomId, k -> ConcurrentHashMap.newKeySet()).add(ch);
        String userId = ChannelAttrs.userId(ch);
        if (!userId.isEmpty()) {
            uvCounters.computeIfAbsent(roomId, k -> new HyperLogLog()).add(userId);
        }
    }

    public void leave(long roomId, Channel ch) {
        Set<Channel> set = roomChannels.get(roomId);
        if (set == null) {
            return;
        }
        set.remove(ch);
        // 空房间必须移除；CAS 双参删除，避免并发下误删新加入的连接集合
        if (set.isEmpty()) {
            roomChannels.remove(roomId, set);
        }
    }

    public Set<Channel> localViewers(long roomId) {
        return roomChannels.getOrDefault(roomId, Collections.emptySet());
    }

    public long online(long roomId) {
        Set<Channel> set = roomChannels.get(roomId);
        return set == null ? 0 : set.size();
    }

    public long totalConnections() {
        return roomChannels.values().stream().mapToLong(Set::size).sum();
    }

    public Map<Long, Long> onlineSnapshot() {
        Map<Long, Long> map = new ConcurrentHashMap<>();
        roomChannels.forEach((roomId, set) -> map.put(roomId, (long) set.size()));
        return map;
    }

    public long uv(long roomId) {
        HyperLogLog hll = uvCounters.get(roomId);
        return hll == null ? 0 : hll.estimate();
    }
}
