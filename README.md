# Moderation-Plus

Moderation-Plus is a Paper plugin that combines in-game moderation, Discord workflows, and a web dashboard in one maintainable feature-based project.

It is designed for Minecraft servers that want a central moderation toolkit: punishments, chat moderation, vanish, staff mode, Discord account linking, ticket workflows, and a browser dashboard all use the same plugin database.

## Features

- **Punishments:** bans, temporary bans, kicks, mutes, warnings, default reasons, custom reasons, and configurable escalation per reason type.
- **Punishment UI:** `/punish <player>` opens a moderation menu with reason selection and custom punishment input.
- **Chat moderation:** moderator-only `[X]` delete and `[TP]` teleport buttons. Chat deletion uses Paper's native signed-message deletion, so regular players do not receive a blank-line chat reset. Moderators retain the original message as evidence.
- **Mute system:** text mute support, blocked private-message commands, and optional Simple Voice Chat integration when that plugin is installed.
- **Vanish:** hides vanished staff from regular players, blocks unintended interactions, protects plugin-originated chat visibility, and keeps normal block/inventory changes server-authoritative.
- **Admin Mode:** saves and restores a player's normal state while they moderate.
- **Persistent mode status:** one permanent boss bar for Admin Mode, Vanish, or their combined state.
- **Maintenance mode:** blocks regular players while allowing staff, with configurable maintenance and normal server-list MOTDs.
- **Account linking:** Discord `/link` creates a one-time code; Minecraft `/link <code>` links the accounts securely.
- **Dashboard permissions:** linked accounts can be granted or revoked dashboard access with `/setup webpermission`.
- **Discord bot:** ticket setup, ticket interactions, whitelist workflow support, and account linking.
- **Web dashboard:** embedded HTTP server, Discord OAuth login, session management, player data, inventories, and moderation actions.
- **Other staff tools:** inventory inspection, whitelist management, chat teleportation, and configurable language files.

## Requirements

- Paper server compatible with the project's Paper API target (`1.21.3-R0.1-SNAPSHOT`).
- Java 21 or newer for building and running the plugin.
- A Discord application and bot only when Discord features or the web dashboard OAuth login are required.
- Optional: [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat) for voice mute support.
- Optional: Vault for permission/chat-prefix integration.

## Installation

1. Build the plugin:

   ```powershell
   .\gradlew.bat build
   ```

2. Copy the generated `build/libs/Moderation-Plus-<version>.jar` into the server's `plugins` directory.
3. Start the server once to create the configuration and database.
4. Configure `plugins/Moderation-Plus/config.yml`.
5. Restart the server completely. Avoid hot-reloading plugins.

The default database is SQLite and is stored in the plugin data folder. MySQL can be enabled in `config.yml`.

## Configuration

### Discord bot

Set these values before starting the bot:

```yml
discord:
  bot-token: "YOUR_BOT_TOKEN"
  guild-id: "YOUR_DISCORD_SERVER_ID"
  whitelist-channel: "YOUR_WHITELIST_CHANNEL_ID"
```

Never send a bot token through an in-game command. Commands are often recorded in server logs.

### Web dashboard OAuth

```yml
web:
  port: 8080
  discord:
    client-id: "YOUR_DISCORD_APPLICATION_ID"
    client-secret: "YOUR_DISCORD_OAUTH_CLIENT_SECRET"
    redirect-uri: "https://panel.example.com/api/auth/callback"
```

The redirect URI must exactly match an entry in the Discord Developer Portal under **OAuth2 → Redirects**. After modifying web settings, run `/setup web restart`.

### Mode status boss bar

```yml
mode-status-bossbar:
  enabled: true
  adminmode-title: "&4&lADMINMODE ACTIVE"
  vanish-title: "&5&lVANISH ACTIVE &7– You are invisible"
  combined-title: "&4&lADMINMODE &8+ &5&lVANISH &7active"
```

### Maintenance mode

Configure the messages in `maintenance` in `config.yml`. Use `\\n` for a second MOTD line and `&` colour codes. Staff with `dmb.maintenance.bypass` (and OPs) can still join while the mode is enabled.

When a timed maintenance window starts, remaining staff receive a countdown boss bar containing its reason and remaining time. A note-block signal plays at activation.

For planned maintenance, all online players see a pre-start countdown boss bar. The server announces the remaining time with the same signal at 10, 5, 3, and 1 minute, then every second from 10 seconds onward.

