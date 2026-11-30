export interface PortalConfig {
  oidcAuthority: string
  oidcClientId: string
  oidcScope: string
  apiBaseUrl: string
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
  ...(typeof window !== 'undefined' ? window.__PORTAL_CONFIG__ : {}),
}
