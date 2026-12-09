<!-- Copyright (c) 2026 Rain的Java大神之路 | 更多项目，请关注公众号：Rain的Java大神之路 -->

<script setup lang="ts">
/**
 * 全链路指标大盘：1 秒一次轮询 /api/stats。
 * 对应博客"监控先行"：连接数、QPS、MQ 堆积、端到端延迟、丢弃率。
 */
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { api } from '../api'
import type { Stats } from '../types'

defineProps<{ renderDropped: number }>()

const stats = ref<Stats | null>(null)
const error = ref('')
let timer: number | undefined

async function poll() {
  try {
    stats.value = await api.stats()
    error.value = ''
  } catch (e) {
    error.value = (e as Error).message
  }
}

onMounted(() => {
  poll()
  timer = window.setInterval(poll, 1000)
})
onBeforeUnmount(() => window.clearInterval(timer))

function fmt(n: number | undefined): string {
  if (n === undefined) return '-'
  return n >= 10000 ? (n / 10000).toFixed(1) + 'w' : String(n)
}
</script>

<template>
  <div class="card">
    <h3>全链路指标（1s 轮询 /api/stats）</h3>
    <div v-if="error" class="err">后端未连接：{{ error }}</div>
    <template v-else-if="stats">
      <div class="grid">
        <div class="metric">
          <div class="v">{{ stats.totalConnections }}</div>
          <div class="k">总连接数</div>
        </div>
        <div class="metric">
          <div class="v">{{ stats.receiveQps }}</div>
          <div class="k">上行 QPS</div>
        </div>
        <div class="metric">
          <div class="v">{{ fmt(stats.deliverQps) }}</div>
          <div class="k">下行 QPS</div>
        </div>
        <div class="metric">
          <div class="v">{{ fmt(stats.batchFlushCount) }}</div>
          <div class="k">聚合批次数</div>
        </div>
        <div class="metric">
          <div class="v">{{ fmt(stats.received) }}</div>
          <div class="k">累计写入</div>
        </div>
        <div class="metric">
          <div class="v">{{ fmt(stats.delivered) }}</div>
          <div class="k">累计下发</div>
        </div>
        <div class="metric">
          <div class="v">{{ stats.mqBacklog }}</div>
          <div class="k">MQ 堆积</div>
        </div>
        <div class="metric">
          <div class="v">{{ fmt(stats.coldArchived) }}</div>
          <div class="k">冷存储归档</div>
        </div>
      </div>

      <div class="sub-title">端到端延迟（压测机器人上报）</div>
      <div class="grid">
        <div class="metric">
          <div class="v">{{ stats.latency.avg }}ms</div>
          <div class="k">平均</div>
        </div>
        <div class="metric">
          <div class="v">{{ stats.latency.p50 }}ms</div>
          <div class="k">P50</div>
        </div>
        <div class="metric">
          <div class="v">{{ stats.latency.p99 }}ms</div>
          <div class="k">P99</div>
        </div>
        <div class="metric">
          <div class="v">{{ fmt(stats.latency.count) }}</div>
          <div class="k">样本数</div>
        </div>
      </div>

      <div class="sub-title">各级丢弃统计（降级不是事故，是设计）</div>
      <div class="drops">
        <span>幂等 {{ fmt(stats.dropped.idempotent) }}</span>
        <span>限流 {{ fmt(stats.dropped.rateLimit) }}</span>
        <span>敏感词 {{ fmt(stats.dropped.filter) }}</span>
        <span>环形缓冲 {{ fmt(stats.dropped.ringFull) }}</span>
        <span>采样 {{ fmt(stats.dropped.sampling) }}</span>
        <span>背压 {{ fmt(stats.dropped.backpressure) }}</span>
        <span>MQ满 {{ fmt(stats.dropped.mqFull) }}</span>
        <span>客户端渲染 {{ fmt(renderDropped) }}</span>
      </div>
    </template>
    <div v-else class="err">加载中…</div>
  </div>
</template>

<style scoped>
.grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
  margin-bottom: 10px;
}
.metric {
  background: var(--bg-input);
  border-radius: 8px;
  padding: 8px 6px;
  text-align: center;
}
.metric .v { font-size: 16px; font-weight: 700; color: var(--text); }
.metric .k { font-size: 11px; color: var(--text-dim); margin-top: 2px; }
.sub-title { font-size: 12px; color: var(--text-dim); margin: 8px 0 6px; }
.drops { display: flex; flex-wrap: wrap; gap: 6px; }
.drops span {
  font-size: 11px;
  color: var(--text-dim);
  background: var(--bg-input);
  padding: 3px 8px;
  border-radius: 6px;
}
.err { color: var(--accent); font-size: 12px; }
</style>
