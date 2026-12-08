import theme from '../../branding/theme.css?raw'

/** WCAG 2.1 contrast ratio of two #rrggbb colours. */
function contrast(a: string, b: string): number {
  const luminance = (hex: string) => {
    const [r, g, bl] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
      .map((c) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))
    return 0.2126 * r + 0.7152 * g + 0.0722 * bl
  }
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x)
  return (hi + 0.05) / (lo + 0.05)
}

/** The variables of each palette block in branding/theme.css, in order: light, dark (system), dark (chosen). */
function palettes(): Record<string, string>[] {
  const css = theme.replace(/\/\*[\s\S]*?\*\//g, '')
  return [...css.matchAll(/\{([^{}]*--bg[^{}]*)\}/g)].map(([, body]) =>
    Object.fromEntries([...body.matchAll(/--([\w-]+):\s*(#[0-9a-fA-F]{6})/g)].map(([, k, v]) => [k, v])))
}


describe('TLÜ theme (branding/theme.css)', () => {
  const all = palettes()

  it('has a light and two dark palettes', () => {
    expect(all).toHaveLength(3)
  })

  it.each(all.map((p, i) => [['light', 'dark (system)', 'dark (chosen)'][i], p] as const))('%s palette meets WCAG 2.1 AA', (_, p) => {
    for (const background of [p.bg, p.surface]) {
      for (const text of [p.text, p.muted, p.accent, p.danger, p.ok, p.warn]) expect(contrast(text, background)).toBeGreaterThanOrEqual(4.5)
      for (const ui of [p.border, p.focus]) expect(contrast(ui, background)).toBeGreaterThanOrEqual(3)
    }
    expect(contrast(p['accent-text'], p.accent)).toBeGreaterThanOrEqual(4.5)
    expect(contrast(p['button-text'], p['button-bg'])).toBeGreaterThanOrEqual(4.5)
    expect(contrast(p['button-border'], p.surface)).toBeGreaterThanOrEqual(3)
  })

  it('dark mode has black buttons with white text on TLÜ dark grey', () => {
    for (const dark of all.slice(1)) {
      expect(dark['button-bg']).toBe('#000000')
      expect(dark['button-text']).toBe('#ffffff')
      expect(dark.surface).toBe('#3c4445')
    }
  })

  it('uses the TLÜ design red', () => {
    expect(all[0].accent.toLowerCase()).toBe('#d0043c')
  })
})
