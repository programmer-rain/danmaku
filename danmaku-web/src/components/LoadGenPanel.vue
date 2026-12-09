<!-- Copyright (c) 2026 Rain的Java大神之路 | 更多项目，请关注公众号：Rain的Java大神之路 -->

<script setup lang="ts">
/**
 * 压测机器人控制台 —— 教学演示的流量发生器。
 * 机器人在服务端以真实 WebSocket 连接运行（见 RobotLoadGenerator），
 * 同时上报端到端延迟，是观察聚合/采样/背压/限流效果的最佳工具。
 */
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { api } from '../api'
import type { LoadGenStatus } from '../types'

const props = defineProps<{ rooms: { roomId: number; name: string }[] }>()

const robots = ref(200)
const roomId = ref(1001)
const intervalMs = ref(300)
const status = ref<LoadGenStatus | null>(null)
const busy = ref(false)
let timer: number | undefined

async function refresh() {
  try {
    status.value = await api.loadGenStatus()
  } catch {
    /* 后端未启动时忽略 */
  }
}

async function start() {
  busy.value = true
  try {
    status.value = await api.loadGenStart(robots.value, roomId.value, intervalMs.value)
  } finally {
    busy.value = false
  }
}

async function stop() {
  busy.value = true
  try {
    status.value = await api.loadGenStop()
  } finally {
    busy.value = false
  }
}

onMounted(() => {
  refresh()
  timer = window.setInterval(refresh, 2000)
  if (props.rooms.length) roomId.value = props.rooms[0].roomId
})
onBeforeUnmount(() => window.clearInterval(timer))
</script>

<template>
  <div class="card">
    <h3>压测机器人（模拟真实观众流量）</h3>
    <div class="row field">
      <label>机器人数</label>
      <input v-model.number="robots" type="number" min="1" max="2000" class="num" />
      <label>房间</label>
      <select v-model.number="roomId">
        <option v-for="r in rooms" :key="r.roomId" :value="r.roomId">{{ r.roomId }}</option>
      </select>
    </div>
    <div class="row field">
      <label>发送间隔(ms)</label>
      <input v-model.number="intervalMs" type="number" min="50" step="50" class="num" />
      <button v-if="!status?.running" :disabled="busy" @click="start">▶ 启动</button>
      <button v-else class="stop" :disabled="busy" @click="stop">■ 停止</button>
    </div>

    <div v-if="status" class="status">
      <span :class="['dot', { on: status.running }]"></span>
      {{ status.running ? '运行中' : '已停止' }} ·
      机器人 {{ status.robots }} ·
      已发送 {{ status.totalSent }} ·
      已接收 {{ status.totalReceived }}
    </div>
    <div class="tip">
      提示：启动 500+ 机器人并调小间隔，观察右侧"聚合批次数 / 下行 QPS"的杠杆比，
      以及采样、背压丢弃如何保护系统（博客第八章降级预案）。
    </div>
  </div>
</template>

<style scoped>
.field { margin-bottom: 8px; flex-wrap: wrap; }
label { font-size: 12px; color: var(--text-dim); }
.num { width: 84px; }
.stop { background: var(--accent); }
.status { margin-top: 10px; font-size: 12px; color: var(--text-dim); display: flex; align-items: center; gap: 6px; }
.dot { width: 8px; height: 8px; border-radius: 50%; background: #666; display: inline-block; }
.dot.on { background: var(--green); box-shadow: 0 0 6px var(--green); }
.tip { margin-top: 8px; font-size: 11px; color: var(--text-dim); line-height: 1.6; }
</style>
