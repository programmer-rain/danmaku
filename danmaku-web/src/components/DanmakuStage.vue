<!-- Copyright (c) 2026 Rain的Java大神之路 | 更多项目，请关注公众号：Rain的Java大神之路 -->

<script setup lang="ts">
/**
 * 弹幕渲染舞台 —— 博客中"渲染引擎"的教学简化版。
 *
 * 要点：
 *   1. 轨道分配（博客"深挖方向"之一）：10 条轨道，新弹幕落到最早空闲的轨道，避免重叠；
 *   2. CSS transform 动画（GPU 加速），舞台宽度实时测量写入 CSS 变量；
 *   3. 分级渲染：普通弹幕滚动、礼物居中高亮、系统公告顶部横幅（对应消息优先级分级）。
 */
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import type { DanmakuItem } from '../types'

interface FlyingItem {
  id: number
  content: string
  nickname: string
  level: number
  self: boolean
  top: number
  duration: number
  kind: 'normal' | 'gift' | 'system'
}

const stage = ref<HTMLElement>()
const items = reactive<FlyingItem[]>([])
const visibleCount = ref(0)

let idSeq = 0
const TRACK_COUNT = 10
const TRACK_HEIGHT = 38
const trackFreeAt = new Array(TRACK_COUNT).fill(0)
let resizeObserver: ResizeObserver | undefined

onMounted(() => {
  // 舞台宽度写入 CSS 变量，供滚动动画计算位移
  resizeObserver = new ResizeObserver(() => {
    stage.value?.style.setProperty('--stage-width', (stage.value?.clientWidth ?? 900) + 'px')
  })
  if (stage.value) resizeObserver.observe(stage.value)
})

onBeforeUnmount(() => resizeObserver?.disconnect())

function remove(id: number) {
  const idx = items.findIndex(it => it.id === id)
  if (idx >= 0) items.splice(idx, 1)
  visibleCount.value = items.length
}

function add(item: DanmakuItem, self = false) {
  if (item.level >= 3) return addSpecial(item, 'system')
  if (item.level === 2) return addSpecial(item, 'gift')

  // 轨道分配：选最早空闲的轨道
  let track = 0
  for (let i = 1; i < TRACK_COUNT; i++) {
    if (trackFreeAt[i] < trackFreeAt[track]) track = i
  }
  const now = Date.now()
  const duration = Math.min(14, Math.max(7, 6 + item.content.length * 0.4))
  // 同轨道错帧：至少间隔 1.8s，防止文字追尾
  trackFreeAt[track] = Math.max(now, trackFreeAt[track]) + 1800

  const fi: FlyingItem = {
    id: ++idSeq,
    content: item.content,
    nickname: item.nickname,
    level: item.level,
    self,
    top: 10 + track * TRACK_HEIGHT,
    duration,
    kind: 'normal'
  }
  items.push(fi)
  visibleCount.value = items.length
  window.setTimeout(() => remove(fi.id), duration * 1000 + 200)
}

function addSpecial(item: DanmakuItem, kind: 'gift' | 'system') {
  const fi: FlyingItem = {
    id: ++idSeq,
    content: item.content,
    nickname: item.nickname,
    level: item.level,
    self: false,
    top: 0,
    duration: kind === 'gift' ? 3 : 5,
    kind
  }
  items.push(fi)
  visibleCount.value = items.length
  window.setTimeout(() => remove(fi.id), fi.duration * 1000)
}

defineExpose({ add })
</script>

<template>
  <div ref="stage" class="stage">
    <div class="video-bg">
      <span class="live-tag">● LIVE</span>
      <span class="video-tip">视频流占位 · 弹幕渲染引擎演示区</span>
    </div>

    <template v-for="it in items" :key="it.id">
      <!-- 普通弹幕：右 -> 左滚动 -->
      <div
        v-if="it.kind === 'normal'"
        class="dm"
        :class="{ self: it.self, vip: it.level === 1 }"
        :style="{ top: it.top + 'px', '--dur': it.duration + 's' }"
      >
        <span class="dm-nick">{{ it.nickname }}：</span>{{ it.content }}
      </div>

      <!-- 礼物：居中高亮（P0 永不采样，视觉上也最醒目） -->
      <div v-else-if="it.kind === 'gift'" class="dm gift">
        🎁 {{ it.nickname }} {{ it.content }}
      </div>

      <!-- 系统公告：顶部横幅 -->
      <div v-else class="dm system">📢 {{ it.content }}</div>
    </template>

    <div class="stage-footer">同屏弹幕 {{ visibleCount }} 条</div>
  </div>
</template>

<style scoped>
.stage {
  position: relative;
  overflow: hidden;
  height: 470px;
  border-radius: var(--radius);
  border: 1px solid var(--border);
  background:
    radial-gradient(ellipse at 30% 20%, rgba(124, 92, 255, 0.25), transparent 55%),
    radial-gradient(ellipse at 75% 75%, rgba(255, 77, 109, 0.18), transparent 55%),
    linear-gradient(160deg, #141830, #0c0f1d);
}

.video-bg {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--text-dim);
  font-size: 14px;
  user-select: none;
}

.live-tag {
  position: absolute;
  top: 12px;
  left: 14px;
  color: #fff;
  background: var(--accent);
  font-size: 12px;
  padding: 3px 10px;
  border-radius: 20px;
  font-weight: 700;
}

.stage-footer {
  position: absolute;
  right: 12px;
  bottom: 8px;
  font-size: 12px;
  color: var(--text-dim);
}

.dm {
  position: absolute;
  white-space: nowrap;
  font-size: 16px;
  color: #fff;
  text-shadow: 0 1px 3px rgba(0, 0, 0, 0.7);
  will-change: transform;
}

.dm.normal {
  left: 100%;
  animation: dm-move var(--dur, 9s) linear forwards;
}

.dm .dm-nick {
  color: var(--text-dim);
  font-size: 13px;
}
.dm.self .dm-nick { color: var(--green); }
.dm.self { color: var(--green); }
.dm.vip { color: var(--gold); }

@keyframes dm-move {
  to {
    transform: translateX(calc(-100% - var(--stage-width, 900px)));
  }
}

.dm.gift {
  top: 42%;
  left: 50%;
  transform: translateX(-50%);
  font-size: 24px;
  font-weight: 700;
  color: var(--gold);
  background: rgba(255, 201, 77, 0.12);
  border: 1px solid rgba(255, 201, 77, 0.45);
  padding: 10px 22px;
  border-radius: 14px;
  animation: gift-pop 0.5s ease-out;
}

@keyframes gift-pop {
  0% { transform: translateX(-50%) scale(0.4); opacity: 0; }
  70% { transform: translateX(-50%) scale(1.12); opacity: 1; }
  100% { transform: translateX(-50%) scale(1); }
}

.dm.system {
  top: 10px;
  left: 50%;
  transform: translateX(-50%);
  font-size: 14px;
  color: #fff;
  background: rgba(255, 77, 109, 0.85);
  padding: 6px 18px;
  border-radius: 20px;
  animation: banner-in 0.3s ease-out;
}

@keyframes banner-in {
  from { transform: translateX(-50%) translateY(-16px); opacity: 0; }
  to { transform: translateX(-50%) translateY(0); opacity: 1; }
}
</style>
