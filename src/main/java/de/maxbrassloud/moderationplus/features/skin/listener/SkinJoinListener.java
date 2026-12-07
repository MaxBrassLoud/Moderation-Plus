package de.maxbrassloud.moderationplus.features.skin.listener;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.skin.command.SkinCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Applies a moderator's saved skin after Paper has completed the join profile setup. */
public final class SkinJoinListener implements Listener {
    private final ModerationPlusPlugin plugin;

    public SkinJoinListener(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            SkinCommand.restoreSavedSkin(plugin, event.getPlayer());
            if (plugin.getPacketEventsSkinBridge() != null) {
                for (org.bukkit.entity.Player player : plugin.getServer().getOnlinePlayers()) {
                    plugin.getPacketEventsSkinBridge().refreshForViewer(player, event.getPlayer());
                }
            }
        }, 1L);
    }
}
