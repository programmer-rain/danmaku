/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.web;

import com.rain.danmaku.cache.HotDanmakuCache;
import com.rain.danmaku.config.DanmakuProperties;
import com.rain.danmaku.dispatch.Sampler;
import com.rain.danmaku.loadgen.RobotLoadGenerator;
import com.rain.danmaku.metrics.MetricsCollector;
import com.rain.danmaku.model.DanmakuMsg;
import com.rain.danmaku.mq.InMemoryMq;
import com.rain.danmaku.room.RoomRegistry;
import com.rain.danmaku.service.DanmakuSendService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST 管理/拉取接口（对应博客中的拉取补偿通道）。
 *
 * 推拉结合：小房间纯推；超大房间"推 offset 信号 + 客户端拉消息体"，
 * /api/danmaku/pull 就是那个"拉"接口 —— 直接打在热缓存上，
 * 服务端不维护任何客户端进度，天然无状态、可水平扩展。
 */
@RestController
@RequestMapping("/api")
public class DanmakuController {

    private final DanmakuProperties props;
    private final RoomRegistry roomRegistry;
    private final HotDanmakuCache hotCache;
    private final MetricsCollector metrics;
    private final InMemoryMq mq;
    private final RobotLoadGenerator loadGenerator;
    private final DanmakuSendService sendService;

    public DanmakuController(DanmakuProperties props, RoomRegistry roomRegistry,
                             HotDanmakuCache hotCache, MetricsCollector metrics,
                             InMemoryMq mq, RobotLoadGenerator loadGenerator,
                             DanmakuSendService sendService) {
        this.props = props;
        this.roomRegistry = roomRegistry;
        this.hotCache = hotCache;
        this.metrics = metrics;
        this.mq = mq;
        this.loadGenerator = loadGenerator;
        this.sendService = sendService;
    }

    /** 直播间列表：名称 + 实时在线 + 累计 UV + 当前采样率 */
    @GetMapping("/rooms")
    public List<Map<String, Object>> rooms() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (DanmakuProperties.Room room : props.getRooms()) {
            long online = roomRegistry.online(room.getRoomId());
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("roomId", room.getRoomId());
            map.put("name", room.getName());
            map.put("online", online);
            map.put("uv", roomRegistry.uv(room.getRoomId()));
            map.put("sampleRate", Sampler.sampleRate(online));
            list.add(map);
        }
        return list;
    }

    /**
     * 增量拉取（博客 6.5）：断线补漏 / 超大房间拉消息体。
     * 服务端无状态，客户端自己记 sinceSeq。
     */
    @GetMapping("/danmaku/pull")
    public List<DanmakuMsg> pull(@RequestParam long roomId,
                                 @RequestParam(defaultValue = "0") long sinceSeq,
                                 @RequestParam(defaultValue = "200") int limit) {
        return hotCache.pull(roomId, sinceSeq, Math.min(limit, 200));
    }

    /** 全链路指标大盘：连接数、QPS、MQ 堆积、各级丢弃、端到端延迟 */
    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return metrics.snapshot(roomRegistry.onlineSnapshot(), mq.backlog(),
                roomRegistry.totalConnections());
    }

    // ---- 压测机器人控制 ----

    @PostMapping("/loadgen/start")
    public Map<String, Object> startLoad(@RequestBody Map<String, Object> body) {
        int robots = body.get("robots") instanceof Number n ? n.intValue() : 100;
        long roomId = body.get("roomId") instanceof Number n ? n.longValue() : 1001;
        long intervalMs = body.get("intervalMs") instanceof Number n
                ? n.longValue() : props.getLoadGen().getDefaultIntervalMs();
        loadGenerator.start(robots, roomId, intervalMs);
        return loadGenerator.status();
    }

    @PostMapping("/loadgen/stop")
    public Map<String, Object> stopLoad() {
        loadGenerator.stop();
        return loadGenerator.status();
    }

    @GetMapping("/loadgen/status")
    public Map<String, Object> loadStatus() {
        return loadGenerator.status();
    }

    // ---- P0 消息注入：演示"礼物一条不能丢"的分级可靠 ----

    @PostMapping("/message/gift")
    public Map<String, Object> sendGift(@RequestBody Map<String, Object> body) {
        DanmakuMsg msg = new DanmakuMsg();
        msg.setRoomId(toLong(body.get("roomId"), 1001));
        msg.setUserId("gift-" + UUID.randomUUID().toString().substring(0, 8));
        msg.setNickname(str(body.get("nickname"), "土豪观众"));
        msg.setContent("送出了 " + str(body.get("giftName"), "火箭") + " x1");
        msg.setLevel(2);  // P0 礼物：豁免频控、背压时强制入队
        msg.setClientMsgId(UUID.randomUUID().toString());
        DanmakuSendService.SendResult r = sendService.send(msg);
        return Map.of("ok", r.ok(), "seq", r.seq(), "reason", r.reason());
    }

    @PostMapping("/message/system")
    public Map<String, Object> sendSystem(@RequestBody Map<String, Object> body) {
        DanmakuMsg msg = new DanmakuMsg();
        msg.setRoomId(toLong(body.get("roomId"), 1001));
        msg.setUserId("system");
        msg.setNickname("系统公告");
        msg.setContent(str(body.get("content"), "欢迎来到直播间"));
        msg.setLevel(3);  // P0 系统公告：最高优先级，永不丢弃
        msg.setClientMsgId(UUID.randomUUID().toString());
        DanmakuSendService.SendResult r = sendService.send(msg);
        return Map.of("ok", r.ok(), "seq", r.seq(), "reason", r.reason());
    }

    private static String str(Object v, String def) {
        return v == null ? def : String.valueOf(v);
    }

    private static long toLong(Object v, long def) {
        return v instanceof Number n ? n.longValue() : def;
    }
}
