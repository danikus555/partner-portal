# Branding

The portal reads the organisation name and logo from configuration, not from code.

* Put the logo file in this folder (SVG or PNG). It is served at `/branding/<file>`.
* Set in `.env` (or the container environment):
  * `ORG_NAME` – full name, e.g. `Tallinn University`
  * `ORG_SHORT_NAME` – short name used in sentences, e.g. `TLÜ`
  * `ORG_LOGO` – logo URL, default `/branding/logo.svg` (empty for no logo)

`docker compose` mounts this folder into the frontend container read-only, so a new logo
needs only a container restart. The `logo.svg` here is a neutral placeholder.

## Colours and fonts

`theme.css` holds the colour and font variables (`--accent`, `--bg`, `--text`, `--heading-font`, …)
for the light and dark themes. The one here follows the Tallinn University visual identity. The UI
loads it after its own styles, so anything set here wins; change the file and reload the page.
Keep text contrast at 4.5:1 and borders at 3:1 (WCAG 2.1 AA); `npm test` in `frontend/` checks it.
