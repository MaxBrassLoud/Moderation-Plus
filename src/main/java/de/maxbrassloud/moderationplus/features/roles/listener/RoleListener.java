package de.maxbrassloud.moderationplus.features.roles.listener;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Attaches role permissions before access checks and refreshes formatting on every join. */
public final class RoleListener implements Listener {
    private final ModerationPlusPlugin plugin;

    public RoleListener(ModerationPlusPlugin plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLogin(PlayerLoginEvent event) {
        plugin.getRoleManager().apply(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        plugin.getRoleManager().apply(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.getRoleManager().release(event.getPlayer());
    }
}
