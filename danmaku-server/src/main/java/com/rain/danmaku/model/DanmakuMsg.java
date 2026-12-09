/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * 弹幕消息 —— 全链路流转的核心对象。
 *
 * 对应博客中的分级可靠设计：
 * <pre>
 * level 0  普通用户弹幕   P2  可采样、可丢弃（尽力而为）
 * level 1  贵族/等级用户  P1  高权重保留
 * level 2  礼物弹幕       P0  永不丢弃，走可靠通道
 * level 3  系统公告       P0  永不丢弃，走可靠通道
 * </pre>
 */
public class DanmakuMsg {

    /** 房间维度单调递增序列号：客户端按 seq 排序渲染 + 断线补漏 + 去重（一石三鸟） */
    private long seq;
    private long roomId;
    private String userId;
    private String nickname;
    private String content;
    /** 消息等级，见上方分级表 */
    private int level;
    /** 客户端消息 ID：服务端幂等校验 + 客户端本地回显去重 */
    private String clientMsgId;
    /** 服务端接收时间戳（毫秒），可用于统计端到端延迟 */
    private long ts;

    public DanmakuMsg() {
    }

    public static DanmakuMsg normal(long roomId, String userId, String nickname,
                                    String content, String clientMsgId) {
        DanmakuMsg m = new DanmakuMsg();
        m.roomId = roomId;
        m.userId = userId;
        m.nickname = nickname;
        m.content = content;
        m.level = 0;
        m.clientMsgId = clientMsgId;
        return m;
    }

    @JsonIgnore
    public boolean isReliable() {
        // P0 消息（礼物 / 系统公告）：采样、背压丢弃时都必须豁免
        return level >= 2;
    }

    // ---- getter / setter（Jackson 序列化需要） ----

    public long getSeq() { return seq; }
    public void setSeq(long seq) { this.seq = seq; }
    public long getRoomId() { return roomId; }
    public void setRoomId(long roomId) { this.roomId = roomId; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public int getLevel() { return level; }
    public void setLevel(int level) { this.level = level; }
    public String getClientMsgId() { return clientMsgId; }
    public void setClientMsgId(String clientMsgId) { this.clientMsgId = clientMsgId; }
    public long getTs() { return ts; }
    public void setTs(long ts) { this.ts = ts; }
}
