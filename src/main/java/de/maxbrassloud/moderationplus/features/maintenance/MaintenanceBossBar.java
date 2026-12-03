package de.maxbrassloud.moderationplus.features.maintenance;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import org.bukkit.ChatColor;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/** Global countdown bar for the pre-maintenance warning and the active maintenance window. */
public final class MaintenanceBossBar {
    private final ModerationPlusPlugin plugin;
    private final BossBar bar;
    private BukkitTask refreshTask;

    public MaintenanceBossBar(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
        this.bar = plugin.getServer().createBossBar("", BarColor.RED, BarStyle.SOLID);
        this.bar.setVisible(false);
    }

    public void show() {
        if (!plugin.getConfig().getBoolean("maintenance.bossbar.enabled", true)) return;
        refresh();
        for (Player player : plugin.getServer().getOnlinePlayers()) refresh(player);
        if (refreshTask != null) refreshTask.cancel();
        refreshTask = plugin.getServer().getScheduler().runTaskTimer(plugin, (Runnable) this::refresh, 20L, 20L);
    }

    public void refresh(Player player) {
        boolean scheduled = plugin.getMaintenanceManager().getScheduledAt() != null;
        if (scheduled || (plugin.getMaintenanceManager().isEnabled() && plugin.getMaintenanceManager().isTeamMember(player))) {
            if (!bar.getPlayers().contains(player)) bar.addPlayer(player);
        } else bar.removePlayer(player);
    }

    public void hide() {
        if (refreshTask != null) { refreshTask.cancel(); refreshTask = null; }
        bar.removeAll();
        bar.setVisible(false);
    }

    public void shutdown() { hide(); }

    private void refresh() {
        MaintenanceManager maintenance = plugin.getMaintenanceManager();
        Long scheduledAt = maintenance.getScheduledAt();
        if (!maintenance.isEnabled() && scheduledAt == null) { hide(); return; }
        if (scheduledAt != null) {
            long remaining = Math.max(0L, scheduledAt - System.currentTimeMillis());
            String title = plugin.getConfig().getString("maintenance.bossbar.scheduled-title", "&6&lWARTUNG IN &e{start-time} &8| &f{reason}")
                    .replace("{reason}", maintenance.getReason())
                    .replace("{start-time}", maintenance.formatDuration(remaining));
            bar.setTitle(ChatColor.translateAlternateColorCodes('&', title));
            bar.setColor(BarColor.YELLOW);
            bar.setProgress(progress(maintenance.getScheduledCreatedAt(), scheduledAt));
            bar.setVisible(true);
            return;
        }
        Long endsAt = maintenance.getEndsAt();
        String time = endsAt == null ? "Unbegrenzt" : maintenance.formatDuration(Math.max(0L, endsAt - System.currentTimeMillis()));
        String title = plugin.getConfig().getString("maintenance.bossbar.title", "&c&lWARTUNG &8| &f{reason} &7– &e{maintenance-time}")
                .replace("{reason}", maintenance.getReason())
                .replace("{maintenance-time}", time);
        bar.setTitle(ChatColor.translateAlternateColorCodes('&', title));
        bar.setColor(BarColor.RED);
        bar.setProgress(progress(maintenance.getStartedAt(), endsAt));
        bar.setVisible(true);
    }

    private double progress(Long startedAt, Long endsAt) {
        if (startedAt == null || endsAt == null || endsAt <= startedAt) return 1.0;
        double remaining = endsAt - System.currentTimeMillis();
        return Math.max(0.0, Math.min(1.0, remaining / (endsAt - startedAt)));
    }
}
