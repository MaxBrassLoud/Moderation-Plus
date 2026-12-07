package de.maxbrassloud.moderationplus.features.skin.listener;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.skin.command.SkinCommand;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

/** Replaces account names in vanilla death messages with their current visible identities. */
public final class IdentityDeathListener implements Listener {
    private final ModerationPlusPlugin plugin;

    public IdentityDeathListener(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    // A death-message component may be finalized by another listener after
    // HIGHEST. Run last so the identity shown to players stays consistent.
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Component original = event.deathMessage();
        if (original == null) return;

        Player victim = event.getEntity();
        Component rewritten = replaceIdentity(original, victim);

        Player killer = victim.getKiller();
        if (killer != null && !killer.equals(victim)) {
            rewritten = replaceIdentity(rewritten, killer);
        }

        if (!rewritten.equals(original)) {
            event.deathMessage(rewritten);
        }
    }

    private Component replaceIdentity(Component message, Player player) {
        String visibleName = SkinCommand.getVisibleName(plugin, player);
        return visibleName.equals(player.getName())
                ? message
                : message.replaceText(TextReplacementConfig.builder()
                        .matchLiteral(player.getName())
                        .replacement(Component.text(visibleName))
                        .build());
    }
}
