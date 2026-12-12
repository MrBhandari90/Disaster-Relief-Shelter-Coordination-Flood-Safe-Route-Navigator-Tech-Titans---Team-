export default {
  esbuild: { jsx: 'automatic' },
  server: { proxy: { '/api': process.env.RESQ_API || 'http://127.0.0.1:8000' } },
}
