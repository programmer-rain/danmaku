/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.util;

/**
 * HyperLogLog 基数统计 —— 博客中的"冷知识"：
 * 直播间"10 万+ 人在看"如果用 Set 存 userId，100 万人要几十 MB；
 * HyperLogLog 百万级 UV 只占 12KB，误差 < 1%。
 *
 * 原理：观察哈希值二进制前导零的最大长度来估计集合基数。
 * 2^14 = 16384 个桶，标准误差约 1.04 / sqrt(16384) ≈ 0.81%。
 *
 * 这是"用精度换内存"的经典案例。
 */
public class HyperLogLog {

    private static final int P = 14;
    private static final int M = 1 << P;

    private final byte[] registers = new byte[M];

    public synchronized void add(String value) {
        long h = mix(fnv1a64(value));
        // 前 P 位选桶，剩余位数求前导零长度
        int idx = (int) (h >>> (64 - P));
        long rest = h << P;
        int rho = rest == 0 ? (64 - P + 1) : Long.numberOfLeadingZeros(rest) + 1;
        if (rho > registers[idx]) {
            registers[idx] = (byte) rho;
        }
    }

    public synchronized long estimate() {
        double alpha = 0.7213 / (1 + 1.079 / M);
        double sum = 0;
        int zeros = 0;
        for (byte r : registers) {
            sum += Math.pow(2, -r);
            if (r == 0) {
                zeros++;
            }
        }
        double e = alpha * M * M / sum;
        // 小范围修正（线性计数）
        if (e <= 2.5 * M && zeros > 0) {
            e = M * Math.log((double) M / zeros);
        }
        return Math.round(e);
    }

    /** FNV-1a 64 位哈希 */
    private static long fnv1a64(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        return h;
    }

    /** Murmur3 的 fmix64 终混，让高位低位都充分混合 */
    private static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        return h;
    }
}
