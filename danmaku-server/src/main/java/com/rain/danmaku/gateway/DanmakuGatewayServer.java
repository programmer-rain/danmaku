/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.gateway;

import com.rain.danmaku.config.DanmakuProperties;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.handler.timeout.IdleStateHandler;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Netty WebSocket 网关 —— 博客第三章"接入层"。
 *
 * 为什么是 Netty 而不是 Spring WebSocket（博客对比表）：
 *   单机连接数 10 万+、编解码器完全可控、堆外池化内存可调、原生空闲检测。
 *
 * 启动配置几个关键参数（博客原话"调对了才能扛量"）：
 *   - boss 只负责 accept，worker 负责读写，主从 Reactor 互不阻塞；
 *   - SO_BACKLOG 2048：洪峰连接排队；
 *   - TCP_NODELAY：关闭 Nagle，低延迟；
 *   - 池化堆外内存：减少 GC、避免内核态/用户态拷贝。
 *
 * 生产还需系统级调优：ulimit -n 百万级、tcp_mem 调优、Linux 换 Epoll + ET。
 */
@Component
public class DanmakuGatewayServer {

    private static final Logger log = LoggerFactory.getLogger(DanmakuGatewayServer.class);

    private final DanmakuProperties props;
    private final DanmakuServerHandler serverHandler;

    private EventLoopGroup boss;
    private EventLoopGroup worker;
    private Channel serverChannel;

    public DanmakuGatewayServer(DanmakuProperties props, DanmakuServerHandler serverHandler) {
        this.props = props;
        this.serverHandler = serverHandler;
    }

    @PostConstruct
    public void start() throws InterruptedException {
        int port = props.getGateway().getPort();
        // boss 只负责 accept，worker 负责读写
        boss = new NioEventLoopGroup(1);
        worker = new NioEventLoopGroup(Runtime.getRuntime().availableProcessors() * 2);

        ServerBootstrap b = new ServerBootstrap()
                .group(boss, worker)
                // Linux 生产环境换 EpollServerSocketChannel 性能更好
                .channel(NioServerSocketChannel.class)
                .option(ChannelOption.SO_BACKLOG, 2048)
                .childOption(ChannelOption.TCP_NODELAY, true)     // 关闭 Nagle，低延迟
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childOption(ChannelOption.SO_RCVBUF, 32 * 1024)
                .childOption(ChannelOption.SO_SNDBUF, 32 * 1024)
                // 堆外池化内存：减少 GC、转发时避免内核态/用户态拷贝
                .childOption(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ChannelPipeline p = ch.pipeline();
                        p.addLast(new HttpServerCodec());
                        p.addLast(new HttpObjectAggregator(64 * 1024));
                        p.addLast(new WebSocketServerProtocolHandler(props.getGateway().getPath(),
                                null, true, 64 * 1024));
                        // 读空闲检测：客户端 10s 一次心跳，超时判定僵尸连接自动剔除
                        p.addLast(new IdleStateHandler(props.getGateway().getReaderIdleSeconds(),
                                0, 0, TimeUnit.SECONDS));
                        p.addLast(serverHandler);
                    }
                });

        serverChannel = b.bind(port).sync().channel();
        log.info("Netty 弹幕网关已启动: ws://localhost:{}{}", port, props.getGateway().getPath());
    }

    @PreDestroy
    public void stop() {
        if (serverChannel != null) {
            serverChannel.close();
        }
        if (boss != null) {
            boss.shutdownGracefully();
        }
        if (worker != null) {
            worker.shutdownGracefully();
        }
        serverHandler.shutdown();
    }
}
