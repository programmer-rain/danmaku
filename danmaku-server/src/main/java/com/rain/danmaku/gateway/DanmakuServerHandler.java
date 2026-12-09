/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.gateway;

import com.rain.danmaku.cache.HotDanmakuCache;
import com.rain.danmaku.dispatch.DanmuFlusher;
import com.rain.danmaku.metrics.MetricsCollector;
import com.rain.danmaku.model.DanmakuMsg;
import com.rain.danmaku.protocol.WsFrames;
import com.rain.danmaku.room.RoomRegistry;
import com.rain.danmaku.service.DanmakuSendService;
import com.fasterxml.jackson.databind.JsonNode;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.timeout.IdleStateEvent;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 网关业务处理器：进房 / 弹幕上行 / 心跳 / 空闲剔除。
 *
 * 博客强调"千万别在 IO 线程做任何重活"：
 * 弹幕发送的校验链路统一丢进业务线程池，EventLoop 只做编解码与读写。
 * （本 Demo 的校验全为内存操作、微秒级，放业务池是为了演示正确的线程模型。）
 */
@Component
@ChannelHandler.Sharable
public class DanmakuServerHandler extends SimpleChannelInboundHandler<TextWebSocketFrame> {

    private static final Logger log = LoggerFactory.getLogger(DanmakuServerHandler.class);

    private final RoomRegistry roomRegistry;
    private final HotDanmakuCache hotCache;
    private final DanmuFlusher flusher;
    private final DanmakuSendService sendService;
    private final MetricsCollector metrics;

    /** 业务线程池：耗时业务逻辑不进 IO 线程 */
    private final ExecutorService bizPool = Executors.newFixedThreadPool(
            Runtime.getRuntime().availableProcessors() * 2,
            r -> {
                Thread t = new Thread(r, "danmaku-biz");
                t.setDaemon(true);
                return t;
            });

    public DanmakuServerHandler(RoomRegistry roomRegistry, HotDanmakuCache hotCache,
                                DanmuFlusher flusher, DanmakuSendService sendService,
                                MetricsCollector metrics) {
        this.roomRegistry = roomRegistry;
        this.hotCache = hotCache;
        this.flusher = flusher;
        this.sendService = sendService;
        this.metrics = metrics;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, TextWebSocketFrame frame) {
        JsonNode root = WsFrames.parse(frame.text());
        if (root == null || !root.has("type")) {
            ctx.writeAndFlush(new TextWebSocketFrame(WsFrames.error("协议格式错误")));
            return;
        }
        switch (root.path("type").asText()) {
            case "JOIN" -> handleJoin(ctx, root);
            case "DANMAKU" -> handleDanmaku(ctx, root);
            case "HEARTBEAT" -> ctx.writeAndFlush(new TextWebSocketFrame(WsFrames.heartbeat()));
            default -> ctx.writeAndFlush(new TextWebSocketFrame(WsFrames.error("未知消息类型")));
        }
    }

    private void handleJoin(ChannelHandlerContext ctx, JsonNode root) {
        long roomId = root.path("roomId").asLong(0);
        String userId = root.path("userId").asText("");
        String nickname = root.path("nickname").asText("观众");
        if (roomId <= 0 || userId.isBlank()) {
            ctx.writeAndFlush(new TextWebSocketFrame(WsFrames.error("JOIN 参数缺失")));
            return;
        }

        // 切换房间：先离开旧房间，防止连接挂在两个房间表里
        Long oldRoom = ChannelAttrs.roomId(ctx.channel());
        if (oldRoom != null && oldRoom != roomId) {
            roomRegistry.leave(oldRoom, ctx.channel());
        }

        ctx.channel().attr(ChannelAttrs.USER_ID).set(userId);
        ctx.channel().attr(ChannelAttrs.NICKNAME).set(nickname);
        ctx.channel().attr(ChannelAttrs.ROOM_ID).set(roomId);
        ctx.channel().attr(ChannelAttrs.UID_HASH).set(userId.hashCode());

        flusher.initChannel(ctx.channel());
        roomRegistry.join(roomId, ctx.channel());

        // 进房即拉最近热弹幕：100ms 内完成画面补全，不用查历史库
        List<DanmakuMsg> history = hotCache.recent(roomId, 20);
        long online = roomRegistry.online(roomId);
        long lastSeq = hotCache.lastSeq(roomId);
        ctx.writeAndFlush(new TextWebSocketFrame(
                WsFrames.welcome(roomId, userId, online, lastSeq, history)));
    }

    private void handleDanmaku(ChannelHandlerContext ctx, JsonNode root) {
        Long roomId = ChannelAttrs.roomId(ctx.channel());
        if (roomId == null) {
            ctx.writeAndFlush(new TextWebSocketFrame(WsFrames.error("请先进房（JOIN）")));
            return;
        }
        String userId = ChannelAttrs.userId(ctx.channel());
        String nickname = ctx.channel().attr(ChannelAttrs.NICKNAME).get();

        DanmakuMsg msg = new DanmakuMsg();
        msg.setRoomId(roomId);
        msg.setUserId(userId);
        msg.setNickname(nickname == null ? "观众" : nickname);
        msg.setContent(root.path("content").asText(""));
        msg.setClientMsgId(root.path("clientMsgId").asText(""));
        // 教学 Demo 信任客户端传的等级；生产必须由服务端依据用户权益校验
        msg.setLevel(Math.min(Math.max(root.path("level").asInt(0), 0), 2));

        // 业务线程池处理上行链路，EventLoop 立刻返回继续读其他连接
        bizPool.execute(() -> {
            DanmakuSendService.SendResult result = sendService.send(msg);
            if (ctx.channel().isActive()) {
                ctx.writeAndFlush(new TextWebSocketFrame(
                        WsFrames.ack(msg.getClientMsgId(), result.ok(), result.seq(), result.reason())));
            }
        });
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        Long roomId = ChannelAttrs.roomId(ctx.channel());
        if (roomId != null) {
            roomRegistry.leave(roomId, ctx.channel());
        }
    }

    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        if (evt instanceof IdleStateEvent) {
            // 读空闲 = 心跳断流，主动剔除僵尸连接（博客：心跳/空闲检测）
            log.debug("idle close: {}", ctx.channel().id());
            ctx.close();
            return;
        }
        super.userEventTriggered(ctx, evt);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.warn("channel error: {}", cause.getMessage());
        ctx.close();
    }

    @PreDestroy
    public void shutdown() {
        bizPool.shutdownNow();
    }
}
