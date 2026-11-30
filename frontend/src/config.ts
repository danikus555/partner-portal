export interface PortalConfig {
  oidcAuthority: string
  oidcClientId: string
  oidcScope: string
  apiBaseUrl: string
  /** Organisation shown in the UI, e.g. "Tallinn University". */
  orgName: string
  /** Short name used in sentences, e.g. "TLÜ". */
  orgShortName: string
  /** Logo from the branding folder (served at /branding/). Empty for no logo. */
  logoUrl: string
}

declare global {
  interface Window {
    __PORTAL_CONFIG__?: Partial<PortalConfig>
  }
}

/** Runtime configuration (public/config.js), so one image works with Keycloak locally and Entra ID later. */
export const config: PortalConfig = {
  oidcAuthority: 'http://localhost:8081/realms/tlu',
  oidcClientId: 'partner-portal-ui',
  oidcScope: 'openid profile',
  apiBaseUrl: '',
  orgName: 'Tallinn University',
  orgShortName: 'TLÜ',
  logoUrl: '/branding/logo.svg',
  ...(typeof window !== 'undefined' ? window.__PORTAL_CONFIG__ : {}),
}
