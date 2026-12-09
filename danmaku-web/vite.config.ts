import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 开发模式：前端 80，REST 走代理打到 Spring Boot 8080；
// WebSocket 直连 Netty 网关 8899（见 src/composables/useDanmaku.ts）。
export default defineConfig({
  plugins: [vue()],
  server: {
    port: 80,
    strictPort: true,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  }
})
