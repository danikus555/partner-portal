# Branding

The portal reads the organisation name and logo from configuration, not from code.

* Put the logo file in this folder (SVG or PNG). It is served at `/branding/<file>`.
* Set in `.env` (or the container environment):
  * `ORG_NAME` – full name, e.g. `Tallinn University`
  * `ORG_SHORT_NAME` – short name used in sentences, e.g. `TLÜ`
  * `ORG_LOGO` – logo URL, default `/branding/logo.svg` (empty for no logo)

`docker compose` mounts this folder into the frontend container read-only, so a new logo
needs only a container restart. The `logo.svg` here is a neutral placeholder.
