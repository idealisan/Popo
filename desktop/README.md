# Popo Desktop (Go)

A native desktop client for Popo written in Go. It is **pure Go with `CGO_ENABLED=0`**
and uses [`mygo`](https://github.com/idealisan/mygo) native UI — no webview, no
JavaScript, no embedded browser.

The client talks to the same public MQTT-over-WebSocket brokers and uses the
same payloads as `web/src/`, so it can chat with the web and Android clients
using the same identity.

## Compatibility with the web app

- MQTT 5.0 over `ws://`/`wss://`, `clean start = false`, 30-day session expiry.
- Default broker `wss://broker.emqx.io:8084/mqtt`; extra servers are configurable.
- Topics: `chat/public/{room}` (QoS 0), `chat/private/{inbox}` (QoS 1),
  `chat/pair/{sha256hex}` (QoS 1), `sys/cards/{cardUuid}` (QoS 1),
  `chat/presence/{inbox}` (LWT) and `test/response`.
- Public messages deliberately omit `senderInbox`; private/pair messages carry
  `senderInbox`, `senderCard`, `senderName`, `senderTag`.
- Identity format is identical to web `popo_profile`: RSA-2048 keys in
  SPKI/PKCS8 PEM, OAEP with SHA-256 for both hash and MGF1, and `tag` = first six
  uppercase hex digits of `SHA256(inboxUuid)`.
- Friend requests follow `CARD_REQUEST → CARD_ACCEPT → CARD_ACK` with a 32-byte
  seed encrypted by RSA-OAEP; the pair topic is `chat/pair/` plus lowercase
  SHA-256 hex of the raw seed bytes.
- Display names resolve in the same order: contact remark/default name →
  people cache → message sender name. Messages are de-duplicated by `msgId`.

## Language

The UI is available in English and Simplified Chinese. Change it under
**Settings → Language**; the choice is saved in `data.json` and applies on the
next frame. All interface strings live in `i18n.go`.

## Data

Identity: a small `profile.json`. Everything else lives in a **pure Go SQLite
database** (`modernc.org/sqlite`, no CGO) with tables for contacts, rooms,
servers, messages, pending messages, friend requests, people cache and meta.
The database filename is derived from the identity's `inboxUuid`
(`popo_<inboxUuid>.db`), so several instances/identities can share one data
directory without mixing data. Existing `data.json` files are migrated on
first open. Data lives in the OS application-data directory
(`~/Library/Application Support/PopoDesktop` on macOS). Settings has
export/import for identity, contacts and a full backup with the same JSON
shape as the web app's `Export All Data`.

## Development

Go 1.27.3 or newer is required.

```sh
cd desktop
CGO_ENABLED=0 go run .
CGO_ENABLED=0 go test ./...
CGO_ENABLED=0 go build ./...
```

The `mygo` module and CLI are pinned to one commit through a `replace`
directive in `go.mod`, so a future upstream release cannot change the GUI API
under this app.

## Building release artifacts

```sh
cd desktop
CGO_ENABLED=0 go tool mygo build -platform darwin/arm64 -o build
CGO_ENABLED=0 go tool mygo build -platform linux/amd64 -o build
CGO_ENABLED=0 go tool mygo build -platform windows/amd64 -o build
```

macOS builds produce a `.app` bundle; other platforms produce an executable
plus their install/packaging files. `.github/workflows/desktop-release.yml`
builds all six targets (macOS, Linux, Windows × amd64, arm64) and attaches the
archives to a GitHub Release.

Always package with `go tool mygo build` on Windows: mygo adds
`-H=windowsgui`, so the EXE starts without opening a console window. A plain
`go build` would produce a console subsystem binary; if you must use it, pass
`-ldflags "-H=windowsgui"` explicitly.
