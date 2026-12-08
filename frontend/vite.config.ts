/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { readFileSync, existsSync, statSync } from 'node:fs'
import { resolve, sep } from 'node:path'

const CONTENT_TYPES: Record<string, string> = {
  '.svg': 'image/svg+xml', '.css': 'text/css', '.png': 'image/png', '.ico': 'image/x-icon', '.json': 'application/json',
}

/** Local development: serve the repository's branding/ folder at /branding, as nginx does in Docker. */
const branding = {
  name: 'branding',
  configureServer(server: { middlewares: { use: (path: string, fn: (req: { url?: string }, res: { setHeader: (k: string, v: string) => void; end: (b: Buffer) => void }, next: () => void) => void) => void } }) {
    server.middlewares.use('/branding', (req, res, next) => {
      const root = resolve(__dirname, '../branding')
      const file = resolve(root, '.' + decodeURIComponent((req.url ?? '').split('?')[0]))
      // only files inside branding/ (also i18n/<lang>.json), never a path that climbs out of it
      if (!file.startsWith(root + sep) || !existsSync(file) || statSync(file).isDirectory()) return next()
      const type = CONTENT_TYPES[file.slice(file.lastIndexOf('.'))]
      if (type) res.setHeader('Content-Type', type)
      res.end(readFileSync(file))
    })
  },
}

// Where the services run. Defaults to this machine; the ui-dev container points them at the host.
const partnerApi = process.env.PARTNER_API_URL ?? 'http://localhost:8080'
const accountApi = process.env.ACCOUNT_API_URL ?? 'http://localhost:8082'

export default defineConfig({
  plugins: [react(), branding],
  server: {
    port: 5173,
    // file changes made on the host are not always seen inside a container (Windows, macOS)
    watch: process.env.VITE_USE_POLLING === 'true' ? { usePolling: true, interval: 300 } : undefined,
    // local development: the same routing as nginx in Docker
    proxy: {
      '/api/v1/accounts': accountApi,
      '/api/v1/provisioning': accountApi,
      '/api': partnerApi,
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: './src/test-setup.ts',
    // real CSS, so the theme contrast test can read branding/theme.css
    css: true,
  },
})
