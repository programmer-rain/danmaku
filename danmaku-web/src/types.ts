/**
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

/** 与服务端 DanmakuMsg 对应的弹幕消息 */
export interface DanmakuItem {
  seq: number
  roomId: number
  userId: string
  nickname: string
  content: string
  /** 0 普通 / 1 贵族 / 2 礼物 / 3 系统公告（对应博客分级可靠表） */
  level: number
  clientMsgId: string
  ts: number
}

export interface RoomInfo {
  roomId: number
  name: string
  online: number
  uv: number
  sampleRate: number
}

/** /api/stats 返回的全链路指标 */
export interface Stats {
  onlineByRoom: Record<string, number>
  totalConnections: number
  receiveQps: number
  deliverQps: number
  received: number
  delivered: number
  batchFlushCount: number
  mqPublished: number
  mqBacklog: number
  coldArchived: number
  dropped: {
    idempotent: number
    rateLimit: number
    filter: number
    ringFull: number
    sampling: number
    backpressure: number
    mqFull: number
  }
  latency: { count: number; avg: number; p50: number; p99: number }
}

export interface LoadGenStatus {
  running: boolean
  robots: number
  roomId: number
  totalSent: number
  totalReceived: number
}

/** 服务端下行 WebSocket 帧 */
export type ServerFrame =
  | { type: 'WELCOME'; roomId: number; userId: string; onlineCount: number; lastSeq: number; history: DanmakuItem[] }
  | { type: 'ACK'; clientMsgId: string; ok: boolean; seq: number; reason: string }
  | { type: 'BATCH'; roomId: number; items: DanmakuItem[] }
  | { type: 'ONLINE'; roomId: number; count: number }
  | { type: 'HEARTBEAT' }
  | { type: 'ERROR'; message: string }
