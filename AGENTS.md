# AGENTS.md

Popo — a backend-free, decentralized MQTT-over-WebSocket chat app. Everything lives in `web/`; the two root `.md` files are spec/transcript docs (in Chinese; the user communicates in Chinese, app UI is English). A native Android version lives in `android/` (Kotlin + Jetpack Compose), mirroring the web app.

## Android (android/)
- 原生 Kotlin + Jetpack Compose，镜像 web 版功能（公开房间 / 私聊 / 联系人 / 名片交换 / MQTT）。栈：JDK 17、Gradle 8.5、AGP 8.2.2、Kotlin 1.9.22 + compose-compiler 1.5.8、Room 2.6.1 (KSP)、Paho v5 (`org.eclipse.paho.mqttv5.client:1.2.5`)、ZXing core 3.5.3。minSdk 26 / target 34。
- 无测试、无 lint；验证方式是本地编译 APK + GitHub Actions 产物人工安装检查。
- **本机是 arm64 服务器**：Google 的 `aapt2` 只有 x86_64，编译必须用 `android/tmp/arm64-bt/aapt2`（Commit451/android-arm-build-tools 的 arm64 版本），通过 `android/tmp/gradle-home/gradle.properties` 里的 `android.aapt2FromMavenOverride` 生效。工具链全部在项目内 `android/tmp/`（已被 .gitignore 排除），编译命令：
  ```
  cd android && export JAVA_HOME="$PWD/tmp/jdk-17.0.9+9" && export PATH="$JAVA_HOME/bin:$PATH" \
    && export GRADLE_USER_HOME="$PWD/tmp/gradle-home" \
    && ./gradlew :app:assembleDebug   # 或 assembleRelease
  ```
- 结构：`app/src/main/java/com/popo/chat/` 下 `data/`（Room + SharedPreferences）、`identity/`（RSA-OAEP/指纹）、`mqtt/`（MqttManager + CardExchange）、`util/`（导出/分享）、`ui/`（AppViewModel 控制器 + Compose 界面）。
- MQTT 协议不变式与 web 版一致（见下），但注意：Android 端会持久化 session、支持离线队列（`pendingMessages`）。
- 发布签名：`android/popo-release.keystore`（别名 popo，密码在 `android/keystore.properties`）——**有意提交到仓库**（用户选择），Release 签名稳定、CI 无需 secrets。`keystore.properties` 缺失时 release 回退用 debug 签名。
- 部署：GitHub Actions `.github/workflows/android-release.yml`，**仅在 Release 发布（published）时**构建 `assembleRelease` 并把 APK 附到该 Release；push/PR 从不触发。


## Desktop (desktop/)
- 纯 Go、无 CGO（`CGO_ENABLED=0`）的原生桌面客户端，GUI 用 mygo native UI（不用 webview/JS）。go.mod 通过 `replace` 把 mygo 库和 CLI 都锚定到同一个 commit，升级前不要改这行。
- 与 web 版互通：MQTT 5 over WSS、同样的 topic/QoS/payload、同样的 RSA-OAEP 身份格式、名片交换状态机与显示名解析链。改动协议前先核对 `web/src/js/*.js`。
- 数据存 OS 应用数据目录的 `profile.json` + `data.json`；不要写进仓库。
- 验证方式：`cd desktop && CGO_ENABLED=0 go test ./... && CGO_ENABLED=0 go build ./...`。打包必须用 `go tool mygo build`：它在 Windows 自动加 `-H=windowsgui`，避免弹出控制台窗口；裸 `go build` 做不到。CI 见 `.github/workflows/desktop-release.yml`（Release 发布或手动触发，产 3 系统 × 2 架构共 6 个包）。
- 本机网络直连外部服务不稳时，按当时的网络环境设置代理环境变量后再执行联网命令。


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
