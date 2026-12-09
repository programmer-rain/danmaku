/**
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

import { ref, shallowRef } from 'vue'
import type { DanmakuItem, ServerFrame } from '../types'

/**
 * 弹幕 WebSocket 客户端 —— 对应博客"客户端层"的四个关键词：
 *   长连接 · 心跳 · 自动重连 · 渲染引擎（渲染在 DanmakuStage）
 *
 * 教学要点：
 *   1. 心跳保活：10s 一次 HEARTBEAT，服务端 30s 读空闲剔除僵尸连接；
 *   2. 重连风暴防护（博客 8.4）：指数退避 + 随机抖动，避免百万连接同时重连打垮新集群；
 *   3. 本地回显（博客第 ⑤ 步）：发送立即上屏，不等服务端 ACK，体验无损；
 *   4. 客户端去重窗口（博客 7.2）：按 seq 去重，重复到达直接丢弃；
 *   5. 客户端采样（博客 8.2）：渲染限速，每秒最多渲染 N 条，两头一起削。
 */

const WS_URL = import.meta.env.VITE_WS_URL || 'ws://localhost:8899/danmaku'
const HEARTBEAT_INTERVAL = 10_000
const MAX_RENDER_PER_SECOND = 25      // 客户端渲染限速
const DEDUP_WINDOW = 1000             // seq 去重窗口大小

export type ConnState = 'connecting' | 'open' | 'closed'

