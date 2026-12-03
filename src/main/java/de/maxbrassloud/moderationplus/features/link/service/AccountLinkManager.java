package de.maxbrassloud.moderationplus.features.link.service;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import org.bukkit.entity.Player;

import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Creates short-lived proof codes to securely connect Discord and Minecraft accounts. */
public final class AccountLinkManager {
    private static final long CODE_VALIDITY_MILLIS = 10 * 60 * 1000L;
    private static final char[] CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    private final ModerationPlusPlugin plugin;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, PendingLink> pendingLinks = new ConcurrentHashMap<>();

    public AccountLinkManager(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    /** Called by Discord's /link command. The newest code replaces prior codes for that Discord account. */
    public String createCode(String discordId) {
        long now = System.currentTimeMillis();
        pendingLinks.entrySet().removeIf(entry -> entry.getValue().expiresAt < now
                || entry.getValue().discordId.equals(discordId));

        String code;
        do {
            code = randomCode();
        } while (pendingLinks.putIfAbsent(code, new PendingLink(discordId, now + CODE_VALIDITY_MILLIS)) != null);
        return code;
    }

    /** Claims a one-time code from the Minecraft server. */
    public ClaimResult claim(Player player, String suppliedCode) {
        String code = suppliedCode.replace("-", "").toUpperCase(java.util.Locale.ROOT);
        PendingLink pending = pendingLinks.remove(code);
        if (pending == null) return ClaimResult.INVALID;
        if (pending.expiresAt < System.currentTimeMillis()) return ClaimResult.EXPIRED;

        try {
            plugin.getWebPermissionManager().revokePermissionsForMinecraft(player.getUniqueId());
            plugin.getDatabaseManager().linkDiscordAccount(
                    pending.discordId, player.getName(), player.getUniqueId());
            plugin.getLogger().info("[Link] " + player.getName() + " hat Discord-ID " + pending.discordId + " verknüpft.");
            return ClaimResult.SUCCESS;
        } catch (SQLException exception) {
            plugin.getLogger().warning("[Link] Verknüpfung für " + player.getName()
                    + " fehlgeschlagen: " + exception.getMessage());
            return ClaimResult.DATABASE_ERROR;
        }
    }

    private String randomCode() {
        StringBuilder builder = new StringBuilder(8);
        for (int i = 0; i < 8; i++) builder.append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)]);
        return builder.toString();
    }

    public enum ClaimResult {
        SUCCESS, INVALID, EXPIRED, DATABASE_ERROR
    }

    private record PendingLink(String discordId, long expiresAt) { }
}