| Command | Description |
| --- | --- |
| `/maintenance on [duration] [reason]` | Enable maintenance now, optionally for e.g. `30m`, `2h`, or `1d12h`, with a reason. |
| `/maintenance schedule <start-in> [duration] [reason]` | Plan a maintenance window, e.g. `/maintenance schedule 10m 2h Update`. |
| `/maintenance off` | Disable it and restore the configured normal MOTD. |
| `/maintenance add <player> [duration]` | Allow a player to join during maintenance, permanently or temporarily. |
| `/maintenance remove <player>` | Remove a maintenance bypass. |
| `/maintenance motd <message>` | Set the maintenance MOTD. |
| `/maintenance normalmotd <message>` | Set the normal MOTD. |

### Punishment escalation

The `punishment.escalation` section controls repeated-offence actions and durations independently for `WARN`, `MUTE`, `KICK`, and `BAN`. Default reasons are inserted safely on startup without overwriting existing reasons.

## Commands

### Moderation

| Command | Description |
| --- | --- |
| `/ban <player> <duration> <reason>` | Ban a player. |
| `/unban <player>` | Revoke a ban. |
| `/kick <player> <reason>` | Kick a player. |
| `/mute <player> <duration> <reason>` | Mute a player. |
| `/unmute <player>` | Remove a mute. |
| `/warn <player> <reason>` | Warn a player. |
| `/punish <player>` | Open the punishment menu. |
| `/punishment ...` | Manage punishment definitions. |
| `/chatdelete <message-id>` | Delete a moderated chat message. |
| `/chattp <player>` | Teleport to a chat sender. |
| `/vanish` | Toggle vanish. |
| `/adminmode` | Toggle Admin Mode. |
| `/invsee <player>` | Inspect an inventory. |
| `/whitelist ...` | Manage the whitelist. |

### Account linking

1. Run `/link` in Discord.
2. The bot replies with a private one-time code.
3. In Minecraft, run:

   ```text
   /link <code>
   ```

Codes expire after ten minutes and can only be used once.

### Setup and dashboard administration

`/setup` is the central configuration command. The obsolete `/dmb` command is not available.

| Command | Description |
| --- | --- |
| `/setup` or `/setup status` | Display service and configuration status. |
| `/setup discord start` | Start the configured Discord bot. |
| `/setup discord restart` | Restart the Discord bot. |
| `/setup discord guild <id>` | Save a Discord server ID. |
| `/setup discord channel <id>` | Save the whitelist channel ID. |
| `/setup web start|stop|restart` | Control the embedded web server. |
| `/setup web port <1-65535>` | Save a web port and restart the web server. |
| `/setup web client-id <id>` | Save the Discord OAuth client ID. |
| `/setup web redirect <url>` | Save the Discord OAuth redirect URL. |
| `/setup webpermission grant <player>` | Grant dashboard access to a linked player. |
| `/setup webpermission remove <player>` | Revoke dashboard access. |

## Permissions

The main permission is `dmb.admin`. Granular permissions include:

| Permission | Purpose |
| --- | --- |
| `dmb.setup` | Full `/setup` access. |
| `dmb.webpermission` | Grant or revoke dashboard access. |
| `dmb.link` | Use the Minecraft `/link` command. |
| `dmb.chat.moderate` | See chat moderation buttons and use chat moderation commands. |
| `dmb.vanish` / `dmb.vanish.see` | Use Vanish / see vanished staff. |
| `dmb.adminmode` | Use Admin Mode. |
| `dmb.maintenance` | Enable or configure maintenance mode and MOTDs. |
| `dmb.maintenance.bypass` | Join while maintenance mode is active. |
| `dmb.ban`, `dmb.unban`, `dmb.kick`, `dmb.mute`, `dmb.unmute`, `dmb.warn`, `dmb.punish` | Use the corresponding moderation features. |

See `src/main/resources/plugin.yml` for the complete permission tree.

## Project structure

```text
src/main/java/de/maxbrassloud/moderationplus/
├── ModerationPlusPlugin.java        # Plugin facade and command/listener registration
├── core/                            # Service lifecycle, database, localization
└── features/                        # Independent feature modules
    ├── adminmode/
    ├── ban/
    ├── chat/
    ├── discord/
    ├── inventory/
    ├── link/
    ├── mute/
    ├── punishment/
    ├── setup/
    ├── vanish/
    ├── web/
    └── whitelist/
```

`ModerationPlusServices` owns the lifecycle of the feature services. `ModerationPlusPlugin` is deliberately a small facade used by commands and listeners.

## Security notes

- Do not expose the dashboard directly to the internet without a reverse proxy, TLS, firewall rules, and a correct public redirect URI.
- Keep `discord.bot-token` and `web.discord.client-secret` private. Do not enter them in Minecraft chat or commands.
- Dashboard access is separate from linking: after linking, explicitly grant access with `/setup webpermission grant <player>`.
- Re-linking a Minecraft UUID removes existing dashboard permissions for that UUID, so access must be deliberately granted again.

## Development

```powershell
.\gradlew.bat build
```

The shaded production JAR is written to `build/libs/`.

