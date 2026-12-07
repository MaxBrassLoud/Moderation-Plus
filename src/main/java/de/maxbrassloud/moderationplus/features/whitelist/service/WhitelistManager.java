package de.maxbrassloud.moderationplus.features.whitelist.service;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.UUID;

public class WhitelistManager {

    private final ModerationPlusPlugin plugin;

    public WhitelistManager(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isWhitelisted(UUID uuid) {
        return Bukkit.getWhitelistedPlayers().stream()
                .anyMatch(p -> p.getUniqueId().equals(uuid));
    }

    public boolean isWhitelisted(String name) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(name);
        return player.isWhitelisted();
    }

    public void addToWhitelist(String minecraftName) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(minecraftName);
        player.setWhitelisted(true);
    }

    public void removeFromWhitelist(String minecraftName) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(minecraftName);
        player.setWhitelisted(false);
    }

    public void removeFromWhitelist(UUID uuid) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
        player.setWhitelisted(false);
    }

}
