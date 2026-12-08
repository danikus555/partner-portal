import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import { config } from './config'

/**
 * UI translations. The English text in the code is the key; /branding/i18n/<lang>.json maps it to
 * the translation, e.g. { "Partners": "Partnerid" }. A missing entry falls back to English, so a
 * new screen never shows an empty label. {org} and {orgName} are filled from the configuration,
 * other {placeholders} from the values given to t().
 */
export type Translations = Record<string, string>

const KEY = 'portal-language'
let current: Translations = {}

const NAMES: Record<string, string> = { en: 'English', et: 'Eesti', fi: 'Suomi', ru: 'Русский', lv: 'Latviešu', lt: 'Lietuvių', de: 'Deutsch' }
export const languageName = (lang: string) => NAMES[lang] ?? lang.toUpperCase()

export function t(text: string, values: Record<string, string | number | undefined> = {}): string {
  const template = current[text] || text
  const all: Record<string, string | number | undefined> = { org: config.orgShortName || config.orgName, orgName: config.orgName, ...values }
  return template.replace(/\{(\w+)\}/g, (match, name: string) => (all[name] === undefined ? match : String(all[name])))
}

/** Only for tests and the provider: the table t() reads from. */
export function setTranslations(table: Translations) {
  current = table
}

export function storedLanguage(): string {
  const offered = config.languages.length ? config.languages : ['en']
  try {
    const saved = window.localStorage.getItem(KEY)
    if (saved && offered.includes(saved)) return saved
  } catch {
    // no storage: use the default
  }
  return offered.includes(config.defaultLanguage) ? config.defaultLanguage : offered[0]
}

/** English needs no file; other languages are fetched from the branding folder. */
async function load(lang: string): Promise<Translations> {
  if (lang === 'en') return {}
  try {
    const response = await fetch(`/branding/i18n/${encodeURIComponent(lang)}.json`, { cache: 'no-cache' })
    if (!response.ok) return {}
    const data: unknown = await response.json()
    if (!data || typeof data !== 'object') return {}
    return Object.fromEntries(Object.entries(data as Record<string, unknown>).filter((e): e is [string, string] => typeof e[1] === 'string'))
  } catch {
    return {}
  }
}

interface I18n {
  language: string
  setLanguage: (lang: string) => void
}

const Context = createContext<I18n>({ language: 'en', setLanguage: () => {} })
export const useI18n = () => useContext(Context)

/** Loads the chosen language before showing the UI, and shows it again in the new language after a switch. */
export function I18nProvider({ children }: { children: ReactNode }) {
  const [language, setLanguage] = useState(storedLanguage)
  const [loaded, setLoaded] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    load(language).then((table) => {
      if (cancelled) return
      setTranslations(table)
      document.documentElement.lang = language
      document.title = t('{org} partner portal').trim()
      try {
        window.localStorage.setItem(KEY, language)
      } catch {
        // the choice then lasts for this page only
      }
      setLoaded(language)
    })
    return () => {
      cancelled = true
    }
  }, [language])

  if (loaded === null) return null
  // the key re-renders every screen in the new language
  return (
    <Context.Provider value={{ language, setLanguage }}>
      <div key={loaded} className="i18n-root">{children}</div>
    </Context.Provider>
  )
}

/** Language buttons in the header (ET | EN); hidden when only one language is configured. */
export function LanguageSwitch() {
  const { language, setLanguage } = useI18n()
  if (config.languages.length < 2) return null
  return (
    <div className="language-switch" role="group" aria-label={t('Language')}>
      {config.languages.map((lang) => (
        <button key={lang} type="button" lang={lang} title={languageName(lang)} aria-pressed={lang === language}
          className={lang === language ? 'active' : 'secondary'} onClick={() => setLanguage(lang)}>
          {lang.toUpperCase()}
        </button>
      ))}
    </div>
  )
}
