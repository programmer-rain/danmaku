/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.dispatch;

import com.rain.danmaku.model.DanmakuMsg;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 100ms 窗口加权采样 —— 博客 8.3"既控量，又保付费体验"。
 *
 * 峰值场景下单房间每秒上万条弹幕，屏幕根本展示不完：
 *   - 高等级弹幕（礼物/公告）100% 保底，不伤付费体验；
 *   - 普通弹幕按权重随机抽样，严格控制输出数量；
 *   - 配合批量窗口，降低 CPU 计算频次。
 */
public final class WeightedSampler {

    private static final Map<Integer, Integer> LEVEL_WEIGHT = Map.of(
            0, 1,       // 普通用户
            1, 5,       // 贵族用户
            2, 20,      // 礼物弹幕
            3, 100      // 系统公告
    );

    private static final Random RANDOM = new Random();

    private WeightedSampler() {
    }

    public static List<DanmakuMsg> sample(List<DanmakuMsg> list, int maxCount) {
        if (list.size() <= maxCount) {
            return list;
        }
        List<DanmakuMsg> result = new ArrayList<>(maxCount);
        List<DanmakuMsg> normalPool = new ArrayList<>();
        for (DanmakuMsg d : list) {
            if (d.getLevel() >= 2) {
                result.add(d);      // 高优先级 100% 保留
            } else {
                normalPool.add(d);
            }
        }

        int remainSlot = maxCount - result.size();
        int totalWeight = 0;
        for (DanmakuMsg d : normalPool) {
            totalWeight += LEVEL_WEIGHT.getOrDefault(d.getLevel(), 1);
        }
        // 加权随机抽取：权重越高被抽中概率越大
        for (int i = 0; i < remainSlot && !normalPool.isEmpty(); i++) {
            int rand = RANDOM.nextInt(totalWeight);
            int acc = 0;
            Iterator<DanmakuMsg> it = normalPool.iterator();
            while (it.hasNext()) {
                DanmakuMsg d = it.next();
                int w = LEVEL_WEIGHT.getOrDefault(d.getLevel(), 1);
                acc += w;
                if (acc > rand) {
                    result.add(d);
                    totalWeight -= w;
                    it.remove();
                    break;
                }
            }
        }
        return result;
    }
}
