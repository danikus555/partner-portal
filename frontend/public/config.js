// Local development values (they mirror .env.example). In Docker this file is generated at container start from environment variables.
window.__PORTAL_CONFIG__ = {
  oidcAuthority: 'http://localhost:8081/realms/tlu',
  oidcClientId: 'partner-portal-ui',
  oidcScope: 'openid profile',
  apiBaseUrl: '',
  orgName: 'Tallinn University',
  orgShortName: 'TLÜ',
  logoUrl: '/branding/logo-light.png',
  logoDarkUrl: '/branding/logo-dark.png',
  languages: ['et', 'en'],
  defaultLanguage: 'et',
  serviceSystems: 'ois:ÕIS,moodle:Moodle,virosoft:Virosoft',
  namedAccountTemplate: '{firstName}.{lastName}@tlu.ee',
  serviceAccountTemplates: { TEST: '{system}.test.{partner}@tlu.ee', LIVE: '{system}.{partner}@tlu.ee' },
}
