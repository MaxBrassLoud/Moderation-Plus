package de.maxbrassloud.moderationplus.features.link.command;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.link.service.AccountLinkManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Minecraft half of the Discord account-link flow. */
public final class LinkCommand implements CommandExecutor {
    private final ModerationPlusPlugin plugin;

    public LinkCommand(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Dieser Befehl kann nur im Spiel verwendet werden.");
            return true;
        }
        if (args.length != 1) {
            player.sendMessage("§eBenutzung: §f/link <Code>");
            player.sendMessage("§7Den Code erhältst du über den Discord-Befehl §f/link§7.");
            return true;
        }

        AccountLinkManager.ClaimResult result = plugin.getAccountLinkManager().claim(player, args[0]);
        switch (result) {
            case SUCCESS -> player.sendMessage("§a✓ Dein Minecraft- und Discord-Account wurden verknüpft.");
            case INVALID -> player.sendMessage("§cDer Link-Code ist ungültig oder wurde bereits verwendet.");
            case EXPIRED -> player.sendMessage("§cDer Link-Code ist abgelaufen. Erstelle auf Discord einen neuen mit §f/link§c.");
            case DATABASE_ERROR -> player.sendMessage("§cDie Verknüpfung konnte nicht gespeichert werden. Bitte versuche es erneut.");
        }
        return true;
    }
}
