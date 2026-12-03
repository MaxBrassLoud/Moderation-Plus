package de.maxbrassloud.moderationplus.features.adminmode.command;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.adminmode.service.AdminModeManager;
import de.maxbrassloud.moderationplus.core.localization.LanguageManager;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Collections;
import java.util.List;

public class AdminModeCommand implements CommandExecutor, TabCompleter, Listener {

    private final ModerationPlusPlugin  plugin;
    private final AdminModeManager manager;
    private final LanguageManager  lang;

    public AdminModeCommand(ModerationPlusPlugin plugin) {
        this.plugin  = plugin;
        this.manager = plugin.getAdminModeManager();
        this.lang    = plugin.getLanguageManager();
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                             String label, String[] args) {

        if (!(sender instanceof Player player)) {
            sender.sendMessage(lang.getMessage("minecraft.adminmode.player-only"));
            return true;
        }

        if (!player.hasPermission("dmb.adminmode") && !player.hasPermission("dmb.admin")) {
            player.sendMessage(lang.getMessage("minecraft.adminmode.no-permission"));
            return true;
        }

        boolean nowActive = manager.toggle(player);

        if (nowActive) {
            player.sendMessage("");
            player.sendMessage(lang.getMessage("minecraft.adminmode.activated-header"));
            player.sendMessage(lang.getMessage("minecraft.adminmode.activated-line1"));
            player.sendMessage(lang.getMessage("minecraft.adminmode.activated-line2"));
            player.sendMessage(lang.getMessage("minecraft.adminmode.activated-line3"));
            player.sendMessage("");
            refreshModeStatus(player);
        } else {
            player.sendMessage("");
            player.sendMessage(lang.getMessage("minecraft.adminmode.deactivated-header"));
            player.sendMessage(lang.getMessage("minecraft.adminmode.deactivated-line1"));
            player.sendMessage(lang.getMessage("minecraft.adminmode.deactivated-line2"));
            player.sendMessage("");
            refreshModeStatus(player);
        }

        return true;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            manager.onJoin(player);
            refreshModeStatus(player);

            if (manager.isActive(player.getUniqueId())) {
                player.sendMessage("");
                player.sendMessage(lang.getMessage("minecraft.adminmode.restart-notice-header"));
                player.sendMessage(lang.getMessage("minecraft.adminmode.restart-notice-line1"));
                player.sendMessage(lang.getMessage("minecraft.adminmode.restart-notice-line2"));
                player.sendMessage("");
            }
        }, 20L);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (manager.isActive(player.getUniqueId())) {
            plugin.getLogger().info("[AdminMode] " + player.getName()
                    + " hat den Server im Admin-Modus verlassen. Snapshot bleibt aktiv.");
        }
    }

    private void refreshModeStatus(Player player) {
        plugin.getModeStatusBossBar().refresh(player);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String[] args) {
        return Collections.emptyList();
    }
}
