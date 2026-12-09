/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.idempotent;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 幂等校验 —— 博客 7.2"去重的最后防线"。
 *
 * 客户端弱网重发、MQ 重复消费都会产生重复消息：
 * 上行时带 clientMsgId，服务端用短时效（5 秒）标记去重，重复消息直接返回成功不再入队。
 *
 * 生产实现：Redis SETNX + PEXPIRE 5s；这里用 ConcurrentHashMap + 定时清理表达同样语义。
 */
@Component
public class IdempotencyService {

    private static final long TTL_MS = 5_000;

    /** clientMsgId -> 过期时间戳 */
    private final ConcurrentHashMap<String, Long> seen = new ConcurrentHashMap<>();

    /**
     * @return true 首次出现，放行；false 重复消息，应直接丢弃
     */
    public boolean tryMark(String clientMsgId) {
        if (clientMsgId == null || clientMsgId.isEmpty()) {
            return true;    // 兼容不带 ID 的旧客户端
        }
        long expireAt = System.currentTimeMillis() + TTL_MS;
        return seen.putIfAbsent(clientMsgId, expireAt) == null;
    }

    @Scheduled(fixedDelay = 1_000)
    public void cleanup() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Long>> it = seen.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue() < now) {
                it.remove();
            }
        }
    }
}
