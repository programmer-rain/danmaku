<!-- Copyright (c) 2026 Rain的Java大神之路 | 更多项目，请关注公众号：Rain的Java大神之路 -->

<script setup lang="ts">
/**
 * 应用入口：左侧"直播画面 + 发送"，右侧"房间 / 压测 / 指标"。
 *
 * 数据流（对照博客五层架构）：
 *   send() -> WebSocket 上行 -> 服务端校验削峰 -> MQ 广播 -> 聚合下发
 *   -> BATCH 帧 -> useDanmaku 去重/限速 -> DanmakuStage 轨道渲染
 */
import { onBeforeUnmount, onMounted, ref } from 'vue'
import DanmakuStage from './components/DanmakuStage.vue'
import SendBox from './components/SendBox.vue'
import StatsPanel from './components/StatsPanel.vue'
import LoadGenPanel from './components/LoadGenPanel.vue'
import RoomList from './components/RoomList.vue'
import { useDanmaku } from './composables/useDanmaku'
import { api } from './api'
import type { RoomInfo } from './types'

const {
  state, roomId, onlineCount, rejectedReason, renderDropped, nickname,
  connect, disconnect, send, switchRoom, onDanmaku
} = useDanmaku()
const stageRef = ref<InstanceType<typeof DanmakuStage>>()
const rooms = ref<RoomInfo[]>([])
const toast = ref('')
let roomsTimer: number | undefined
let toastTimer: number | undefined

// 服务端下发的弹幕 -> 舞台渲染
onDanmaku(item => stageRef.value?.add(item, false))

function handleSend(content: string) {
  // 本地回显：发送立即上屏，不等 ACK（博客第 ⑤ 步，体验无损）
  const local = send(content, 0)
  if (local) stageRef.value?.add(local, true)
}

function handleJoin(room: number) {
  switchRoom(room)
  showToast(`已切换到房间 ${room}`)
}

function showToast(msg: string) {
  toast.value = msg
  window.clearTimeout(toastTimer)
  toastTimer = window.setTimeout(() => (toast.value = ''), 2600)
}

async function refreshRooms() {
  try {
    rooms.value = await api.rooms()
  } catch {
    /* 后端未启动时忽略 */
  }
}

onMounted(() => {
  connect(1001)
  refreshRooms()
  roomsTimer = window.setInterval(refreshRooms, 2000)
})

onBeforeUnmount(() => {
  window.clearInterval(roomsTimer)
  disconnect()
})
</script>

<template>
  <header class="header">
    <div class="title">
      <span class="logo">弹</span>
      直播弹幕系统教学 Demo
      <span class="subtitle">扇出 · 削峰 · 聚合 · 降级</span>
    </div>
    <div class="conn">
      <span :class="['dot', state === 'open' ? 'on' : state]"></span>
      {{ state === 'open' ? '已连接' : state === 'connecting' ? '连接中…' : '已断开（自动重连中）' }}
      <span class="sep">|</span>
      房间 {{ roomId }} · 在线 {{ onlineCount }}
      <span class="sep">|</span>
      我是 {{ nickname }}
    </div>
  </header>

  <main class="main">
    <section class="left">
      <DanmakuStage ref="stageRef" />
      <SendBox
        :room-id="roomId"
        :nickname="nickname"
        :disabled="state !== 'open'"
        @send="handleSend"
        @toast="showToast"
      />
      <div v-if="rejectedReason" class="reject">⚠ {{ rejectedReason }}</div>
    </section>

    <aside class="right">
      <RoomList :rooms="rooms" :current-room="roomId" @join="handleJoin" />
      <LoadGenPanel :rooms="rooms" />
      <StatsPanel :render-dropped="renderDropped" />
    </aside>
  </main>

  <footer class="footer">
    更多项目，请关注公众号：<span class="gzh">Rain的Java大神之路</span>
  </footer>

  <Transition name="toast">
    <div v-if="toast" class="toast">{{ toast }}</div>
  </Transition>
</template>

<style scoped>
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 6px 2px 16px;
  flex-wrap: wrap;
  gap: 8px;
}
.title { font-size: 18px; font-weight: 700; display: flex; align-items: center; gap: 10px; }
.logo {
  background: linear-gradient(135deg, var(--accent), var(--accent-2));
  color: #fff;
  width: 30px;
  height: 30px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 8px;
  font-size: 16px;
}
.subtitle { font-size: 12px; color: var(--text-dim); font-weight: 400; }
.conn { font-size: 12px; color: var(--text-dim); display: flex; align-items: center; gap: 6px; }
.sep { opacity: 0.4; }
.dot { width: 8px; height: 8px; border-radius: 50%; background: #888; display: inline-block; }
.dot.on { background: var(--green); box-shadow: 0 0 6px var(--green); }
.dot.connecting { background: var(--gold); }
.dot.closed { background: var(--accent); }

.main { display: grid; grid-template-columns: 1fr 360px; gap: 14px; align-items: start; }
@media (max-width: 1080px) {
  .main { grid-template-columns: 1fr; }
}
.right { display: flex; flex-direction: column; gap: 12px; }

.reject {
  margin-top: 10px;
  color: var(--gold);
  font-size: 13px;
  background: rgba(255, 201, 77, 0.1);
  border: 1px solid rgba(255, 201, 77, 0.35);
  padding: 8px 12px;
  border-radius: 8px;
}

.footer {
  margin-top: 16px;
  text-align: center;
  font-size: 13px;
  color: var(--text-dim);
  padding: 14px;
  border-top: 1px solid var(--border);
}
.footer .gzh {
  color: var(--accent);
  font-weight: 700;
}

.toast {
  position: fixed;
  bottom: 26px;
  left: 50%;
  transform: translateX(-50%);
  background: rgba(24, 28, 48, 0.95);
  border: 1px solid var(--border);
  color: var(--text);
  font-size: 13px;
  padding: 10px 18px;
  border-radius: 10px;
  box-shadow: 0 6px 24px rgba(0, 0, 0, 0.45);
  z-index: 99;
}
.toast-enter-active, .toast-leave-active { transition: all 0.25s ease; }
.toast-enter-from, .toast-leave-to { opacity: 0; transform: translateX(-50%) translateY(10px); }
</style>
