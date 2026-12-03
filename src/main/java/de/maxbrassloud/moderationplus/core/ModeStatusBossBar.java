package de.maxbrassloud.moderationplus.core;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import org.bukkit.ChatColor;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** One persistent status bar per moderator, shared by AdminMode and Vanish. */
public final class ModeStatusBossBar {
    private final ModerationPlusPlugin plugin;
    private final Map<UUID, BossBar> bars = new HashMap<>();

    public ModeStatusBossBar(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    public void refresh(Player player) {
        boolean adminMode = plugin.getAdminModeManager().isActive(player.getUniqueId());
        boolean vanished = plugin.getVanishmanager().isVanished(player);
        if (!adminMode && !vanished) {
            remove(player);
            return;
        }
        if (!plugin.getConfig().getBoolean("mode-status-bossbar.enabled", true)) return;

        BossBar bar = bars.computeIfAbsent(player.getUniqueId(), ignored -> {
            BossBar created = plugin.getServer().createBossBar("", BarColor.PURPLE, BarStyle.SOLID);
            created.addPlayer(player);
            return created;
        });
        bar.setTitle(colored(titleFor(adminMode, vanished)));
        bar.setColor(adminMode && !vanished ? BarColor.RED : BarColor.PURPLE);
        bar.setProgress(1.0);
        bar.setVisible(true);
        if (!bar.getPlayers().contains(player)) bar.addPlayer(player);
    }

    public void remove(Player player) {
        BossBar bar = bars.remove(player.getUniqueId());
        if (bar == null) return;
        bar.removeAll();
        bar.setVisible(false);
    }

    public void shutdown() {
        bars.values().forEach(BossBar::removeAll);
        bars.clear();
    }

    private String titleFor(boolean adminMode, boolean vanished) {
        if (adminMode && vanished) {
            return plugin.getConfig().getString("mode-status-bossbar.combined-title",
                    "&4&lADMINMODUS &8+ &5&lVANISH &7aktiv");
        }
        if (adminMode) {
            return plugin.getConfig().getString("mode-status-bossbar.adminmode-title",
                    "&4&lADMINMODUS AKTIV");
        }
        return plugin.getConfig().getString("mode-status-bossbar.vanish-title",
                "&5&lVANISH AKTIV &7– Du bist unsichtbar");
    }

    private static String colored(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }
}
