/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.loadgen;

import com.rain.danmaku.config.DanmakuProperties;
import com.rain.danmaku.metrics.MetricsCollector;
import com.rain.danmaku.protocol.WsFrames;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 压测机器人 —— 教学演示的"流量模拟器"。
 *
 * 每个机器人都是一个真实的 WebSocket 客户端（JDK 内置 HttpClient，无额外依赖），
 * 完整走一遍"连接 -> 进房 -> 发弹幕 -> 收批量帧"的链路：
 *   - 制造可控流量，直观观察聚合、采样、背压、限流各项机制的指标变化；
 *   - 收到弹幕后用 当前时间 - 消息服务端时间戳 统计端到端延迟（同 JVM 时钟一致）。
 *
 * 对应博客"落地建议第一条：先压测再上线"。
 */
@Component
public class RobotLoadGenerator {

    private static final Logger log = LoggerFactory.getLogger(RobotLoadGenerator.class);

    /** 机器人弹幕内容池（中性演示文案） */
    private static final List<String> CONTENT_POOL = List.of(
            "666", "来了来了", "主播加油", "哈哈哈", "前排围观", "打卡",
            "好精彩", "冲鸭", "学到了", "支持一下", "这波操作可以", "路过围观",
            "弹幕系统真快", "聚合下发牛", "666666");

    private final DanmakuProperties props;
    private final MetricsCollector metrics;
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4, r -> {
        Thread t = new Thread(r, "robot-scheduler");
        t.setDaemon(true);
        return t;
    });

    private final List<Robot> robots = new CopyOnWriteArrayList<>();
    private final AtomicLong totalSent = new AtomicLong();
    private final AtomicLong totalReceived = new AtomicLong();
    private volatile boolean running = false;
    private volatile long currentRoomId = 0;

    public RobotLoadGenerator(DanmakuProperties props, MetricsCollector metrics) {
        this.props = props;
        this.metrics = metrics;
    }

    public synchronized void start(int count, long roomId, long intervalMs) {
        stop();
        int n = Math.min(Math.max(count, 1), props.getLoadGen().getMaxRobots());
        long interval = Math.max(intervalMs, 50);
        currentRoomId = roomId;
        running = true;

        String wsUrl = "ws://localhost:" + props.getGateway().getPort() + props.getGateway().getPath();
        for (int i = 0; i < n; i++) {
            Robot robot = new Robot("robot-" + (i + 1), roomId, wsUrl, interval);
            robots.add(robot);
            robot.connect();
        }
        log.info("[loadgen] started {} robots -> room {} interval {}ms", n, roomId, interval);
    }

    public synchronized void stop() {
        running = false;
        for (Robot robot : robots) {
            robot.close();
        }
        robots.clear();
    }

    public Map<String, Object> status() {
        return Map.of(
                "running", running,
                "robots", robots.size(),
                "roomId", currentRoomId,
                "totalSent", totalSent.get(),
                "totalReceived", totalReceived.get());
    }

    /** 单个机器人：一条真实 WebSocket 连接 + 一个定时发送任务 */
    private class Robot implements WebSocket.Listener {

        private final String userId;
        private final long roomId;
        private final String wsUrl;
        private final long intervalMs;
        private final StringBuilder textBuffer = new StringBuilder();
        private volatile WebSocket webSocket;
        private volatile ScheduledFuture<?> sendTask;
        private volatile boolean joined = false;

        Robot(String name, long roomId, String wsUrl, long intervalMs) {
            this.userId = name;
            this.roomId = roomId;
            this.wsUrl = wsUrl;
            this.intervalMs = intervalMs;
        }

        void connect() {
            httpClient.newWebSocketBuilder()
                    .buildAsync(URI.create(wsUrl), this)
                    .whenComplete((ws, err) -> {
                        if (err != null) {
                            log.debug("[loadgen] {} connect failed: {}", userId, err.getMessage());
                            return;
                        }
                        this.webSocket = ws;
                        // 进房
                        String join = "{\"type\":\"JOIN\",\"roomId\":" + roomId
                                + ",\"userId\":\"" + userId + "\",\"nickname\":\"机器人" + userId + "\"}";
                        ws.sendText(join, true);
                        // 定时发弹幕：加随机抖动，模拟真实用户的非均匀流量
                        long jitter = ThreadLocalRandom.current().nextLong(intervalMs);
                        sendTask = scheduler.scheduleAtFixedRate(this::sendOne,
                                500 + jitter, intervalMs, TimeUnit.MILLISECONDS);
                    });
        }

        private void sendOne() {
            WebSocket ws = this.webSocket;
            if (!running || ws == null || !joined) {
                return;
            }
            String content = CONTENT_POOL.get(ThreadLocalRandom.current().nextInt(CONTENT_POOL.size()));
            String msg = "{\"type\":\"DANMAKU\",\"roomId\":" + roomId
                    + ",\"clientMsgId\":\"" + UUID.randomUUID() + "\""
                    + ",\"content\":\"" + content + "\",\"level\":0}";
            ws.sendText(msg, true);
            totalSent.incrementAndGet();
        }

        // ---- WebSocket.Listener：BATCH 帧到达时统计端到端延迟 ----

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            textBuffer.append(data);
            if (last) {
                handleFrame(textBuffer.toString());
                textBuffer.setLength(0);
            }
            ws.request(1);
            return null;
        }

        private void handleFrame(String json) {
            JsonNode root = WsFrames.parse(json);
            if (root == null) {
                return;
            }
            String type = root.path("type").asText();
            switch (type) {
                case "WELCOME" -> joined = true;
                case "BATCH" -> {
                    long now = System.currentTimeMillis();
                    for (JsonNode item : root.path("items")) {
                        long latency = now - item.path("ts").asLong(now);
                        metrics.recordLatency(latency);
                        totalReceived.incrementAndGet();
                    }
                }
                default -> {
                    // HEARTBEAT / ONLINE / ACK 忽略
                }
            }
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
            joined = false;
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            joined = false;
        }

        void close() {
            if (sendTask != null) {
                sendTask.cancel(false);
            }
            WebSocket ws = this.webSocket;
            if (ws != null) {
                try {
                    ws.abort();
                } catch (Exception ignored) {
                    // 关闭时的异常无需处理
                }
            }
        }
    }
}
