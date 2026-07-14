# Nadeshiko

Nadeshiko is a Discord bot written in Kotlin on top of [Kord](https://github.com/kordlib/kord), a coroutine-based
Discord API wrapper. It ships with a music module (via Lavalink), a web admin dashboard (Ktor + Angular), and
Discord-webhook activity logging that admins can configure at runtime.

## Features

- **Slash commands**
  - `/ping` — check if the bot is alive
  - `/help` — list all available commands
  - `/play`, `/pause`, `/skip`, `/stop`, `/queue`, `/nowplaying`, `/disconnect` — music playback (Lavalink-backed)
- **Music module** — queueing, pause/resume, skip, auto-disconnect from empty voice channels, and live session info,
  all backed by a [Lavalink](https://github.com/lavalink-devs/Lavalink) node.
- **Web dashboard** — Discord OAuth2 login, live bot stats over a WebSocket, per-server and per-command enable/disable
  toggles, user bans, and global music control.
- **Webhook activity logging** — command usage, command errors, server join/leave, bot status, music events,
  moderation actions, and admin actions can each be posted to a Discord webhook, with every category individually
  toggleable from the dashboard.
- **Persistent settings** — every dashboard toggle (music on/off, per-command and per-server enable/disable, bans,
  log webhook, log category toggles) is stored in a local SQLite database, so nothing resets on restart.

## Requirements

- Java 21 (JDK)
- A running [Lavalink](https://github.com/lavalink-devs/Lavalink) server (required for the music module) — see
  [Running with Docker](#running-with-docker) below for the easiest way to get one
- A Discord application/bot (token, client ID, client secret) from the
  [Discord Developer Portal](https://discord.com/developers/applications)
- Node.js + npm — only needed if you want to build the dashboard's Angular frontend yourself

## Configuration

Copy `local.example.yaml` to `local.yaml` (gitignored) and fill in real values:

```yaml
nadeshiko:
  enabled: true
  token: YOUR_BOT_TOKEN
  permissions: 4504011981286464
  clientId: YOUR_CLIENT_ID
  clientSecret: YOUR_CLIENT_SECRET

  music:
    enabled: true
    lavalink:
      host: "ws://localhost:2333"
      password: "youshallnotpass"

  dashboard:
    enabled: true
    port: 8080
    sessionSecret: "change-me-to-something-random-32ch"
    redirectUri: "http://localhost:8080/auth/callback"
    authorizedUserIds:
      - "your-discord-user-id-here"

  database:
    path: "nadeshiko.db"
```

- `permissions` / `clientId` are used to build the bot's invite link.
- `music.enabled` toggles the entire music module (and its commands) off at startup if you don't have a Lavalink
  server available.
- `dashboard.enabled` toggles the embedded web dashboard off entirely.
- `dashboard.authorizedUserIds` is a list of Discord user IDs granted admin access in the dashboard (server toggles,
  bans, webhook/log settings). Any Discord user can still log in, but only these IDs get admin controls.
- `database.path` is where the SQLite file backing all dashboard settings is created, relative to the working
  directory (defaults to `nadeshiko.db` if omitted).
- `ConfigProvider` loads `local.yaml` from the working directory at startup — run the bot from the repo root, or copy
  `local.yaml` next to wherever the jar/IDE run configuration executes from.

## Building and running

### Backend (the bot itself)

```bash
# Build
./gradlew build

# Run
./gradlew run
```

You can also run it directly from your IDE (`main.kt`'s `main()` function), or via the IDE's Gradle run
configuration for `run`.

### Dashboard frontend (optional, only if you're changing the dashboard UI)

The dashboard's Angular app builds into `src/main/resources/static`, which the Ktor server serves directly — the
built output is checked into the repo, so you don't need Node.js just to run the bot. Only rebuild it if you're
modifying the dashboard:

```bash
cd dashboard-ui
npm install
npm run build
```

This regenerates the static assets under `src/main/resources/static`. Re-run `./gradlew build` afterwards to package
the updated assets with the bot.

### Tests

```bash
# Run all tests
./gradlew test

# Run a single test class
./gradlew test --tests "FullyQualifiedClassName"
```

## Running with Docker

`docker-compose.yml` runs the whole stack — the bot and a Lavalink node — without installing Java, Gradle, or
Lavalink yourself:

```bash
cp local.example.yaml local.yaml   # then fill in your token/clientId/clientSecret
docker compose up --build
```

Before starting, edit `local.yaml` for the container environment:

- `music.lavalink.host` must be `ws://lavalink:2333` (the Lavalink service name from `docker-compose.yml`), not
  `ws://localhost:2333`.
- `database.path` should be `data/nadeshiko.db`, so the SQLite file lands in the persisted `nadeshiko-data` volume
  instead of the container's writable layer (which is wiped whenever the container is recreated).

Both of these are called out as inline comments in `local.example.yaml`.

The `lavalink` service is preconfigured (`lavalink/application.yml`) with the
[youtube-source plugin](https://github.com/lavalink-devs/youtube-source), matching the version Nadeshiko's own
`music/YoutubePlugin.kt` expects — if you ever bump one, bump the other to match. Its password there
(`youshallnotpass`) must match `music.lavalink.password` in your `local.yaml`.

The dashboard is reachable at `http://localhost:8080` once both containers are up. `docker compose logs -f nadeshiko`
follows the bot's logs.

## Project layout

```
src/main/kotlin/
  NadeshikoBase.kt        # Bot lifecycle: config load -> Kord setup -> login -> ready
  main.kt                 # NadeshikoBot: wires commands, registries, and event handlers
  command/                # Slash command interface, registry, and command implementations
  music/                  # Lavalink-backed music module and per-guild playback state
  dashboard/               # Ktor web dashboard: routes, OAuth2, registries, webhook logging
  storage/                 # SQLite (Exposed) schema + connection bootstrap for persisted settings
  config/                  # local.yaml loading (Jackson/YAML -> NadeshikoConfig)
  util/                    # Small shared helpers (Try, rate limiting)
dashboard-ui/               # Angular source for the web dashboard (builds into src/main/resources/static)
```
