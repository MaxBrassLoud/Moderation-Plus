package de.maxbrassloud.moderationplus.features.chat.service;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.core.localization.LanguageManager;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.chat.SignedMessage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Set;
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
    private final LanguageManager lang;

    private final LinkedHashMap<UUID, ChatEntry> history = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, ChatEntry> eldest) {
            return size() > MAX_HISTORY;
        }
    };

    public ChatManager(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
        this.lang   = plugin.getLanguageManager();
    }

    /** Wird in ModerationPlusPlugin#onDisable() aufgerufen. */
    public void shutdown() {
        // nichts zu schließen – kein BukkitAudiences mehr
    }

    /** Speichert eine native Paper-Chatnachricht, damit sie später löschbar bleibt. */
    public ChatEntry trackNativeMessage(Player sender, SignedMessage signedMessage) {
        UUID msgId = UUID.randomUUID();
        ChatEntry entry = new ChatEntry(msgId, sender.getUniqueId(),
                sender.getName(), signedMessage.message(), System.currentTimeMillis(), signedMessage);

        synchronized (history) {
            history.put(msgId, entry);
        }
        plugin.getLogger().info("[Chat] " + sender.getName() + ": " + entry.raw);
        return entry;
    }

    /** Rendert für jeden Empfänger die passende Ansicht derselben signierten Nachricht. */
    public Component renderNativeMessage(ChatEntry entry, Player sender,
                                         Component message, Audience viewer) {
        if (viewer instanceof Player player) {
            entry.recipients.add(player.getUniqueId());
            return buildComponent(sender, message, entry.id, isMod(player));
        }
        return Component.text(sender.getName() + " » ", NamedTextColor.GRAY).append(message);
    }

    // ══════════════════════════════════════════════════════════════════════════
    //  Löschen
    // ══════════════════════════════════════════════════════════════════════════

    public boolean deleteMessage(UUID msgId, Player moderator, String reason) {
        return deleteInternal(msgId, moderator.getName(), moderator, reason);
    }

    public boolean deleteMessageConsole(UUID msgId, String deleterName, String reason) {
        return deleteInternal(msgId, deleterName, null, reason);
    }

    private boolean deleteInternal(UUID msgId, String deleterName, Player modOrNull, String reason) {
        ChatEntry entry;
        synchronized (history) {
            entry = history.get(msgId);
            if (entry == null || entry.deleted) return false;
            entry.deleted   = true;
            entry.deletedBy = deleterName;
            entry.deletedReason = reason;
        }

        plugin.getLogger().info("[Chat] " + deleterName
                + " moderierte Nachricht von " + entry.senderName + " (" + reason + "): " + entry.raw);

        // Paper entfernt die konkrete, signierte Nachricht ohne Chat-Replay oder Leerzeilen.
        if (entry.signedMessage != null && entry.signedMessage.canDelete()) {
            for (UUID recipientId : entry.recipients) {
                Player recipient = Bukkit.getPlayer(recipientId);
                // Moderatoren behalten den Originaltext als Moderationsnachweis.
                if (recipient != null && recipient.isOnline() && !isMod(recipient)) {
                    recipient.deleteMessage(entry.signedMessage);
                }
            }
        } else {
            plugin.getLogger().warning("[Chat] Nachricht " + msgId
                    + " konnte nicht nativ entfernt werden: keine löschbare Signatur.");
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isMod(player)) player.sendMessage(buildModerationNotice(entry));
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

        // Prefix
        String prefix = resolvePrefix(sender);
        if (!prefix.isBlank()) {
            builder.append(legacy(prefix)).append(Component.space());
        }

        // Name – klickbar: /msg vorausfüllen
        builder.append(
                Component.text(sender.getName(), resolveNameColor(sender))
                        .hoverEvent(HoverEvent.showText(
                                Component.text("Klicken um ", NamedTextColor.GRAY)
                                        .append(Component.text(sender.getName(), NamedTextColor.YELLOW))
                                        .append(Component.text(" anzuschreiben", NamedTextColor.GRAY))))
                        .clickEvent(ClickEvent.suggestCommand(
                                "/msg " + sender.getName() + " "))
        );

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

    private Component buildModerationNotice(ChatEntry entry) {
        return Component.text()
                .append(Component.text("[Chat-Moderation] ", NamedTextColor.RED))
                .append(Component.text(entry.senderName, NamedTextColor.YELLOW))
                .append(Component.text(" · ", NamedTextColor.DARK_GRAY))
                .append(Component.text(entry.deletedReason, NamedTextColor.GRAY))
                .build();
    }

    // ══════════════════════════════════════════════════════════════════════════
    //  Hilfsmethoden
    // ══════════════════════════════════════════════════════════════════════════

    private String resolvePrefix(Player player) {
        try {
            @SuppressWarnings("unchecked")
            Class<Object> cls = (Class<Object>)
                    Class.forName("net.milkbowl.vault.chat.Chat");
            Object vault = plugin.getServer().getServicesManager().load(cls);
            if (vault != null) {
                String p = (String) cls
                        .getMethod("getPlayerPrefix",
                                org.bukkit.World.class, Player.class)
                        .invoke(vault, player.getWorld(), player);
                if (p != null && !p.isBlank()) return p;
            }
        } catch (Exception ignored) {}

        if (player.hasPermission("dmb.admin"))         return lang.getMessage("minecraft.chat.prefix-admin");
        if (player.hasPermission("dmb.ban"))           return lang.getMessage("minecraft.chat.prefix-mod");
        if (player.hasPermission("dmb.chat.moderate")) return lang.getMessage("minecraft.chat.prefix-support");
        return lang.getMessage("minecraft.chat.prefix-player");
    }

    private TextColor resolveNameColor(Player player) {
        if (player.isOp() || player.hasPermission("dmb.admin")) return NamedTextColor.RED;
        if (player.hasPermission("dmb.ban"))                     return NamedTextColor.BLUE;
        if (player.hasPermission("dmb.chat.moderate"))           return NamedTextColor.AQUA;
        return NamedTextColor.WHITE;
    }

    private boolean isMod(Player p) {
        return p.hasPermission("dmb.chat.moderate") || p.hasPermission("dmb.admin");
    }

    private static Component legacy(String s) {
        return LegacyComponentSerializer.legacySection()
                .deserialize(org.bukkit.ChatColor
                        .translateAlternateColorCodes('&', s));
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
        public final String raw;
        public final long   timestamp;

        public volatile boolean   deleted          = false;
        public volatile String    deletedBy        = null;
        public volatile String    deletedReason    = null;
        public final SignedMessage signedMessage;
        public final Set<UUID> recipients = ConcurrentHashMap.newKeySet();

        ChatEntry(UUID id, UUID senderUuid, String senderName, String raw, long ts,
                  SignedMessage signedMessage) {
            this.id         = id;
            this.senderUuid = senderUuid;
            this.senderName = senderName;
            this.raw        = raw;
            this.timestamp  = ts;
            this.signedMessage = signedMessage;
        }
    }
}
