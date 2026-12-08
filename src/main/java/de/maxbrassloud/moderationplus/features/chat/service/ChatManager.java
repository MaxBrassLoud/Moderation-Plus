package de.maxbrassloud.moderationplus.features.chat.service;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.skin.command.SkinCommand;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.chat.SignedMessage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chat-Manager mit klickbaren Moderator-Buttons und nachvollziehbarer Moderation.
 *
 * Verwendet native, signierte Paper-Chatnachrichten. Dadurch kann Paper eine
 * einzelne Nachricht clientseitig entfernen, ohne den Chat mit Leerzeilen
 * zurückzusetzen. Die Klick-Buttons werden weiterhin nur Moderatoren angezeigt.
 */
public class ChatManager {

    private static final int MAX_HISTORY  = 200;

    private final ModerationPlusPlugin plugin;

    private final LinkedHashMap<UUID, ChatEntry> history = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, ChatEntry> eldest) {
            return size() > MAX_HISTORY;
        }
    };

    public ChatManager(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    /** Wird in ModerationPlusPlugin#onDisable() aufgerufen. */
    public void shutdown() {
        // nichts zu schließen – kein BukkitAudiences mehr
    }

    /** Speichert eine native Paper-Chatnachricht, damit sie später löschbar bleibt. */
    public ChatEntry trackNativeMessage(Player sender, SignedMessage signedMessage) {
        UUID msgId = UUID.randomUUID();
        ChatEntry entry = new ChatEntry(msgId, sender.getUniqueId(),
                SkinCommand.getVisibleName(plugin, sender), SkinCommand.getModeratorDisplayName(plugin, sender),
                signedMessage.message(), System.currentTimeMillis(), signedMessage);

        synchronized (history) {
            history.put(msgId, entry);
        }
        plugin.getLogger().info("[Chat] " + entry.senderModeratorName + ": " + entry.raw);
        return entry;
    }

    /** Rendert für jeden Empfänger die passende Ansicht derselben signierten Nachricht. */
    public Component renderNativeMessage(ChatEntry entry, Player sender,
                                         Component message, Audience viewer) {
        if (viewer instanceof Player player) {
            boolean moderator = isMod(player);
            if (moderator) {
                entry.moderatorViews.put(player.getUniqueId(),
                        PlainTextComponentSerializer.plainText().serialize(message));
            }
            return buildComponent(sender, message, entry.id, moderator);
        }
        return plugin.getRoleManager().chatPrefix(sender)
                .append(Component.text(SkinCommand.getModeratorDisplayName(plugin, sender), NamedTextColor.GRAY))
                .append(plugin.getRoleManager().chatSuffix(sender))
                .append(Component.text(" » ", NamedTextColor.GRAY))
                .append(message);
    }

    // ══════════════════════════════════════════════════════════════════════════
    //  Löschen
    // ══════════════════════════════════════════════════════════════════════════

    public boolean deleteMessage(UUID msgId, Player moderator, String reason) {
        return deleteInternal(msgId, SkinCommand.getVisibleName(plugin, moderator), moderator, reason);
    }

    public boolean deleteMessageConsole(UUID msgId, String deleterName, String reason) {
        return deleteInternal(msgId, deleterName, null, reason);
    }

    private boolean deleteInternal(UUID msgId, String deleterName, Player modOrNull, String reason) {
        ChatEntry entry;
        synchronized (history) {
            entry = history.get(msgId);
            if (entry == null || entry.deleted) return false;
            if (entry.signedMessage == null || !entry.signedMessage.canDelete()) {
                plugin.getLogger().warning("[Chat] Nachricht " + msgId
                        + " konnte nicht entfernt werden: keine löschbare Signatur.");
                return false;
            }
            entry.deleted   = true;
            entry.deletedBy = deleterName;
            entry.deletedReason = reason;
        }

        plugin.getLogger().info("[Chat] " + deleterName
                + " moderierte Nachricht von " + entry.senderName + " (" + reason + "): " + entry.raw);

        // An jeden Online-Spieler senden: Die Nachricht verschwindet damit auch
        // beim Moderator, der den Löschbutton betätigt hat. Das vermeidet zudem
        // Lücken, falls ein anderer Renderer einen Empfänger nicht erfasst hat.
        for (Player recipient : Bukkit.getOnlinePlayers()) {
            recipient.deleteMessage(entry.signedMessage);
            if (isMod(recipient)) {
                String originalText = entry.moderatorViews.get(recipient.getUniqueId());
                if (originalText != null) {
                    recipient.sendMessage(buildDeletedMessage(entry, originalText));
                }
            }
        }
        Player author = Bukkit.getPlayer(entry.senderUuid);
        if (author != null && author.isOnline()) {
            author.sendActionBar(Component.text("Deine Chatnachricht wurde von " + deleterName
                    + " moderiert.", NamedTextColor.RED));
        }

        // Moderator-Bestätigung per Actionbar
        if (modOrNull != null) {
            modOrNull.sendActionBar(
                    Component.text("✓ Nachricht von " + entry.senderName
                            + " gelöscht.", NamedTextColor.GREEN));
        }

        return true;
    }

    // ══════════════════════════════════════════════════════════════════════════
    //  Component-Aufbau
    // ══════════════════════════════════════════════════════════════════════════

    private Component buildComponent(Player sender, Component message,
                                     UUID msgId, boolean modView) {
        TextComponent.Builder builder = Component.text();

        // Name – Spieler sehen den Alias; Moderatoren erhalten zusätzlich den Originalnamen.
        String realName = sender.getName();
        String alias = SkinCommand.getAlias(plugin, sender);
        String visibleName = SkinCommand.getVisibleName(plugin, sender);
        builder.append(plugin.getRoleManager().chatPrefix(sender));
        builder.append(
                Component.text(visibleName, resolveNameColor(sender))
                        .hoverEvent(HoverEvent.showText(
                                Component.text("Klicken um ", NamedTextColor.GRAY)
                                        // The tooltip is visible to every recipient. Do not
                                        // expose the accountable Bukkit account behind an alias.
                                        .append(Component.text(visibleName, NamedTextColor.YELLOW))
                                        .append(Component.text(" anzuschreiben", NamedTextColor.GRAY))))
                        .clickEvent(ClickEvent.suggestCommand(
                                "/msg " + visibleName + " "))
        );
        if (modView && alias != null) {
            builder.append(Component.text(" - " + realName, NamedTextColor.DARK_GRAY));
        }
        builder.append(plugin.getRoleManager().chatSuffix(sender));

        // Trennzeichen + Nachricht
        builder.append(Component.text(" » ", NamedTextColor.DARK_GRAY));
        builder.append(message.colorIfAbsent(NamedTextColor.WHITE));

        // Moderator-Buttons
        if (modView) {
            builder.append(Component.text("  "));

            // [X] – löschen
            builder.append(
                    Component.text("[X]", NamedTextColor.RED, TextDecoration.BOLD)
                            .hoverEvent(HoverEvent.showText(
                                    Component.text()
                                            .append(Component.text("Nachricht löschen\n",
                                                    NamedTextColor.RED, TextDecoration.BOLD))
                                            .append(Component.text("Von: ", NamedTextColor.GRAY))
                                            .append(Component.text(sender.getName(),
                                                    NamedTextColor.YELLOW))
                                            .append(Component.newline())
                                            .append(Component.text("\"" + truncate(
                                                    PlainTextComponentSerializer.plainText().serialize(message), 40) + "\"",
                                                    NamedTextColor.WHITE))
                                            .append(Component.newline())
                                            .append(Component.text("→ Klicken zum Löschen",
                                                    NamedTextColor.DARK_RED))
                                            .build()))
                            .clickEvent(ClickEvent.runCommand(
                                    "/chatdelete " + msgId))
            );

            builder.append(Component.text(" "));

            // [TP] – teleportieren
            builder.append(
                    Component.text("[TP]", NamedTextColor.AQUA, TextDecoration.BOLD)
                            .hoverEvent(HoverEvent.showText(
                                    Component.text()
                                            .append(Component.text("Zum Spieler teleportieren\n",
                                                    NamedTextColor.AQUA, TextDecoration.BOLD))
                                            .append(Component.text("Spieler: ", NamedTextColor.GRAY))
                                            .append(Component.text(sender.getName(),
                                                    NamedTextColor.YELLOW))
                                            .append(Component.newline())
                                            .append(Component.text("Welt: ", NamedTextColor.GRAY))
                                            .append(Component.text(
                                                    sender.getWorld().getName(),
                                                    NamedTextColor.WHITE))
                                            .append(Component.newline())
                                            .append(Component.text(
                                                    "→ Klicken zum Teleportieren",
                                                    NamedTextColor.DARK_AQUA))
                                            .build()))
                            .clickEvent(ClickEvent.runCommand(
                                    "/chattp " + sender.getName()))
            );
        }

        return builder.build();
    }

    private Component buildDeletedMessage(ChatEntry entry, String originalText) {
        return Component.text()
                .append(Component.text("[GELÖSCHT] ", NamedTextColor.RED, TextDecoration.BOLD))
                .append(Component.text(entry.senderModeratorName + " » ", NamedTextColor.DARK_GRAY))
                .append(Component.text(originalText, NamedTextColor.GRAY, TextDecoration.STRIKETHROUGH))
                .hoverEvent(HoverEvent.showText(Component.text(
                        "Gelöscht von " + entry.deletedBy + "\nGrund: " + entry.deletedReason,
                        NamedTextColor.GRAY)))
                .build();
    }

    // ══════════════════════════════════════════════════════════════════════════
    //  Hilfsmethoden
    // ══════════════════════════════════════════════════════════════════════════

    private TextColor resolveNameColor(Player player) {
        // Chat deliberately does not reveal ranks, OP status, or permissions.
        return NamedTextColor.WHITE;
    }

    private boolean isMod(Player p) {
        return p.hasPermission("dmb.chat.moderate") || p.hasPermission("dmb.admin");
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    public ChatEntry getEntry(UUID msgId) {
        synchronized (history) { return history.get(msgId); }
    }

    // ══════════════════════════════════════════════════════════════════════════
    //  Datenklasse
    // ══════════════════════════════════════════════════════════════════════════

    public static class ChatEntry {
        public final UUID   id;
        public final UUID   senderUuid;
        public final String senderName;
        public final String senderModeratorName;
        public final String raw;
        public final long   timestamp;

        public volatile boolean   deleted          = false;
        public volatile String    deletedBy        = null;
        public volatile String    deletedReason    = null;
        public final SignedMessage signedMessage;
        private final Map<UUID, String> moderatorViews = new ConcurrentHashMap<>();

        ChatEntry(UUID id, UUID senderUuid, String senderName, String senderModeratorName, String raw, long ts,
                  SignedMessage signedMessage) {
            this.id         = id;
            this.senderUuid = senderUuid;
            this.senderName = senderName;
            this.senderModeratorName = senderModeratorName;
            this.raw        = raw;
            this.timestamp  = ts;
            this.signedMessage = signedMessage;
        }
    }
}
