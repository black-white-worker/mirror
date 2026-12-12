import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 开发期 /api 代理到本地后端 8084；生产由 Nginx 同域反代，前端不做环境判断
export default defineConfig({
  plugins: [vue()],
  server: {
    // 绑 0.0.0.0：默认只绑 ::1 时，用 127.0.0.1 访问会被系统拒绝
    host: true,
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': {
        target: process.env.VITE_API_TARGET || 'http://127.0.0.1:8084',
        changeOrigin: true
      }
    }
  },
  build: {
    outDir: 'dist',
    chunkSizeWarningLimit: 1200
  }
})
