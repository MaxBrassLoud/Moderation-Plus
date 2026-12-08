package de.maxbrassloud.moderationplus.features.resourcepack.listener;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Delivers the bundled rank-icon pack after a player has joined. */
public final class ResourcePackListener implements Listener {
    private final ModerationPlusPlugin plugin;

    public ResourcePackListener(ModerationPlusPlugin plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        plugin.getResourcePackManager().sendOnJoin(event.getPlayer());
    }
}
