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
