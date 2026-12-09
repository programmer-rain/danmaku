/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 弹幕系统可调参数，全部集中在 application.yml 的 danmaku.* 前缀下。
 * 教学演示时可以直接改参数观察行为变化（如聚合窗口、采样率、限流阈值）。
 */
@ConfigurationProperties(prefix = "danmaku")
public class DanmakuProperties {

    /** Netty WebSocket 网关配置（接入层） */
    private final Gateway gateway = new Gateway();

    /** 预置直播间列表 */
    private final List<Room> rooms = new ArrayList<>();

    /** 上行本地聚合器（环形缓冲）参数 */
    private final Aggregator aggregator = new Aggregator();

    /** 下行聚合下发参数 */
    private final Downstream downstream = new Downstream();

    /** 限流参数 */
    private final RateLimit rateLimit = new RateLimit();

    /** 压测机器人默认参数 */
    private final LoadGen loadGen = new LoadGen();

    public Gateway getGateway() { return gateway; }
    public List<Room> getRooms() { return rooms; }
    public Aggregator getAggregator() { return aggregator; }
    public Downstream getDownstream() { return downstream; }
    public RateLimit getRateLimit() { return rateLimit; }
    public LoadGen getLoadGen() { return loadGen; }

    public static class Gateway {
        /** WebSocket 监听端口 */
        private int port = 8899;
        /** WebSocket 握手路径 */
        private String path = "/danmaku";
        /** 读空闲秒数：超过则判定为僵尸连接并关闭（客户端 10s 一次心跳） */
        private int readerIdleSeconds = 30;

        public int getPort() { return port; }
        public void setPort(int port) { this.port = port; }
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
        public int getReaderIdleSeconds() { return readerIdleSeconds; }
        public void setReaderIdleSeconds(int readerIdleSeconds) { this.readerIdleSeconds = readerIdleSeconds; }
    }

    public static class Room {
        private long roomId;
        private String name;

        public long getRoomId() { return roomId; }
        public void setRoomId(long roomId) { this.roomId = roomId; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
    }

    public static class Aggregator {
        /** 环形缓冲容量，必须为 2 的幂（位运算取模） */
        private int ringSize = 8192;
        /** 批量 flush 间隔（毫秒）：把单条写 MQ 聚合成批量写 */
        private long flushIntervalMs = 10;

        public int getRingSize() { return ringSize; }
        public void setRingSize(int ringSize) { this.ringSize = ringSize; }
        public long getFlushIntervalMs() { return flushIntervalMs; }
        public void setFlushIntervalMs(long flushIntervalMs) { this.flushIntervalMs = flushIntervalMs; }
    }

    public static class Downstream {
        /** 下行聚合窗口（毫秒）：窗口内弹幕合并成 1 次 write */
        private long flushWindowMs = 30;
        /** 单连接单窗口最多下发条数 */
        private int maxBatchPerFlush = 64;
        /** 每连接下行缓冲队列容量，满了触发背压丢弃 */
        private int channelQueueCapacity = 256;
        /** 单房间单窗口加权采样上限，超过则按权重抽样 */
        private int maxPerRoomWindow = 200;

        public long getFlushWindowMs() { return flushWindowMs; }
        public void setFlushWindowMs(long flushWindowMs) { this.flushWindowMs = flushWindowMs; }
        public int getMaxBatchPerFlush() { return maxBatchPerFlush; }
        public void setMaxBatchPerFlush(int maxBatchPerFlush) { this.maxBatchPerFlush = maxBatchPerFlush; }
        public int getChannelQueueCapacity() { return channelQueueCapacity; }
        public void setChannelQueueCapacity(int channelQueueCapacity) { this.channelQueueCapacity = channelQueueCapacity; }
        public int getMaxPerRoomWindow() { return maxPerRoomWindow; }
        public void setMaxPerRoomWindow(int maxPerRoomWindow) { this.maxPerRoomWindow = maxPerRoomWindow; }
    }

    public static class RateLimit {
        /** 用户级：滑动窗口内最多发送条数（博客口径 5 条/10 秒） */
        private int userMaxPerWindow = 5;
        /** 用户级滑动窗口长度（毫秒） */
        private long userWindowMs = 10_000;
        /** 房间级令牌桶：每秒补充令牌数 */
        private double roomTokensPerSecond = 2000;
        /** 房间级令牌桶容量（允许突发） */
        private long roomBucketCapacity = 4000;

        public int getUserMaxPerWindow() { return userMaxPerWindow; }
        public void setUserMaxPerWindow(int userMaxPerWindow) { this.userMaxPerWindow = userMaxPerWindow; }
        public long getUserWindowMs() { return userWindowMs; }
        public void setUserWindowMs(long userWindowMs) { this.userWindowMs = userWindowMs; }
        public double getRoomTokensPerSecond() { return roomTokensPerSecond; }
        public void setRoomTokensPerSecond(double roomTokensPerSecond) { this.roomTokensPerSecond = roomTokensPerSecond; }
        public long getRoomBucketCapacity() { return roomBucketCapacity; }
        public void setRoomBucketCapacity(long roomBucketCapacity) { this.roomBucketCapacity = roomBucketCapacity; }
    }

    public static class LoadGen {
        /** 每个机器人发送间隔（毫秒） */
        private long defaultIntervalMs = 500;
        /** 机器人最大数量保护 */
        private int maxRobots = 2000;

        public long getDefaultIntervalMs() { return defaultIntervalMs; }
        public void setDefaultIntervalMs(long defaultIntervalMs) { this.defaultIntervalMs = defaultIntervalMs; }
        public int getMaxRobots() { return maxRobots; }
        public void setMaxRobots(int maxRobots) { this.maxRobots = maxRobots; }
    }
}
