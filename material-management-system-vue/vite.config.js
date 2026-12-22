import { fileURLToPath, URL } from 'node:url'

import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

// https://vite.dev/config/
export default defineConfig(({mode})=>({
  server: { proxy: { '/api/file': { target: new URL(loadEnv(mode, process.cwd()).VITE_API_BASE_URL || 'http://localhost:9999/api','http://localhost:9999').origin, changeOrigin:true } } },
  plugins: [
    vue(),
    Components({ dts:false, resolvers:[ElementPlusResolver()] }),
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    },
  },
}))
