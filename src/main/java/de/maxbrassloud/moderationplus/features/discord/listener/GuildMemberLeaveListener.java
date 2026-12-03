package de.maxbrassloud.moderationplus.features.discord.listener;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRemoveEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;

public class GuildMemberLeaveListener extends ListenerAdapter {

    private final ModerationPlusPlugin plugin;

    public GuildMemberLeaveListener(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onGuildMemberRemove(GuildMemberRemoveEvent event) {
        String discordId = event.getUser().getId();

        // Asynchron verarbeiten
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            plugin.getWhitelistManager().handleDiscordLeave(discordId);
        });
    }
}