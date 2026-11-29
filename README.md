# Popo

Popo also has a native desktop client: see [`desktop/README.md`](desktop/README.md).
It is a pure Go (no CGO) mygo app that talks to the same MQTT brokers and uses
the same identities and message formats as the web app.

---

# Popo — Deployment Manual (Cloudflare Workers)

Popo is a backend-free, decentralized MQTT-over-WebSocket chat app. It is a
pure static frontend (no build step), served directly by Cloudflare Workers
Static Assets — no Worker code is required.

## How it works

| File | Purpose |
| --- | --- |
| `web/` | Project root for wrangler (config + npm) |
| `web/src/` | The actual web app (`index.html`, `css/`, `js/`, `vendor/`) |
| `web/wrangler.jsonc` | Wrangler config; `assets.directory` points at `./src` |
| `web/src/.assetsignore` | Files never uploaded (metafiles only) |
| `web/package.json` | wrangler dev dependency + `dev`/`deploy` scripts |

Deployment uploads the contents of `web/src/` to Cloudflare Workers Static
Assets and serves them over HTTPS. There is no backend — the app talks
directly to an MQTT broker over `wss://` from the browser.

## Prerequisites

- **Node.js ≥ 18** (tested with 24). If not on PATH, e.g.:
  `export PATH="$HOME/.local/node/bin:$PATH"`
- **npm**
- A **Cloudflare account** (free tier is fine for static assets)

## 1. Install dependencies

Run once from `web/`:

```sh
cd web
npm install
npm approve-scripts esbuild workerd   # approve required postinstall scripts
```

This installs wrangler as a dev dependency (see `npm run deploy`/`dev`).

## 2. Local development

```sh
cd web
npm run dev            # starts wrangler dev on http://localhost:8080
```

Open `http://localhost:8080` in a browser. The app **breaks over `file://`** —
it needs a secure context for `crypto.subtle` (RSA keygen) and IndexedDB —
so always serve it over HTTP(S).

Sanity-check after every change by loading the page and checking the browser
console for JS errors (there is no test suite).

## 3. Log in to Cloudflare

```sh
cd web
npx wrangler login
```

This opens a browser to authorize wrangler with your Cloudflare account.

## 4. Deploy

```sh
cd web
npm run deploy         # runs: wrangler deploy
```

On the first deploy you may be asked to pick an account. wrangler creates a
Worker named `popo` and uploads the assets from `web/src/`.

The app will be live at:

```
https://popo.<your-subdomain>.workers.dev
```

### Dry-run check (before deploying)

```sh
cd web
npx wrangler deploy --dry-run
```

Verifies the config and shows how many asset files will be uploaded.

## 5. Verify the deployment

- Visit the `*.workers.dev` URL (always HTTPS — required by the app).
- Check the network tab / console for the MQTT WebSocket connection to
  `wss://broker.emqx.io:8084/mqtt`.
- Test chat in the `default` room with a second browser.

## Updating

After code changes in `web/src/`, re-deploy:

```sh
cd web
npm run deploy
```

Only changed assets are re-uploaded.

## Rollback

Use the Cloudflare dashboard (**Workers → popo → Deployments**) to roll back
to a previous deployment. Or re-deploy an older git commit with
`npm run deploy`.

## Custom domain (optional)

In the Cloudflare dashboard: **Workers → popo → Settings → Domains & Routes**,
add a custom domain (e.g. `chat.example.com`) and follow the DNS instructions.
HTTPS is set up automatically.

## Troubleshooting

- **`ERR_CERT_AUTHORITY_INVALID` / insecure context issues locally** — make
  sure you open `http://localhost:8080`, not the raw `index.html` file.
- **`npm run deploy` asks to re-select account** — run `npx wrangler whoami`
  to confirm the logged-in account.
- **Deploy succeeds but the page 404s** — make sure `assets.directory` in
  `web/wrangler.jsonc` is `./src` and that `index.html` is at `web/src/index.html`.
- **Unexpected files served** — check `web/src/.assetsignore`; only files
  listed there are excluded from upload.
- **MQTT connection fails in production** — the public broker
  (`wss://broker.emqx.io:8084/mqtt`) can be slow or unavailable; the app
  allows adding custom MQTT servers in Settings.
