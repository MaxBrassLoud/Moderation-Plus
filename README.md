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
- Für `/skin`: [PacketEvents 2.14.0+](https://modrinth.com/plugin/packetevents) (unterstützt Minecraft 26.3). Der eigene Client behält aus Sicherheitsgründen seine angemeldete Identität; Skin und Alias sind für andere Spieler sichtbar, ohne den signierten Chat zu beeinträchtigen.

Bei Skin-Problemen kann `skin.debug: true` in der `config.yml` gesetzt werden. Die Konsole protokolliert dann die Mojang-Abfrage, das Vorliegen einer Signatur sowie jeden PlayerInfo-Refresh, aber keine Texturwerte, Signaturen oder API-Schlüssel.

## Installation

1. Das Plugin bauen: `gradle build`
2. Die erzeugte JAR aus `build/libs/` in den `plugins`-Ordner des Servers kopieren.
3. Server starten und die `config.yml` nach Bedarf anpassen.

Die Standarddatenbank ist SQLite; MySQL kann in der Konfiguration aktiviert werden.

## REST-API

Die REST-API startet automatisch, sobald entweder ein API-Key oder ein Panel-Konto existiert. Unter `api` kann ein langer, zufälliger Schlüssel eingetragen werden:

```yml
api:
  enabled: true
  bind-address: "127.0.0.1"
  port: 8765
  keys:
    - "einen-langen-zufaelligen-geheimen-schluessel-eintragen"
```

Der Schlüssel muss als `X-API-Key` oder `Authorization: Bearer <key>` gesendet werden. Die API bindet standardmäßig ausschließlich an `127.0.0.1`; eine öffentliche Bind-Adresse sollte nur hinter einem TLS-fähigen Reverse Proxy und einer Firewall verwendet werden. Ohne Schlüssel und ohne Panel-Konto bleibt sie gestoppt.

### Web-Panel

Nach der Aktivierung ist das Panel unter `http://127.0.0.1:8765/` erreichbar. Ein OP erstellt seinen persönlichen Zugang im Spiel mit `/apiuser <Passwort>` (mindestens 12 Zeichen). Als Benutzername gilt immer der eigene Minecraft-Name; die Passwörter werden ausschließlich als PBKDF2-Hash gespeichert. Das Panel verwaltet Spieler, Online- und Offline-Inventare, Enderchests, Verstöße, Punkte, Wartung und Moderationsaktionen. Die erweiterte Inventaransicht erlaubt die vollständige Bukkit-Item-Serialisierung inklusive Name, Lore und Verzauberungen.

Alle Pfade beginnen mit `/api/v1`. Minecraft-Änderungen laufen sicher auf dem Server-Hauptthread.

| Methode | Pfad | Zweck |
| --- | --- | --- |
| `GET` | `/health`, `/features` | API-Status und Funktionsübersicht |
| `GET` | `/players`, `/players/offline`, `/players/{name}` | Online-, Offline- und Einzelspieler-Daten |
| `GET` / `PUT` | `/players/{name}/inventory` | Inventar lesen bzw. ersetzen |
| `GET` / `PUT` | `/players/{name}/ender-chest` | Enderchest lesen bzw. ersetzen |
| `GET` | `/players/{name}/history` | Verstöße, Punkte und Punktehistorie |
| `POST` | `/players/{name}/actions` | Nachricht, Heilen, Töten, Gamemode, XP oder Teleport |
| `POST` / `DELETE` | `/players/{name}/vanish`, `/admin-mode` | Team-Modi setzen oder entfernen |
| `GET`, `POST`, `DELETE` | `/whitelist`, `/whitelist/{name}` | Whitelist auflisten, hinzufügen, entfernen |
| `GET` | `/maintenance` | Wartungsstatus |
| `POST` | `/maintenance/start`, `/maintenance/schedule`, `/maintenance/stop` | Wartung starten, planen, beenden |
| `POST` | `/moderation/ban`, `/unban`, `/kick`, `/warn`, `/mute`, `/unmute` | Moderation ausführen |
| `POST` | `/commands` | Erlaubte bestehende Moderationsbefehle ausführen |

Beispiele:

```bash
curl -H "X-API-Key: <key>" http://127.0.0.1:8765/api/v1/players
curl -X POST -H "X-API-Key: <key>" -H "Content-Type: application/json" \
  -d '{"player":"Steve","duration":"7d","reason":"Regelverstoß"}' \
  http://127.0.0.1:8765/api/v1/moderation/ban
curl -X POST -H "X-API-Key: <key>" -H "Content-Type: application/json" \
  -d '{"startsAt":1890000000000,"durationSeconds":3600,"reason":"Update"}' \
  http://127.0.0.1:8765/api/v1/maintenance/schedule
```

Das Inventar-`PUT` nimmt eine vollständige, einfache Slotliste an. Nicht aufgeführte Slots werden geleert; `material` ist ein Bukkit-Materialname und `amount` optional. Für Offline-Spieler werden Änderungen beim nächsten Beitritt übernommen.

```json
{"slots":[{"slot":0,"material":"DIAMOND_SWORD","amount":1},{"slot":1,"material":"BREAD","amount":16}]}
```

## Wichtige Befehle

| Befehl | Beschreibung |
| --- | --- |
| `/ban`, `/unban`, `/kick`, `/mute`, `/unmute`, `/warn` | Sanktionen verwalten. |
| `/punish <spieler>` | Moderationsmenü öffnen. |
| `/punishment ...` | Sanktionsdefinitionen verwalten. |
| `/chatdelete`, `/chattp` | Chat moderieren. |
| `/vanish`, `/adminmode` | Team-Modi umschalten. |
| `/skin <Minecraft-Name\|Skin-URL\|default\|reset>` | Eigenen Skin aus einem Minecraft-Konto setzen, einen direkten PNG-Skin-Link verwenden, Vanilla nutzen (`default`) oder mit `reset` den vor dem ersten Wechsel gespeicherten Skin und Namen wiederherstellen. Für Skin-URLs wird `skin.mineskin-api-key` in der `config.yml` benötigt; Skindex-Download-Links funktionieren. |
| `/invsee <spieler>` | Inventar inspizieren. |
| `/whitelist ...` | Whitelist lokal verwalten. |
| `/maintenance ...` | Wartungsmodus steuern und planen. |

Die vollständige Rechte-Struktur steht in `src/main/resources/plugin.yml`.
