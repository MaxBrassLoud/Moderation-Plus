package de.maxbrassloud.moderationplus.features.vanish.service;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.core.database.DatabaseManager;
import de.maxbrassloud.moderationplus.core.localization.LanguageManager;
import de.maxbrassloud.moderationplus.features.skin.command.SkinCommand;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.sql.SQLException;
import java.util.*;
import java.util.logging.Level;
import java.util.stream.Collectors;

public class VanishManager {

    private final ModerationPlusPlugin plugin;
    private final DatabaseManager database;
    private final LanguageManager language;
    private final Map<UUID, VanishData> vanishedPlayers;

    public VanishManager(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
        this.database = plugin.getDatabaseManager();
        this.language = plugin.getLanguageManager();
        this.vanishedPlayers = new HashMap<>();
    }

    private static class VanishData {
        int userId;
        long startTime;

        VanishData(int userId, long startTime) {
            this.userId = userId;
            this.startTime = startTime;
        }
    }

    public void loadPlayer(Player p) {
        try {
            int userId = database.createOrGetUser(p.getUniqueId().toString());
            boolean isVanished = database.getVanishStatus(userId);

            if (isVanished) {
                long startTime = database.getVanishStartTime(userId);
                vanishedPlayers.put(p.getUniqueId(), new VanishData(userId, startTime));
                hide(p);
                plugin.getModeStatusBossBar().refresh(p);
                // Keine Join-Nachricht, da Spieler im Vanish ist
            } else {
                sendFakeJoin(p);
            }

        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Fehler beim Laden des Vanish-Status für " + p.getName(), e);
            sendFakeJoin(p); // Fallback
        }
    }

    public void setVanish(Player p, boolean vanish) {
        try {
            int userId = database.createOrGetUser(p.getUniqueId().toString());

            if (vanish) {
                long startTime = System.currentTimeMillis();
                vanishedPlayers.put(p.getUniqueId(), new VanishData(userId, startTime));
                hide(p);
                plugin.getModeStatusBossBar().refresh(p);
                sendFakeQuit(p);
            } else {
                vanishedPlayers.remove(p.getUniqueId());
                show(p);
                plugin.getModeStatusBossBar().refresh(p);
                sendFakeJoin(p);
            }

            database.setVanishStatus(userId, vanish);

        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Fehler beim Setzen des Vanish-Status für " + p.getName(), e);
        }
    }

    public boolean isVanished(Player p) {
        return vanishedPlayers.containsKey(p.getUniqueId());
    }

    public List<Player> getVanishedPlayers() {
        return vanishedPlayers.keySet().stream()
                .map(Bukkit::getPlayer)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    public long getVanishDuration(Player p) {
        VanishData data = vanishedPlayers.get(p.getUniqueId());
        if (data == null) return 0;
        return System.currentTimeMillis() - data.startTime;
    }

    public int getPlayersWhoCanSee(Player vanishedPlayer) {
        int count = 0;
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!online.equals(vanishedPlayer) && online.hasPermission("dmb.vanish.see")) {
                count++;
            }
        }
        return count;
    }

    private void hide(Player p) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(p)) continue;
            if (other.hasPermission("dmb.vanish.see")) other.showPlayer(plugin, p);
            else other.hidePlayer(plugin, p);
        }
    }

    private void show(Player p) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            other.showPlayer(plugin, p);
        }
    }

    public void sendFakeQuit(Player p) {
        broadcastFakeQuit(SkinCommand.getVisibleName(plugin, p));
    }

    private void sendFakeJoin(Player p) {
        broadcastFakeJoin(SkinCommand.getVisibleName(plugin, p));
    }

    /** Announces an appearance change as the old visible identity leaving and the new one joining. */
    public void announceIdentityChange(Player p, String previousName, String currentName) {
        // An invisible player must not reveal a name switch to normal players.
        if (isVanished(p)) return;
        broadcastFakeQuit(previousName);
        broadcastFakeJoin(currentName);
    }

    private void broadcastFakeQuit(String visibleName) {
        String message = language.getMessage("minecraft.vanish.fake-quit")
                .replace("{player}", visibleName);
        Bukkit.broadcastMessage(message);
    }

    private void broadcastFakeJoin(String visibleName) {
        String message = language.getMessage("minecraft.vanish.fake-join")
                .replace("{player}", visibleName);
        Bukkit.broadcastMessage(message);
    }

    public void cleanup(Player p) {
        vanishedPlayers.remove(p.getUniqueId());
        plugin.getModeStatusBossBar().remove(p);
    }

    /** Whether a viewer may receive a vanished player's plugin-originated output. */
    public boolean canSee(Player viewer, Player source) {
        return !isVanished(source) || viewer.equals(source) || viewer.hasPermission("dmb.vanish.see");
    }

    /** Re-applies Paper's entity visibility after respawn or world recreation. */
    public void refreshVisibility(Player player) {
        if (isVanished(player)) hide(player);
        else if (player.hasPermission("dmb.vanish.see")) showVanishedToStaff(player);
        else hideAllVanishedFrom(player);
    }

    public void shutdown() {
        vanishedPlayers.clear();
    }

    /**
     * Zeigt einen Vanish-Spieler für ein anderes Team-Mitglied
     * Wird beim Join aufgerufen
     */
    public void showVanishedToStaff(Player staff) {
        if (!staff.hasPermission("dmb.vanish.see")) return;

        for (Player vanishedPlayer : getVanishedPlayers()) {
            staff.showPlayer(plugin, vanishedPlayer);
        }
    }

    /**
     * NEU: Versteckt alle vanished Spieler vor einem bestimmten Spieler
     * Wird beim Join aufgerufen für normale Spieler
     */
    public void hideAllVanishedFrom(Player player) {
        for (Player vanishedPlayer : getVanishedPlayers()) {
            player.hidePlayer(plugin, vanishedPlayer);
        }
    }

}
