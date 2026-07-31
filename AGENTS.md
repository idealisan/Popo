# AGENTS.md

Popo — a backend-free, decentralized MQTT-over-WebSocket chat app. Everything lives in `web/`; the two root `.md` files are spec/transcript docs (in Chinese; the user communicates in Chinese, app UI is English).

## Runtime & verification
- Pure static frontend: **no build step, no tests, no linter, no CI**. Verification is manual browser testing. `package.json` exists only for wrangler (Cloudflare Workers deployment).
- Node is installed locally at `~/.local/node/bin` (add to PATH). `npm install` from `web/` installs wrangler; the esbuild/workerd postinstall scripts must be approved (`npm approve-scripts esbuild workerd`).
- Serve `web/` over HTTP: `python3 -m http.server 8888` (run from `web/src/`) or `npm run dev` (wrangler, serves `http://localhost:8080`). The app **breaks over `file://`**: it needs a secure context for `crypto.subtle` (RSA keygen) and IndexedDB — use `http://localhost` or HTTPS.
- No verification commands exist; after changes, sanity-check by loading the page in a browser (check console for JS errors).

## Deployment (Cloudflare Workers)
- Static assets only (no worker code). Source lives in `web/src/` (`index.html`, `css/`, `js/`, `vendor/`). Config: `web/wrangler.jsonc` (`assets.directory` = `./src`); `web/src/.assetsignore` excludes metafiles from upload.
- Deploy: `npm run deploy` (i.e. `wrangler deploy`) from `web/`. Requires `wrangler login` + account selection. Local preview: `npm run dev` (serves `http://localhost:8787`). Dry-run check: `npx wrangler deploy --dry-run`.

## Code structure
- Plain `<script>` tags in `web/src/index.html` (NOT ES modules). **Load order is required**: `identity.js → contacts.js → chat-store.js → mqtt-manager.js → card-exchange.js → app.js`. New files must be plain scripts exposing globals on `window` and be inserted before `app.js`.
- Key globals: `STORAGE_KEYS` (identity.js), `ContactsManager` + `PeopleCache` (contacts.js), `ChatStore` (chat-store.js), `MQTT_CONFIG` + `MQTTManager` (mqtt-manager.js), `CardExchangeManager` (card-exchange.js), `app` (app.js).
- `app.js` is the controller; `index.html` calls it via inline `onclick="app.x()"`. Init order in `App.init()`: `identity.init()` → `chatStore.init()` → `mqtt.setProfile()` → `new CardExchangeManager()` → listeners → `mqtt.connect()`.

## MQTT invariants (keep consistent)
- Default broker `wss://broker.emqx.io:8084/mqtt`; MQTT 5.0 (`protocolVersion: 5`), `clean: false` (persistent session for offline delivery).
- Topics: `chat/public/{roomId}`, `chat/private/{inboxUuid}`, `chat/pair/{sha256seed}`, `chat/presence/{inboxUuid}`, `sys/cards/{cardUuid}`, `test/response`.
- Room subscribe/unsubscribe must always prefix `chat/public/` around the room id (a historical bug subscribed to the bare `default`).
- Public messages deliberately omit `senderInbox` (privacy); private/pair messages include both `senderInbox` and `senderCard`. Self-message detection in public chat uses `senderCard === profile.cardUuid`.
- QoS: public chat QoS 0; private/pair/card sys QoS 1.

## Identity model
- Three identifiers: `inboxUuid` (DM routing, private), `cardUuid` (public identity), fingerprint `tag` = first 6 hex of SHA-256(inboxUuid), uppercase.
- Nickname rules (validate before save): 2–20 chars, forbid `<>&"'/\`.

## Display-name resolution & rename propagation
- Order: contact by `cardUuid` (remark/defaultName) → `PeopleCache` (updated on every incoming message) → stored `msg.senderName`. This is how nickname changes propagate to old messages — do not break this chain.

## Friend/card exchange
- Protocol: `CARD_REQUEST` → `CARD_ACCEPT` (32-byte seed encrypted with requester RSA-OAEP pubkey) → `CARD_ACK` on derived `chat/pair/{sha256(seed)}`. Requests **without `fromPubKey` are silently dropped** (both sides need browser RSA keys).

## Storage
- localStorage keys: `popo_profile`, `popo_contacts`, `popo_rooms`, `popo_unread`, `popo_people_cache`, `popo_mqtt_servers`.
- IndexedDB DB `PopoChatDB` v1, stores: `messages` (keyPath `msgId`, indexes `conversation`/`timestamp`), `pendingMessages` (offline queue). Bumping the DB version requires migration in `onupgradeneeded`.

## Style / security
- All dynamic HTML must pass through `escapeHtml`/`escapeAttr`; never inline user data into `onclick`/innerHTML (historical XSS fix). Prefer event delegation + `data-*` attributes.
