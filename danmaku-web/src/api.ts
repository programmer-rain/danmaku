/**
 * Copyright (c) 2026 Rain的Java大神之路
 * 更多项目，请关注公众号：Rain的Java大神之路
 */

import type { LoadGenStatus, RoomInfo, Stats, DanmakuItem } from './types'

/** REST 接口封装（对应后端 DanmakuController） */

async function get<T>(url: string): Promise<T> {
  const resp = await fetch(url)
  if (!resp.ok) throw new Error(`GET ${url} -> ${resp.status}`)
  return resp.json() as Promise<T>
}

async function post<T>(url: string, body: unknown): Promise<T> {
  const resp = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body)
  })
  if (!resp.ok) throw new Error(`POST ${url} -> ${resp.status}`)
  return resp.json() as Promise<T>
}

export const api = {
  rooms: () => get<RoomInfo[]>('/api/rooms'),
  stats: () => get<Stats>('/api/stats'),
  pull: (roomId: number, sinceSeq: number, limit = 200) =>
    get<DanmakuItem[]>(`/api/danmaku/pull?roomId=${roomId}&sinceSeq=${sinceSeq}&limit=${limit}`),

  loadGenStart: (robots: number, roomId: number, intervalMs: number) =>
    post<LoadGenStatus>('/api/loadgen/start', { robots, roomId, intervalMs }),
  loadGenStop: () => post<LoadGenStatus>('/api/loadgen/stop', {}),
  loadGenStatus: () => get<LoadGenStatus>('/api/loadgen/status'),

  sendGift: (roomId: number, giftName: string, nickname: string) =>
    post<{ ok: boolean; seq: number; reason: string }>('/api/message/gift', { roomId, giftName, nickname }),
  sendSystem: (roomId: number, content: string) =>
    post<{ ok: boolean; seq: number; reason: string }>('/api/message/system', { roomId, content })
}
