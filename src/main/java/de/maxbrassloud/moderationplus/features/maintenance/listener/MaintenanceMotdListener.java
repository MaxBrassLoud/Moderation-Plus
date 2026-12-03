package de.maxbrassloud.moderationplus.features.maintenance.listener;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerListPingEvent;

/** Renders the remaining maintenance time freshly for every server-list ping. */
public final class MaintenanceMotdListener implements Listener {
    private final ModerationPlusPlugin plugin;
    public MaintenanceMotdListener(ModerationPlusPlugin plugin) { this.plugin = plugin; }
    @EventHandler public void onPing(ServerListPingEvent event) { event.setMotd(plugin.getMaintenanceManager().getCurrentMotd()); }
}
