package de.maxbrassloud.moderationplus.features.player.listener;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.core.localization.LanguageManager;
import de.maxbrassloud.moderationplus.features.skin.command.SkinCommand;
import de.maxbrassloud.moderationplus.features.whitelist.service.WhitelistManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;

import java.sql.*;

public class PlayerJoinListener implements Listener {

    private final ModerationPlusPlugin plugin;

    public PlayerJoinListener(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerLogin(PlayerLoginEvent event) {
        Player player = event.getPlayer();
        LanguageManager lang = plugin.getLanguageManager();

        if (plugin.getMaintenanceManager().isEnabled()
                && !player.isOp()
                && !player.hasPermission("dmb.maintenance.bypass")
                && !plugin.getMaintenanceManager().isPlayerAllowed(player.getName())) {
            event.disallow(PlayerLoginEvent.Result.KICK_OTHER,
                    plugin.getMaintenanceManager().colorize(plugin.getMaintenanceManager().getKickMessage()));
            return;
        }

        boolean whitelist = plugin.getConfig().getBoolean("whitelist-enabled");

        if (!whitelist) {
            return;
        }

        if (player.isOp()) {
            return;
        }

        if (player.hasPermission("dmb.whitelist.bypass")) {
            return;
        }

        if (!plugin.getWhitelistManager().isWhitelisted(player.getUniqueId())) {
            event.disallow(PlayerLoginEvent.Result.KICK_WHITELIST,
                    lang.getMessage("minecraft.whitelist.not-whitelisted"));
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        LanguageManager lang = plugin.getLanguageManager();

        updatePlayerData(player);
        plugin.getMaintenanceBossBar().refresh(player);

        if (!player.hasPlayedBefore()) {
            event.setJoinMessage(lang.getMessage("minecraft.join.first-join")
                    .replace("{player}", SkinCommand.getVisibleName(plugin, player)));
            player.sendMessage(lang.getMessage("minecraft.join.welcome")
                    .replace("{player}", SkinCommand.getVisibleName(plugin, player)));
        }
    }

    private void updatePlayerData(Player player) {
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                Connection conn = plugin.getDatabaseManager().getConnection();

                String query = "SELECT internal_id, minecraft_uuid FROM users WHERE minecraft_name = ?";
                PreparedStatement stmt = conn.prepareStatement(query);
                stmt.setString(1, player.getName());
                ResultSet rs = stmt.executeQuery();

                if (rs.next()) {
                    int userId = rs.getInt("internal_id");
                    String storedUUID = rs.getString("minecraft_uuid");

                    if (storedUUID == null || !storedUUID.equals(player.getUniqueId().toString())) {
                        plugin.getDatabaseManager().updateMinecraftData(
                                userId,
                                player.getName(),
                                player.getUniqueId()
                        );
                    }
                }

                rs.close();
                stmt.close();

            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }
}
