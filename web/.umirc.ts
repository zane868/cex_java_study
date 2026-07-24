import { defineConfig } from '@umijs/max';

export default defineConfig({
  npmClient: 'npm',
  hash: true,
  // 教学项目优先保证本地联调稳定。MFSU 会把依赖预打包到 module federation 容器里，
  // 偶发把绝对路径拼成 ".//Users/..."，导致浏览器加载 core-js 失败。
  mfsu: false,
  esbuildMinifyIIFE: true,
  proxy: {
    '/api': {
      target: 'http://localhost:12306',
      changeOrigin: true,
    },
  },
  routes: [
    { path: '/', component: '@/pages/index' },
    { path: '/trade', component: '@/pages/trade' },
    { path: '/futures', component: '@/pages/futures' },
    { path: '/bridge', component: '@/pages/bridge' },
    { path: '/assets', component: '@/pages/assets' },
    { path: '/orders', component: '@/pages/orders' },
    { path: '/solana', component: '@/pages/solana' },
    { path: '/tron', component: '@/pages/tron' },
    { path: '/auth/callback', component: '@/pages/auth-callback' },
  ],
  title: 'Youtiao CEX',
});
