package de.maxbrassloud.moderationplus.features.maintenance;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.core.database.DatabaseManager.MaintenanceAccess;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.Sound;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;

/** Persists, schedules, and enforces maintenance mode. */
public final class MaintenanceManager {
    private static final String PATH = "maintenance.";
    private final ModerationPlusPlugin plugin;
    private BukkitTask startTask;
    private BukkitTask expiryTask;
    private BukkitTask announcementTask;
    private long previousRemainingSeconds;

    public MaintenanceManager(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
        scheduleTasks();
        if (isEnabled() || getScheduledAt() != null) plugin.getMaintenanceBossBar().show();
    }

    public boolean isEnabled() { return plugin.getConfig().getBoolean(PATH + "enabled", false); }
    public Long getEndsAt() { return configuredTime("ends-at"); }
    public Long getStartedAt() { return configuredTime("started-at"); }
    public Long getScheduledAt() { return configuredTime("scheduled-at"); }
    public Long getScheduledCreatedAt() { return configuredTime("scheduled-created-at"); }
    public String getReason() { return plugin.getConfig().getString(PATH + "reason", "Kein Grund angegeben"); }

    public void start(Long durationMillis, String reason) {
        plugin.getConfig().set(PATH + "enabled", true);
        plugin.getConfig().set(PATH + "scheduled-at", null);
        plugin.getConfig().set(PATH + "scheduled-created-at", null);
        plugin.getConfig().set(PATH + "started-at", System.currentTimeMillis());
        plugin.getConfig().set(PATH + "ends-at", durationMillis == null ? null : System.currentTimeMillis() + durationMillis);
        plugin.getConfig().set(PATH + "reason", reason == null || reason.isBlank() ? "Kein Grund angegeben" : reason);
        persistAndRefresh();
        kickNonTeamMembers();
        plugin.getMaintenanceBossBar().show();
        playSignal();
    }

    public void schedule(long startsAt, Long durationMillis, String reason) {
        plugin.getConfig().set(PATH + "enabled", false);
        plugin.getConfig().set(PATH + "scheduled-at", startsAt);
        plugin.getConfig().set(PATH + "scheduled-created-at", System.currentTimeMillis());
        plugin.getConfig().set(PATH + "started-at", null);
        plugin.getConfig().set(PATH + "ends-at", durationMillis == null ? null : startsAt + durationMillis);
        plugin.getConfig().set(PATH + "reason", reason == null || reason.isBlank() ? "Kein Grund angegeben" : reason);
        persistAndRefresh();
    }

    public void stop() {
        plugin.getConfig().set(PATH + "enabled", false);
        plugin.getConfig().set(PATH + "scheduled-at", null);
        plugin.getConfig().set(PATH + "scheduled-created-at", null);
        plugin.getConfig().set(PATH + "started-at", null);
        plugin.getConfig().set(PATH + "ends-at", null);
        persistAndRefresh();
        plugin.getMaintenanceBossBar().hide();
    }

    public void setReason(String reason) { plugin.getConfig().set(PATH + "reason", reason); plugin.saveConfig(); }
    public String getMaintenanceMotd() { return plugin.getConfig().getString(PATH + "motd", "&c&lWartungsarbeiten\n&7{reason} &8| &f{maintenance-time}"); }
    public String getNormalMotd() { return plugin.getConfig().getString(PATH + "normal-motd", "&aMein Minecraft Server"); }
    public String getKickMessage() { return render(plugin.getConfig().getString(PATH + "kick-message", "&cDer Server befindet sich derzeit in Wartung.\n&7Grund: &f{reason}")); }
    public void setMaintenanceMotd(String motd) { plugin.getConfig().set(PATH + "motd", motd); plugin.saveConfig(); }
    public void setNormalMotd(String motd) { plugin.getConfig().set(PATH + "normal-motd", motd); plugin.saveConfig(); }
    public String getCurrentMotd() { return colorize(isEnabled() ? render(getMaintenanceMotd()) : getNormalMotd()); }
    public void applyMotd() { Bukkit.setMotd(getCurrentMotd()); }
    public String colorize(String message) { return ChatColor.translateAlternateColorCodes('&', message).replace("\\n", "\n"); }
    public boolean allowPlayer(String playerName, String addedBy, Long expiresAt) { return plugin.getDatabaseManager().allowMaintenance(playerName, addedBy, expiresAt); }
    public boolean removeAllowedPlayer(String playerName) { return plugin.getDatabaseManager().removeMaintenanceAllow(playerName); }
    public boolean isPlayerAllowed(String playerName) { return plugin.getDatabaseManager().isMaintenanceAllowed(playerName); }
    public List<MaintenanceAccess> getAllowedPlayers() { return plugin.getDatabaseManager().getMaintenanceAllowed(); }
    public boolean isTeamMember(Player player) { return player.isOp() || player.hasPermission("dmb.maintenance.bypass") || isPlayerAllowed(player.getName()); }

