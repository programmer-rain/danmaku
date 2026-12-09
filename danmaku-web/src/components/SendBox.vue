<!-- Copyright (c) 2026 Rain的Java大神之路 | 更多项目，请关注公众号：Rain的Java大神之路 -->

<script setup lang="ts">
/**
 * 发送面板：
 *   - 发弹幕（走 WebSocket 上行全链路：幂等->限流->DFA->seq->聚合->MQ->扇出）
 *   - 送礼物 / 发系统公告（P0 消息注入，演示"分级可靠：礼物一条不能丢"）
 */
import { ref } from 'vue'
import { api } from '../api'

const props = defineProps<{
  roomId: number
  nickname: string
  disabled: boolean
}>()

const emit = defineEmits<{
  (e: 'send', content: string): void
  (e: 'toast', msg: string): void
}>()

const content = ref('')
const GIFTS = ['小心心', '荧光棒', '火箭', '跑车', '嘉年华']

function sendDanmaku() {
  const text = content.value.trim()
  if (!text || props.disabled) return
  emit('send', text)
  content.value = ''
}

async function sendGift() {
  const gift = GIFTS[Math.floor(Math.random() * GIFTS.length)]
  try {
    const r = await api.sendGift(props.roomId, gift, props.nickname)
    emit('toast', r.ok ? `礼物已发出（P0 可靠通道，seq=${r.seq}）` : `礼物被拒绝：${r.reason}`)
  } catch (e) {
    emit('toast', '礼物接口调用失败：' + (e as Error).message)
  }
}

async function sendSystem() {
  const text = content.value.trim() || '欢迎来到直播间，弹幕系统教学演示进行中'
  try {
    const r = await api.sendSystem(props.roomId, text)
    emit('toast', r.ok ? `系统公告已发布（P0 最高优先级，seq=${r.seq}）` : `公告被拒绝：${r.reason}`)
    content.value = ''
  } catch (e) {
    emit('toast', '公告接口调用失败：' + (e as Error).message)
  }
}
</script>

<template>
  <div class="card send-box">
    <div class="row">
      <input
        v-model="content"
        class="input"
        maxlength="50"
        placeholder="发条弹幕试试（试试输入'违禁词'或连续刷屏，观察限流/过滤）"
        :disabled="disabled"
        @keyup.enter="sendDanmaku"
      />
      <button class="btn-send" :disabled="disabled" @click="sendDanmaku">发弹幕</button>
      <button class="btn-gift" :disabled="disabled" @click="sendGift">🎁 送礼物</button>
      <button class="btn-sys" :disabled="disabled" @click="sendSystem">📢 系统公告</button>
    </div>
    <div class="tip">
      礼物与公告是 P0 消息：豁免频控、背压时强制入队、采样时永不丢弃（博客 7.3 分级可靠）
    </div>
  </div>
</template>

<style scoped>
.send-box { margin-top: 12px; }
.input { flex: 1; }
.btn-send { background: var(--accent); }
.btn-gift { background: #b8860b; }
.btn-sys { background: #2f6fed; }
.tip { margin-top: 8px; font-size: 12px; color: var(--text-dim); }
</style>
