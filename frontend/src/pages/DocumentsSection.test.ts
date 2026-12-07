import { isWebLink } from './DocumentsSection'

describe('WebDesktop link (same rule as the backend)', () => {
  it.each(['', 'https://webdesktop.example.ee/doc/145', 'http://wd.local/x?id=1'])('accepts "%s"', (v) => {
    expect(isWebLink(v)).toBe(true)
  })
  it.each(['javascript:alert(1)', 'webdesktop/doc/1', 'ftp://host/doc'])('rejects "%s"', (v) => {
    expect(isWebLink(v)).toBe(false)
  })
})
