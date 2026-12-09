/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.dispatch;

import com.rain.danmaku.model.DanmakuMsg;

/**
 * 热度采样 —— 博客 8.2"百万房间的救命稻草"。
 *
 * 热门房间不可能给每个人全量下发，带宽不允许。
 * 关键是稳定分桶：同一个用户始终看同一个桶的弹幕，画面不会忽闪忽现。
 */
public final class Sampler {

    private Sampler() {
    }

    /**
     * 稳定分桶：按 seq 分桶，用户只收到属于自己桶的弹幕。
     * P0/P1 消息（礼物、系统公告、贵族弹幕）永不采样。
     */
    public static boolean shouldDeliver(DanmakuMsg d, int uidHash, int sampleRate) {
        if (d.getLevel() >= 1) {
            return true;    // 礼物/公告/贵族：永不丢弃
        }
        if (sampleRate <= 1) {
            return true;    // 小房间全量，聊天氛围最重要
        }
        return (d.getSeq() % sampleRate) == ((uidHash & 0x7FFF_FFFF) % sampleRate);
    }

    /** 房间热度 -> 采样率（博客原表） */
    public static int sampleRate(long viewers) {
        if (viewers < 1_000) {
            return 1;       // 小房间：全量
        }
        if (viewers < 10_000) {
            return 2;
        }
        if (viewers < 100_000) {
            return 5;
        }
        return 20;          // 百万房间：1/20，反正用户也看不过来
    }
}
