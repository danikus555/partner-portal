# Branding

The portal reads the organisation's name, logos, icons, colours and translations from configuration,
not from code. This folder holds the files for Tallinn University; another organisation replaces it.

| File | Used for |
|---|---|
| `logo-light.png` | header logo on light backgrounds (`ORG_LOGO=/branding/logo-light.png`) |
| `logo-dark.png` | header logo in dark mode (`ORG_LOGO_DARK=/branding/logo-dark.png`) |
| `favicon.ico`, `favicon-32.png`, `apple-touch-icon.png` | browser tab and home-screen icons |
| `theme.css` | colours and fonts (below) |
| `i18n/et.json` | Estonian UI texts (below) |

Set in `.env` (or the container environment):

* `ORG_NAME` – full name, e.g. `Tallinn University`
* `ORG_SHORT_NAME` – short name used in sentences, e.g. `TLÜ`
* `ORG_LOGO`, `ORG_LOGO_DARK` – logo URLs (empty for no logo; without a dark one the light logo is used in both themes)
* `UI_LANGUAGES`, `UI_DEFAULT_LANGUAGE` – e.g. `et,en` and `et`

`docker compose` mounts this folder into the frontend container read-only, so new files need only a
container restart (and a browser reload).

## Translations

The UI is written in English; `i18n/<lang>.json` maps each English text to its translation:

```json
{ "Partners": "Partnerid", "Sign in with your {org} account": "Logi sisse oma {org} kontoga" }
```

Keep the `{placeholders}`. A text missing from the file is shown in English, so the UI never shows
an empty label. `npm test` in `frontend/` lists any UI text that has no Estonian entry.

## Colours and fonts

`theme.css` holds the colour and font variables (`--accent`, `--bg`, `--text`, `--heading-font`, …)
for the light and dark themes. The one here follows the Tallinn University visual identity. The UI
loads it after its own styles, so anything set here wins; change the file and reload the page.
Keep text contrast at 4.5:1 and borders at 3:1 (WCAG 2.1 AA); `npm test` in `frontend/` checks it.