    public void shutdown() {
        if (startTask != null) startTask.cancel();
        if (expiryTask != null) expiryTask.cancel();
        if (announcementTask != null) announcementTask.cancel();
    }

    private void persistAndRefresh() { plugin.saveConfig(); applyMotd(); scheduleTasks(); }
    private void scheduleTasks() {
        if (startTask != null) startTask.cancel();
        if (expiryTask != null) expiryTask.cancel();
        if (announcementTask != null) { announcementTask.cancel(); announcementTask = null; }
        long now = System.currentTimeMillis();
        Long startsAt = getScheduledAt();
        if (!isEnabled() && startsAt != null) {
            startTask = Bukkit.getScheduler().runTaskLater(plugin, this::activateScheduled, ticksUntil(startsAt, now));
            previousRemainingSeconds = Math.max(0L, (startsAt - now + 999L) / 1000L) + 1L;
            announcementTask = Bukkit.getScheduler().runTaskTimer(plugin, (Runnable) this::announceCountdown, 20L, 20L);
            plugin.getMaintenanceBossBar().show();
        }
        Long endsAt = getEndsAt();
        if (isEnabled() && endsAt != null) expiryTask = Bukkit.getScheduler().runTaskLater(plugin, this::stop, ticksUntil(endsAt, now));
    }

    private void activateScheduled() {
        if (getScheduledAt() == null) return;
        plugin.getConfig().set(PATH + "enabled", true);
        plugin.getConfig().set(PATH + "scheduled-at", null);
        plugin.getConfig().set(PATH + "scheduled-created-at", null);
        plugin.getConfig().set(PATH + "started-at", System.currentTimeMillis());
        persistAndRefresh();
        kickNonTeamMembers();
        plugin.getMaintenanceBossBar().show();
        playSignal();
        Bukkit.broadcastMessage("§6Der Wartungsmodus wurde aktiviert. §7Grund: §f" + getReason());
    }

    private void kickNonTeamMembers() {
        for (Player player : Bukkit.getOnlinePlayers()) if (!isTeamMember(player)) player.kickPlayer(getKickMessage());
    }

    private void playSignal() {
        for (Player player : Bukkit.getOnlinePlayers()) player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.0f);
    }

    private void announceCountdown() {
        Long startsAt = getScheduledAt();
        if (startsAt == null) {
            if (announcementTask != null) announcementTask.cancel();
            return;
        }
        long remaining = Math.max(0L, (startsAt - System.currentTimeMillis() + 999L) / 1000L);
        if (crossed(remaining, 600L) || crossed(remaining, 300L) || crossed(remaining, 180L) || crossed(remaining, 60L) || (remaining <= 10L && remaining > 0L && remaining < previousRemainingSeconds)) {
            String time = remaining <= 10L ? remaining + " Sekunden" : formatDuration(remaining * 1000L);
            Bukkit.broadcastMessage("§6§lWARTUNGSANKÜNDIGUNG §8» §eStart in §f" + time + "§e. §7Grund: §f" + getReason());
            playSignal();
        }
        previousRemainingSeconds = remaining;
    }

    private boolean crossed(long remaining, long checkpoint) {
        return remaining <= checkpoint && previousRemainingSeconds > checkpoint;
    }

    private Long configuredTime(String key) { long value = plugin.getConfig().getLong(PATH + key, 0L); return value > 0 ? value : null; }
    private long ticksUntil(long target, long now) { return Math.max(1L, (target - now + 49L) / 50L); }
    private String render(String template) {
        Long endsAt = getEndsAt();
        String time = endsAt == null ? "Unbekannt" : formatDuration(Math.max(0L, endsAt - System.currentTimeMillis()));
        return template.replace("{reason}", getReason()).replace("{maintenance-time}", time);
    }

    public String formatDuration(long millis) {
        long seconds = Math.max(0L, millis / 1000L), days = seconds / 86400L, hours = (seconds % 86400L) / 3600L, minutes = (seconds % 3600L) / 60L, remainder = seconds % 60L;
        StringBuilder text = new StringBuilder();
        if (days > 0) text.append(days).append("d ");
        if (hours > 0) text.append(hours).append("h ");
        if (minutes > 0) text.append(minutes).append("m ");
        if (text.isEmpty() || remainder > 0) text.append(remainder).append("s");
        return text.toString().trim();
    }
}
