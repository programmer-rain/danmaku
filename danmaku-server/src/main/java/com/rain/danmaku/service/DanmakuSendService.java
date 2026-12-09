/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.service;

import com.rain.danmaku.aggregator.DanmakuAggregator;
import com.rain.danmaku.filter.SensitiveWordFilter;
import com.rain.danmaku.idempotent.IdempotencyService;
import com.rain.danmaku.metrics.MetricsCollector;
import com.rain.danmaku.model.DanmakuMsg;
import com.rain.danmaku.ratelimit.RateLimiterService;
import com.rain.danmaku.seq.SegmentSeqGenerator;
import org.springframework.stereotype.Service;

/**
 * 上行核心链路 —— 博客第四章"频控 -> 过滤 -> 保序投递"。
 *
 * 顺序与博客 DanmakuSendService 一致：
 *   ① 幂等校验 clientMsgId（防弱网重发 / MQ 重复消费）
 *   ② 频控校验：用户 + 房间双维度，防恶意刷屏
 *   ③ DFA 敏感词实时过滤（微秒级）
 *   ④ 发房间维度单调 seq
 *   ⑤ 写入本地聚合器（环形缓冲削峰）-> 批量进 MQ
 *
 * 校验通过后立即返回，不等下发结果；前端配合本地回显，体验无损。
 */
@Service
public class DanmakuSendService {

    /** 弹幕最大长度，防超长攻击 */
    private static final int MAX_CONTENT_LENGTH = 50;

    private final IdempotencyService idempotency;
    private final RateLimiterService rateLimiter;
    private final SensitiveWordFilter sensitiveWordFilter;
    private final SegmentSeqGenerator seqGenerator;
    private final DanmakuAggregator aggregator;
    private final MetricsCollector metrics;

    public DanmakuSendService(IdempotencyService idempotency,
                              RateLimiterService rateLimiter,
                              SensitiveWordFilter sensitiveWordFilter,
                              SegmentSeqGenerator seqGenerator,
                              DanmakuAggregator aggregator,
                              MetricsCollector metrics) {
        this.idempotency = idempotency;
        this.rateLimiter = rateLimiter;
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.seqGenerator = seqGenerator;
        this.aggregator = aggregator;
        this.metrics = metrics;
    }

    public record SendResult(boolean ok, long seq, boolean duplicated, String reason) {
        static SendResult ok(long seq) { return new SendResult(true, seq, false, ""); }
        static SendResult dup() { return new SendResult(true, 0, true, "重复消息已忽略"); }
        static SendResult fail(String reason) { return new SendResult(false, 0, false, reason); }
    }

    public SendResult send(DanmakuMsg msg) {
        // 0. 基础校验
        if (msg.getContent() == null || msg.getContent().isBlank()
                || msg.getContent().length() > MAX_CONTENT_LENGTH) {
            return SendResult.fail("弹幕内容为空或超长");
        }
        msg.setContent(msg.getContent().trim());

        // 1. 幂等校验：重复消息直接返回成功，不再入队（客户端无感知）
        if (!idempotency.tryMark(msg.getClientMsgId())) {
            metrics.droppedIdempotent.incrementAndGet();
            return SendResult.dup();
        }

        // 2. 频控：用户 + 房间双维度。P0 消息（礼物/系统公告）豁免频控，保证必达
        if (!msg.isReliable() && !rateLimiter.tryAcquire(msg.getUserId(), msg.getRoomId())) {
            return SendResult.fail("发送太频繁，请稍后再试");
        }

        // 3. DFA 敏感词过滤（系统公告由运营发出，跳过词库检查）
        if (msg.getLevel() < 3 && sensitiveWordFilter.containsSensitiveWord(msg.getContent())) {
            metrics.droppedFilter.incrementAndGet();
            return SendResult.fail("内容包含违规词汇");
        }

        // 4. 房间维度单调 seq：客户端按 seq 渲染 + 断线补漏 + 去重
        msg.setSeq(seqGenerator.next(msg.getRoomId()));
        msg.setTs(System.currentTimeMillis());

        // 5. 写入本地聚合器（满了会丢 —— 第一级削峰背压）
        if (!aggregator.offer(msg)) {
            return SendResult.fail("系统繁忙，请稍后再试");
        }
        metrics.recordReceived(1);
        return SendResult.ok(msg.getSeq());
    }
}
