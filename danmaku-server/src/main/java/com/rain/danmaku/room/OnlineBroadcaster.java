/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.room;

import com.rain.danmaku.protocol.WsFrames;
import io.netty.channel.Channel;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import java.util.Map;
import java.util.Set;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 在线人数定时广播。
 *
 * 这里演示博客 6.4 的"一次编码、百万人共享"：
 * 同一个房间的所有连接收到的是同一份字节 ——
 * 只序列化一次，循环里用 retainedDuplicate() 复用引用计数，
 * 避免每个连接重复编码。
 */
@Component
public class OnlineBroadcaster {

    private final RoomRegistry roomRegistry;

    public OnlineBroadcaster(RoomRegistry roomRegistry) {
        this.roomRegistry = roomRegistry;
    }

    @Scheduled(fixedDelay = 2_000)
    public void broadcast() {
        Map<Long, Long> online = roomRegistry.onlineSnapshot();
        online.forEach((roomId, count) -> {
            Set<Channel> viewers = roomRegistry.localViewers(roomId);
            if (viewers.isEmpty()) {
                return;
            }
            // 只编码一次，房间内所有连接共享同一份字节
            TextWebSocketFrame template = new TextWebSocketFrame(WsFrames.online(roomId, count));
            for (Channel ch : viewers) {
                if (ch.isActive()) {
                    ch.writeAndFlush(new TextWebSocketFrame(template.content().retainedDuplicate()),
                            ch.voidPromise());
                }
            }
            template.release();
        });
    }
}