export function useDanmaku() {
  const state = ref<ConnState>('closed')
  const roomId = ref(1001)
  const onlineCount = ref(0)
  const lastSeq = ref(0)
  /** 本地回显后被服务端确认的弹幕数（用于展示"发出去了"） */
  const ackedCount = ref(0)
  const rejectedReason = ref('')
  /** 客户端渲染限速丢弃数 */
  const renderDropped = ref(0)

  // 每个浏览器会话固定的虚拟用户身份
  const userId = localStorage.getItem('dm.userId') || 'u-' + Math.random().toString(36).slice(2, 10)
  const nickname = localStorage.getItem('dm.nickname') || '观众' + userId.slice(2, 6)
  localStorage.setItem('dm.userId', userId)
  localStorage.setItem('dm.nickname', nickname)

  const ws = shallowRef<WebSocket | null>(null)
  let heartbeatTimer: number | undefined
  let reconnectTimer: number | undefined
  let reconnectAttempt = 0
  let manuallyClosed = false

  // seq 去重窗口（博客 7.2：客户端按 seq 维护去重窗口）
  const seenSeqs = new Set<number>()
  const seqOrder: number[] = []
  // 本地回显过的 clientMsgId：服务端批量帧回来时跳过，避免重复渲染
  const echoIds = new Set<string>()

  const listeners = new Set<(item: DanmakuItem) => void>()
  // 渲染限速：滑动 1 秒计数
  let renderCount = 0
  let renderWindowStart = Date.now()

  function onDanmaku(fn: (item: DanmakuItem) => void) {
    listeners.add(fn)
    return () => listeners.delete(fn)
  }

  function emit(item: DanmakuItem) {
    // 客户端采样：渲染限速，超过阈值直接丢（博客：客户端也配合削）
    const now = Date.now()
    if (now - renderWindowStart > 1000) {
      renderWindowStart = now
      renderCount = 0
    }
    if (renderCount >= MAX_RENDER_PER_SECOND && item.level < 2) {
      renderDropped.value++
      return
    }
    renderCount++
    listeners.forEach(fn => fn(item))
  }

  function connect(room: number) {
    roomId.value = room
    manuallyClosed = false
    openSocket()
  }

  function openSocket() {
    state.value = 'connecting'
    const socket = new WebSocket(WS_URL)
    ws.value = socket

    socket.onopen = () => {
      state.value = 'open'
      reconnectAttempt = 0
      // 进房：带固定身份，服务端回 WELCOME + 最近热弹幕补全画面
      socket.send(JSON.stringify({ type: 'JOIN', roomId: roomId.value, userId, nickname }))
      heartbeatTimer = window.setInterval(() => {
        if (socket.readyState === WebSocket.OPEN) {
          socket.send(JSON.stringify({ type: 'HEARTBEAT' }))
        }
      }, HEARTBEAT_INTERVAL)
    }

    socket.onmessage = ev => {
      let frame: ServerFrame
      try {
        frame = JSON.parse(ev.data)
      } catch {
        return
      }
      handleFrame(frame)
    }

    socket.onclose = () => {
      state.value = 'closed'
      window.clearInterval(heartbeatTimer)
      if (!manuallyClosed) scheduleReconnect()
    }
    socket.onerror = () => socket.close()
  }

  /** 指数退避 + 随机抖动（博客 8.4 防重连风暴的标准姿势） */
  function scheduleReconnect() {
    const base = Math.min(1000 * 2 ** reconnectAttempt, 15_000)
    const delay = base + Math.random() * 1000
    reconnectAttempt++
    reconnectTimer = window.setTimeout(openSocket, delay)
  }

  function handleFrame(frame: ServerFrame) {
    switch (frame.type) {
      case 'WELCOME': {
        onlineCount.value = frame.onlineCount
        lastSeq.value = frame.lastSeq
        // 进房热弹幕补全：直接渲染历史（不参与去重窗口，允许与后续批量帧轻微重叠）
        frame.history.forEach(emit)
        break
      }
      case 'BATCH': {
        for (const item of frame.items) {
          // ① 本地回显去重：自己发的弹幕已经上屏过
          if (item.clientMsgId && echoIds.has(item.clientMsgId)) {
            echoIds.delete(item.clientMsgId)
            seenSeqs.add(item.seq)
            lastSeq.value = Math.max(lastSeq.value, item.seq)
            continue
          }
          // ② seq 去重窗口：重复到达直接丢弃
          if (seenSeqs.has(item.seq)) continue
          seenSeqs.add(item.seq)
          seqOrder.push(item.seq)
          if (seqOrder.length > DEDUP_WINDOW) {
            seenSeqs.delete(seqOrder.shift()!)
          }
          lastSeq.value = Math.max(lastSeq.value, item.seq)
          emit(item)
        }
        break
      }
      case 'ONLINE':
        if (frame.roomId === roomId.value) onlineCount.value = frame.count
        break
      case 'ACK':
        if (frame.ok) {
          ackedCount.value++
        } else if (!frame.reason.includes('重复')) {
          rejectedReason.value = frame.reason
          window.setTimeout(() => (rejectedReason.value = ''), 2500)
        }
        break
      case 'ERROR':
        rejectedReason.value = frame.message
        break
      case 'HEARTBEAT':
        break
    }
  }

  /**
   * 发送弹幕：立即本地回显（博客第 ⑤ 步），再走 WebSocket 上行。
   * @returns 本地回显用的临时弹幕对象
   */
  function send(content: string, level = 0): DanmakuItem | null {
    const socket = ws.value
    if (!socket || socket.readyState !== WebSocket.OPEN || !content.trim()) return null
    const clientMsgId = crypto.randomUUID()
    echoIds.add(clientMsgId)
    socket.send(JSON.stringify({ type: 'DANMAKU', roomId: roomId.value, content, clientMsgId, level }))
    // 本地回显对象（seq 未知，用 -1 标记；真实 seq 随 ACK/批量帧回来）
    return {
      seq: -1,
      roomId: roomId.value,
      userId,
      nickname,
      content,
      level,
      clientMsgId,
      ts: Date.now()
    }
  }

  function switchRoom(room: number) {
    roomId.value = room
    seenSeqs.clear()
    seqOrder.length = 0
    lastSeq.value = 0
    const socket = ws.value
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: 'JOIN', roomId: room, userId, nickname }))
    } else {
      connect(room)
    }
  }

  function disconnect() {
    manuallyClosed = true
    window.clearInterval(heartbeatTimer)
    window.clearTimeout(reconnectTimer)
    ws.value?.close()
  }

  return {
    state, roomId, onlineCount, lastSeq, ackedCount, rejectedReason, renderDropped,
    userId, nickname,
    connect, disconnect, send, switchRoom, onDanmaku
  }
}
