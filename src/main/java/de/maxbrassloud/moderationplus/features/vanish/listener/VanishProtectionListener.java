package de.maxbrassloud.moderationplus.features.vanish.listener;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.vanish.service.VanishManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

/**
 * Blocks actions that would reveal a vanished moderator through a client-side
 * entity or effect packet. Block and inventory changes are intentionally not
 * cancelled: they are applied by the server and clients receive only the
 * resulting authoritative world/inventory update.
 */
public final class VanishProtectionListener implements Listener {
    private final ModerationPlusPlugin plugin;
    private final VanishManager vanish;

    public VanishProtectionListener(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
        this.vanish = plugin.getVanishmanager();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityInteraction(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        if (clicked instanceof Player vanished && vanish.isVanished(vanished)
                && !event.getPlayer().hasPermission("dmb.vanish.see")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player attacker && vanish.isVanished(attacker)
                && event.getEntity() instanceof Player victim && !victim.hasPermission("dmb.vanish.see")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        Projectile projectile = event.getEntity();
        if (projectile.getShooter() instanceof Player player && vanish.isVanished(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemDrop(PlayerDropItemEvent event) {
        if (vanish.isVanished(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> vanish.refreshVisibility(event.getPlayer()));
    }
}
