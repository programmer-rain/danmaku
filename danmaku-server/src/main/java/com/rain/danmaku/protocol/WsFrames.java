/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.protocol;

import com.rain.danmaku.model.DanmakuMsg;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;

/**
 * WebSocket 协议编解码（教学 Demo 采用 JSON 文本帧，便于抓包观察）。
 *
 * 生产环境建议换 Protobuf / 自定义二进制协议：
 * 博客中提到"Protobuf 编码比 JSON 体积压缩 60% 以上"。
 *
 * 上行（客户端 -> 服务端）：JOIN / DANMAKU / HEARTBEAT
 * 下行（服务端 -> 客户端）：WELCOME / ACK / BATCH / ONLINE / HEARTBEAT / ERROR
 */
public final class WsFrames {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private WsFrames() {
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }

    /** 解析上行帧，失败返回 null */
    public static JsonNode parse(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            return null;
        }
    }

    /** 进房成功：带上当前在线数 + 最近热弹幕（新用户 100ms 内完成画面补全） */
    public static String welcome(long roomId, String userId, long onlineCount,
                                 long lastSeq, List<DanmakuMsg> history) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("type", "WELCOME");
        root.put("roomId", roomId);
        root.put("userId", userId);
        root.put("onlineCount", onlineCount);
        root.put("lastSeq", lastSeq);
        ArrayNode arr = root.putArray("history");
        for (DanmakuMsg m : history) {
            arr.add(MAPPER.valueToTree(m));
        }
        return write(root);
    }

    /** 发送回执：校验通过立即 ACK，不等下发结果（博客第 ⑤ 步） */
    public static String ack(String clientMsgId, boolean ok, long seq, String reason) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("type", "ACK");
        root.put("clientMsgId", clientMsgId);
        root.put("ok", ok);
        root.put("seq", seq);
        root.put("reason", reason == null ? "" : reason);
        return write(root);
    }

    /** 批量弹幕帧：一个时间窗内的 N 条弹幕合并成 1 个包 */
    public static String batch(long roomId, List<DanmakuMsg> items) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("type", "BATCH");
        root.put("roomId", roomId);
        ArrayNode arr = root.putArray("items");
        for (DanmakuMsg m : items) {
            arr.add(MAPPER.valueToTree(m));
        }
        return write(root);
    }

    /** 在线人数广播 */
    public static String online(long roomId, long count) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("type", "ONLINE");
        root.put("roomId", roomId);
        root.put("count", count);
        return write(root);
    }

    public static String heartbeat() {
        return "{\"type\":\"HEARTBEAT\"}";
    }

    public static String error(String message) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("type", "ERROR");
        root.put("message", message);
        return write(root);
    }

    private static String write(ObjectNode node) {
        try {
            return MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            return "{\"type\":\"ERROR\",\"message\":\"encode failed\"}";
        }
    }
}
