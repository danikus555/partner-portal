export interface PortalConfig {
  oidcAuthority: string
  oidcClientId: string
  oidcScope: string
  apiBaseUrl: string
  /** Organisation shown in the UI, e.g. "Tallinn University". */
  orgName: string
  /** Short name used in sentences, e.g. "TLÜ". */
  orgShortName: string
  /** Logo for light backgrounds, from the branding folder (served at /branding/). Empty for no logo. */
  logoUrl: string
  /** Logo for dark backgrounds. Empty to use logoUrl in both themes. */
  logoDarkUrl: string
  /** UI languages offered in the header, e.g. ["et", "en"]. Translations are in /branding/i18n/<lang>.json. */
  languages: string[]
  /** Language used until the user picks one. */
  defaultLanguage: string
  /** Systems a service account can be requested for, as "slug:Label" pairs, e.g. "ois:ÕIS,moodle:Moodle". */
  serviceSystems: string
  /** How a named account is named, e.g. "{firstName}.{lastName}@tlu.ee" (shown as a hint only). */
  namedAccountTemplate: string
  /** How a service account is named for each system environment, e.g. TEST: "{system}.test.{partner}@tlu.ee" (hint only). */
  serviceAccountTemplates: Partial<Record<'TEST' | 'LIVE', string>>
}

declare global {
  interface Window {
    __PORTAL_CONFIG__?: Partial<PortalConfig>
  }
}

/**
 * Runtime configuration (public/config.js), so one image works for any organisation and environment.
 * The defaults here are neutral; the organisation's values come from .env and the branding folder.
 */
export const config: PortalConfig = {
  oidcAuthority: 'http://localhost:8081/realms/tlu',
  oidcClientId: 'partner-portal-ui',
  oidcScope: 'openid profile',
  apiBaseUrl: '',
  orgName: 'Partner portal',
  orgShortName: '',
  logoUrl: '',
  logoDarkUrl: '',
  languages: ['en'],
  defaultLanguage: 'en',
  serviceSystems: '',
  namedAccountTemplate: '',
  serviceAccountTemplates: {},
  ...(typeof window !== 'undefined' ? window.__PORTAL_CONFIG__ : {}),
}

export interface ServiceSystemOption {
  value: string
  label: string
}

/** "ois:ÕIS,moodle:Moodle" -> [{ value: 'ois', label: 'ÕIS' }, …]; a bare slug is its own label. */
export function parseServiceSystems(text: string): ServiceSystemOption[] {
  return text
    .split(',')
    .map((pair) => pair.trim())
    .filter(Boolean)
    .map((pair) => {
      const [value, ...label] = pair.split(':')
      return { value: value.trim().toLowerCase(), label: label.join(':').trim() || value.trim() }
    })
    .filter((o) => /^[a-z0-9-]{1,32}$/.test(o.value))
}
