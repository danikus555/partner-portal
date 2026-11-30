/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { readFileSync, existsSync } from 'node:fs'
import { resolve, basename } from 'node:path'

/** Local development: serve the repository's branding/ folder at /branding, as nginx does in Docker. */
const branding = {
  name: 'branding',
  configureServer(server: { middlewares: { use: (path: string, fn: (req: { url?: string }, res: { setHeader: (k: string, v: string) => void; end: (b: Buffer) => void }, next: () => void) => void) => void } }) {
    server.middlewares.use('/branding', (req, res, next) => {
      const file = resolve(__dirname, '../branding', basename(req.url ?? ''))
      if (!existsSync(file)) return next()
      if (file.endsWith('.svg')) res.setHeader('Content-Type', 'image/svg+xml')
      res.end(readFileSync(file))
    })
  },
}

export default defineConfig({
  plugins: [react(), branding],
  server: {
    port: 5173,
    // local development: the same routing as nginx in Docker
    proxy: {
      '/api/v1/accounts': 'http://localhost:8082',
      '/api/v1/provisioning': 'http://localhost:8082',
      '/api': 'http://localhost:8080',
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: './src/test-setup.ts',
  },
})
