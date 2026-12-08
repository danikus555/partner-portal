import { useEffect, useState } from 'react'
import { t } from '../i18n'

export type Theme = 'auto' | 'light' | 'dark'
const KEY = 'portal-theme'

export function storedTheme(): Theme {
  try {
    const value = window.localStorage.getItem(KEY)
    return value === 'light' || value === 'dark' ? value : 'auto'
  } catch {
    return 'auto'
  }
}

/** Sets data-theme on <html>; "auto" follows the operating system setting. */
export function applyTheme(theme: Theme) {
  const root = document.documentElement
  if (theme === 'auto') root.removeAttribute('data-theme')
  else root.setAttribute('data-theme', theme)
}

/** Light, dark or automatic colours. Both themes meet WCAG 2.1 AA contrast (4.5:1 for text). */
export function ThemeSwitch() {
  const [theme, setTheme] = useState<Theme>(storedTheme)

  useEffect(() => {
    applyTheme(theme)
    try {
      if (theme === 'auto') window.localStorage.removeItem(KEY)
      else window.localStorage.setItem(KEY, theme)
    } catch {
      // the choice then lasts for this page only
    }
  }, [theme])

  return (
    <label className="theme-switch">
      <span>{t('Colours')}</span>
      <select value={theme} onChange={(e) => setTheme(e.target.value as Theme)}>
        <option value="auto">{t('Automatic')}</option>
        <option value="light">{t('Light')}</option>
        <option value="dark">{t('Dark')}</option>
      </select>
    </label>
  )
}
