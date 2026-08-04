# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

Nadeshiko is a Discord bot written in Kotlin, built on [Kord](https://github.com/kordlib/kord) (a coroutine-based Kotlin Discord library). It requires Java 21.

## Commands

```bash
# Build
./gradlew build

# Run tests
./gradlew test

# Run a single test class
./gradlew test --tests "FullyQualifiedClassName"
```

There is no `application` plugin configured, so there is no `./gradlew run`. The bot is run directly from the IDE or by configuring the application plugin with `mainClass = "MainKt"`.

### Dashboard UI (`dashboard-ui/`)

The web dashboard is a separate Angular 19 project (standalone components, package manager **bun**, not npm) that is not wired into `./gradlew build` — it must be built independently.

```bash
cd dashboard-ui
bun install
ng serve   # dev server; proxies /api, /auth, /ws to localhost:8080 (see proxy.conf.json)
ng build   # production build
ng test    # Karma/Jasmine unit tests
```

`ng build`'s output path is `../src/main/resources/static` (set in `dashboard-ui/angular.json`), so building the dashboard overwrites the static assets served by `DashboardServer.kt`. There is no separate frontend deployment — the compiled Angular app *is* the bot's web dashboard.

## Configuration

Copy `local.example.yaml` to `local.yaml` and fill in the real values before running. `local.yaml` is gitignored. `ConfigProvider` loads it from the working directory at startup; the nested `nadeshiko:` key maps to `NadeshikoConfig`.

## Architecture

### Bot lifecycle (`NadeshikoBase` → `NadeshikoBot`)

`NadeshikoBase` is the abstract base class that owns the lifecycle:
1. `beforeConfiguration()` — called before config is loaded
2. Config loaded from `local.yaml` via Jackson/YAML into `NadeshikoConfig`
3. `afterConfiguration()` — creates the `Kord` instance, registers a `ReadyEvent` listener, calls `setupHandlers()`, then calls `bot.login()` (suspends forever)
4. `setupHandlers()` — override here to register event listeners before login
5. `afterReady()` — fires once Discord signals the bot is ready; used to register slash commands

`NadeshikoBot` is the concrete implementation. It builds the command list and wires everything together in `afterReady` / `setupHandlers`.

### Slash command system

Commands follow a three-part pattern:

- **`ISlashCommand`** — implement this to create a command. Provide `name`, `description`, optionally override `register(builder)` to declare options/subcommands, and implement `suspend fun execute(bot, interaction)`.
- **`SlashCommandRegistryImpl`** — holds a `Map<String, ISlashCommand>` and implements both `ISlashCommandProvider` (registers commands with Discord) and `ISlashCommandHandler` (routes incoming interactions to the correct command).
- **Registration** — `registerAllGlobal()` pushes every command to Discord globally. `registerForGuild(guildId)` is available for dev/test guild-scoped registration. `NadeshikoConfig` has a `devMode: Boolean` flag (default `false`) that is intended to gate guild-scoped registration; the call site in `NadeshikoBot.afterReady()` is currently commented out.

To add a new command: create a class in `command/commands/` implementing `ISlashCommand`, then add an instance to the `commands` list in `NadeshikoBot`.

### Utilities

- `util/Try.kt` — a simple `sealed class Try<SuccessT, ErrorT>` (Success/Error) with a `guard` extension that either unwraps the value or runs a `Nothing`-returning lambda on error.
- `util/RateLimit.kt` — `Flow<T>.collectRateLimited(delayMs)` collects a flow while inserting a delay between items to stay within Discord's rate limits.

### Dashboard architecture (`dashboard-ui/src/app`)

Three-tier routing (`app.routes.ts`):
- `/` → `LandingComponent` — public, no guard, marketing/login page
- `/dashboard/**` → `DashboardLayoutComponent` (`authGuard`) — regular user view: guild list + per-guild detail, scoped to guilds where the user has Discord `MANAGE_GUILD`
- `/admin/**` → `DashboardLayoutComponent` (`authGuard` + `adminGuard`) — bot-owner-only view: global bot controls, all guilds, webhook/log config, user bans

Both routes share `DashboardLayoutComponent` as a shell (sidenav + toolbar); data scoping between admin and regular users is enforced server-side via `canManageGuild()`, not just by the frontend guard.

**Auth flow**: `AuthService.loadUser$()` hits `/api/me` and caches the result in a `BehaviorSubject`. `authGuard` calls it and redirects unauthenticated users to `/` (not a login route). `adminGuard` checks `auth.isAdmin` synchronously, which is safe only because `authGuard` always runs first in the route config. There is no global HTTP 401 interceptor — guards handle all auth redirects. Logout (`GET /auth/logout`) redirects to `/`.

**Services**: `ApiService` is a thin one-method-per-endpoint wrapper (see `models.ts` for the full request/response catalog). `AuthService`/`GuildService` are `BehaviorSubject`-backed caches populated by explicit `reload()`/`loadUser()` calls. `StatsService` owns a raw `WebSocket` to `/ws/stats` for live bot stats, with manual reconnect-with-backoff rather than an RxJS retry operator.

**Icons**: Font Awesome is bundled locally via `node_modules` (added to `angular.json`'s `build.options.styles`), not loaded from a CDN. Status dots are plain CSS spans, not FA icons — FA `<i>` elements break inside Angular Material list "meta" slots.
