/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.cache;

import com.rain.danmaku.model.DanmakuMsg;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 热弹幕缓存 —— 博客存储层的"热数据"部分。
 *
 * 生产实现：Redis List 的 rightPush + trim(-1000, -1) 定长环形缓冲，
 * 内存占用恒定不膨胀；本 Demo 用内存双端队列表达同样语义。
 *
 * 作用：
 *   - 新用户进房：直接拉最近热弹幕，100ms 内完成画面补全，不用查历史库；
 *   - 断线重连：按 seq 增量拉取补漏；
 *   - 超大房间"推 offset 信号 + 客户端拉消息体"的消息体来源。
 *
 * 只有最近的热弹幕放这里；历史弹幕异步落冷存储（见 cold-archive 消费组），
 * 只有回放、审计场景才查冷库 —— 冷热分离，存储成本降 80%。
 */
@Component
public class HotDanmakuCache {

    /** 单房间最多保留的热弹幕条数（博客口径 200~1000） */
    private static final int MAX_HOT_COUNT = 1000;

    private static class RoomBuffer {
        final ArrayDeque<DanmakuMsg> deque = new ArrayDeque<>();

        synchronized void addAll(List<DanmakuMsg> list) {
            for (DanmakuMsg m : list) {
                deque.addLast(m);
            }
            // rightPush + trim：定长环形缓冲，内存恒定
            while (deque.size() > MAX_HOT_COUNT) {
                deque.pollFirst();
            }
        }

        /** 增量拉取：返回 seq > sinceSeq 的最多 limit 条 */
        synchronized List<DanmakuMsg> since(long sinceSeq, int limit) {
            List<DanmakuMsg> result = new ArrayList<>();
            for (DanmakuMsg m : deque) {
                if (m.getSeq() > sinceSeq) {
                    result.add(m);
                    if (result.size() >= limit) {
                        break;
                    }
                }
            }
            return result;
        }

        synchronized List<DanmakuMsg> recent(int n) {
            int skip = Math.max(0, deque.size() - n);
            List<DanmakuMsg> result = new ArrayList<>(Math.min(n, deque.size()));
            int i = 0;
            for (DanmakuMsg m : deque) {
                if (i++ >= skip) {
                    result.add(m);
                }
            }
            return result;
        }

        synchronized long lastSeq() {
            return deque.isEmpty() ? 0 : deque.peekLast().getSeq();
        }
    }

    private final ConcurrentHashMap<Long, RoomBuffer> buffers = new ConcurrentHashMap<>();

    public void addAll(long roomId, List<DanmakuMsg> list) {
        if (list.isEmpty()) {
            return;
        }
        buffers.computeIfAbsent(roomId, k -> new RoomBuffer()).addAll(list);
    }

    public List<DanmakuMsg> pull(long roomId, long sinceSeq, int limit) {
        RoomBuffer buf = buffers.get(roomId);
        return buf == null ? Collections.emptyList() : buf.since(sinceSeq, limit);
    }

    public List<DanmakuMsg> recent(long roomId, int n) {
        RoomBuffer buf = buffers.get(roomId);
        return buf == null ? Collections.emptyList() : buf.recent(n);
    }

    public long lastSeq(long roomId) {
        RoomBuffer buf = buffers.get(roomId);
        return buf == null ? 0 : buf.lastSeq();
    }
}
