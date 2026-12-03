package de.maxbrassloud.moderationplus.features.discord.command;

import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;

/** Registers the Discord entry point for linking a Minecraft account. */
public final class AccountLinkSlashCommand {
    private AccountLinkSlashCommand() { }

    public static CommandData getCommandData() {
        return Commands.slash("link", "Verknüpfe deinen Discord-Account mit Minecraft");
    }
}
