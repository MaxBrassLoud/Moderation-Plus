# Moderation-Plus

Moderation-Plus ist ein Paper-Plugin mit Werkzeugen für die Moderation direkt auf dem Minecraft-Server.

## Funktionen

- Sanktionen: Bans, temporäre Bans, Kicks, Mutes und Verwarnungen mit konfigurierbarer Eskalation.
- Moderationsmenü: `/punish <spieler>` öffnet eine Auswahl für Sanktionen.
- Chat-Moderation: Nachrichten löschen und sich zum Absender teleportieren.
- Vanish, Adminmodus und persistente Status-Bossbar.
- Wartungsmodus mit Zeitplanung, MOTD und Zugangs-Ausnahmen für das Team.
- Inventarinspektion und lokale Whitelist-Verwaltung.

## Voraussetzungen

- Paper kompatibel mit `1.21.3-R0.1-SNAPSHOT`
- Java 21 oder neuer
- Optional: Simple Voice Chat für Voice-Mutes und Vault für Rechte-/Chat-Integration

## Installation

1. Das Plugin bauen: `gradle build`
2. Die erzeugte JAR aus `build/libs/` in den `plugins`-Ordner des Servers kopieren.
3. Server starten und die `config.yml` nach Bedarf anpassen.

Die Standarddatenbank ist SQLite; MySQL kann in der Konfiguration aktiviert werden.

## Wichtige Befehle

| Befehl | Beschreibung |
| --- | --- |
| `/ban`, `/unban`, `/kick`, `/mute`, `/unmute`, `/warn` | Sanktionen verwalten. |
| `/punish <spieler>` | Moderationsmenü öffnen. |
| `/punishment ...` | Sanktionsdefinitionen verwalten. |
| `/chatdelete`, `/chattp` | Chat moderieren. |
| `/vanish`, `/adminmode` | Team-Modi umschalten. |
| `/invsee <spieler>` | Inventar inspizieren. |
| `/whitelist ...` | Whitelist lokal verwalten. |
| `/maintenance ...` | Wartungsmodus steuern und planen. |

Die vollständige Rechte-Struktur steht in `src/main/resources/plugin.yml`.
