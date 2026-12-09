<!-- Copyright (c) 2026 Rain的Java大神之路 | 更多项目，请关注公众号：Rain的Java大神之路 -->

<script setup lang="ts">
/**
 * 直播间列表：展示每个房间的在线人数、累计 UV（HyperLogLog 估算）
 * 与当前采样率 —— 直观展示博客 8.2"房间热度 -> 采样率"的动态分级。
 */
import type { RoomInfo } from '../types'

const props = defineProps<{ rooms: RoomInfo[]; currentRoom: number }>()
const emit = defineEmits<{ (e: 'join', roomId: number): void }>()
</script>

<template>
  <div class="card">
    <h3>直播间（点击切换房间）</h3>
    <div v-if="!rooms.length" class="tip">加载中…</div>
    <div
      v-for="r in props.rooms"
      :key="r.roomId"
      class="room"
      :class="{ active: r.roomId === props.currentRoom }"
      @click="emit('join', r.roomId)"
    >
      <div class="name">{{ r.name }}</div>
      <div class="meta">
        <span>在线 {{ r.online }}</span>
        <span>UV≈{{ r.uv }}</span>
        <span class="sample" :title="'采样率 = 只下发 1/' + r.sampleRate + ' 的普通弹幕'">
          采样 1/{{ r.sampleRate }}
        </span>
      </div>
    </div>
    <div class="tip">
      UV 用 HyperLogLog 估算：12KB 内存统计百万级基数，误差 &lt; 1%（博客"冷知识"）
    </div>
  </div>
</template>

<style scoped>
.room {
  padding: 9px 10px;
  border-radius: 8px;
  border: 1px solid transparent;
  cursor: pointer;
  margin-bottom: 6px;
  background: var(--bg-input);
}
.room:hover { border-color: var(--accent-2); }
.room.active { border-color: var(--accent); background: rgba(255, 77, 109, 0.1); }
.name { font-size: 13px; font-weight: 600; }
.meta { display: flex; gap: 10px; margin-top: 4px; font-size: 11px; color: var(--text-dim); }
.sample { color: var(--gold); }
.tip { font-size: 11px; color: var(--text-dim); margin-top: 6px; line-height: 1.6; }
</style>
