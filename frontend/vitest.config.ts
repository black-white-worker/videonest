import { defineConfig } from 'vitest/config'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  test: {
    environment: 'jsdom',
    include: ['tests/**/*.spec.ts'],
    // 每个用例都从干净的 localStorage 开始，避免登录态相互污染
    clearMocks: true,
    restoreMocks: true
  }
})
