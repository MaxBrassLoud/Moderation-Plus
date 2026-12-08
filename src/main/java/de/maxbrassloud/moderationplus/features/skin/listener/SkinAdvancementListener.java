package de.maxbrassloud.moderationplus.features.skin.listener;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.skin.command.SkinCommand;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;

/** Replaces an aliased player's real name in vanilla advancement announcements. */
public final class SkinAdvancementListener implements Listener {
    private final ModerationPlusPlugin plugin;

    public SkinAdvancementListener(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAdvancementDone(PlayerAdvancementDoneEvent event) {
        String alias = SkinCommand.getAlias(plugin, event.getPlayer());
        Component message = event.message();
        if (alias == null || message == null) return;

        event.message(message.replaceText(TextReplacementConfig.builder()
                .matchLiteral(event.getPlayer().getName())
                .replacement(Component.text(alias))
                .build()));
    }
}
