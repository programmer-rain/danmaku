/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.gateway;

import io.netty.channel.Channel;
import io.netty.util.AttributeKey;

/**
 * Channel 上挂载的会话属性：进房时写入，扇出/离线时读取。
 */
public final class ChannelAttrs {

    public static final AttributeKey<String> USER_ID = AttributeKey.valueOf("user.id");
    public static final AttributeKey<String> NICKNAME = AttributeKey.valueOf("user.nickname");
    public static final AttributeKey<Long> ROOM_ID = AttributeKey.valueOf("room.id");
    /** userId 的稳定哈希，用于采样稳定分桶 */
    public static final AttributeKey<Integer> UID_HASH = AttributeKey.valueOf("user.hash");

    private ChannelAttrs() {
    }

    public static String userId(Channel ch) {
        String v = ch.attr(USER_ID).get();
        return v == null ? "" : v;
    }

    public static int uidHash(Channel ch) {
        Integer v = ch.attr(UID_HASH).get();
        return v == null ? 0 : v;
    }

    public static Long roomId(Channel ch) {
        return ch.attr(ROOM_ID).get();
    }
}
