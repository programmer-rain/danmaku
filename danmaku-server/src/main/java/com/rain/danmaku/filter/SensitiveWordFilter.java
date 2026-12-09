/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku.filter;

import jakarta.annotation.PostConstruct;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 敏感词过滤 —— AC 自动机（Trie + fail 失败指针），对应博客第五章。
 *
 * 为什么不用正则？
 *   正则每来一条弹幕都要把所有敏感词全匹配一遍，1000 个词就是 1000 次匹配；
 *   AC 自动机把所有词构建成一棵前缀树，一次扫描完成，时间复杂度 O(n)，
 *   只和文本长度有关，跟敏感词数量无关，实测比正则快 100 倍以上。
 *
 * 工程细节（博客提到）：
 *   1. 词库全量加载到本地内存，单条匹配 < 1ms；
 *   2. reload() 整树热替换（volatile 引用交换），更新词库无需重启；
 *   3. 流量峰值时可只挂高危词库，普通词库降级为异步审核。
 *
 * 注意：以下词库仅为教学演示占位内容，生产环境请接入真实审核词库与模型。
 */
@Component
public class SensitiveWordFilter {

    private static class TrieNode {
        final Map<Character, TrieNode> next = new HashMap<>();
        /** fail 指针：失配时跳转到最长真后缀节点（AC 自动机核心） */
        TrieNode fail;
        /** 词尾标记；构建时已把 fail 链上的词尾传播过来 */
        boolean end;
    }

    /** volatile 整树热替换，支持词库热更新 */
    private volatile TrieNode root = new TrieNode();

    /** 教学演示词库（中性占位词） */
    private static final List<String> DEMO_WORDS = List.of(
            "违禁词", "敏感词", "广告", "代练", "外挂", "赌博", "诈骗", "刷单", "加微信", "免费领取"
    );

    @PostConstruct
    public void init() {
        reload(DEMO_WORDS);
    }

    /** 热更新词库：构建新树后原子替换引用，旧树随 GC 回收 */
    public void reload(List<String> words) {
        TrieNode newRoot = new TrieNode();
        for (String word : words) {
            if (word == null || word.isEmpty()) {
                continue;
            }
            TrieNode p = newRoot;
            for (char c : word.toCharArray()) {
                p = p.next.computeIfAbsent(c, k -> new TrieNode());
            }
            p.end = true;
        }
        buildFail(newRoot);
        this.root = newRoot;
    }

    /** BFS 构建 fail 指针，并把 fail 链上的词尾标记传播下来（等价于输出表） */
    private void buildFail(TrieNode root) {
        root.fail = root;
        Deque<TrieNode> queue = new ArrayDeque<>();
        for (TrieNode child : root.next.values()) {
            child.fail = root;
            queue.addLast(child);
        }
        while (!queue.isEmpty()) {
            TrieNode u = queue.pollFirst();
            // fail 链上只要有一个词尾，当前节点也算命中（处理"他abc"里含"abc"这类后缀重叠）
            u.end |= u.fail.end;
            for (Map.Entry<Character, TrieNode> e : u.next.entrySet()) {
                char c = e.getKey();
                TrieNode v = e.getValue();
                TrieNode f = u.fail;
                while (f != root && !f.next.containsKey(c)) {
                    f = f.fail;
                }
                v.fail = f.next.containsKey(c) && f.next.get(c) != v ? f.next.get(c) : root;
                queue.addLast(v);
            }
        }
    }

    /** 一次扫描完成匹配，O(文本长度)，与词库规模无关 */
    public boolean containsSensitiveWord(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        TrieNode p = root;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            while (p != root && !p.next.containsKey(c)) {
                p = p.fail;   // 失败指针跳转
            }
            p = p.next.getOrDefault(c, root);
            if (p.end) {
                return true;
            }
        }
        return false;
    }
}
