/*
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

package com.rain.danmaku;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 直播弹幕系统教学 Demo 启动类。
 *
 * 整体架构对照博客《百万并发直播弹幕系统设计全解》五层模型：
 * <pre>
 * 客户端层   -> danmaku-web (Vue3 + TypeScript)
 * 接入层     -> gateway 包：Netty WebSocket 网关（端口 8899）
 * 业务逻辑层 -> service 包：幂等 / 限流 / DFA 敏感词 / 发号器
 * 消息分发层 -> mq + dispatch 包：内存版 MQ（模拟 Kafka 分区）+ 聚合下发
 * 存储层     -> cache 包：热弹幕环形缓存（模拟 Redis）+ 冷存储计数（模拟 ClickHouse）
 * </pre>
 *
 * 教学说明：为了单机零依赖运行，Kafka / Redis 用"同语义的内存实现"替代，
 * 接口边界与生产一致，替换为真实中间件时只需换掉对应实现。
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class DanmakuDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(DanmakuDemoApplication.class, args);
        System.out.println("" +
                "╔════════════════════════════════════════════════════════════╗\n" +
                "║                                                            ║\n" +
                "║   (♥◠‿◠)ﾉﾞ  Rain Boot 启动成功!  ლ(´ڡ`ლ)ﾞ                  ║\n" +
                "║                                                            ║\n" +
                "║   ┌────────────────────────────────────────────────────┐   ║\n" +
                "║   │  📱 微信公众号 : Rain的Java大神之路                    │  ║\n" +
                "║   │  🌐 技术博客   : javadashen.com                     │   ║\n" +
                "║   │  📖 专注Java技术分享与实战经验                         │  ║\n" +
                "║   └────────────────────────────────────────────────────┘  ║\n" +
                "║                                                           ║\n" +
                "║   ☕ Code is poetry, Java is art.                         ║\n" +
                "║   ✨ May the source be with you!                          ║\n" +
                "║                                                            ║\n" +
                "╚════════════════════════════════════════════════════════════╝");
    }
}
