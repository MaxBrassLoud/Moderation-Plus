package de.maxbrassloud.moderationplus.api;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Lets an OP create or replace only their own panel password. */
public final class ApiUserCommand implements CommandExecutor {
    private final ModerationPlusPlugin plugin;
    public ApiUserCommand(ModerationPlusPlugin plugin) { this.plugin = plugin; }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) { sender.sendMessage("§cDieser Befehl kann nur im Spiel verwendet werden."); return true; }
        if (!player.isOp()) { player.sendMessage("§cNur OPs dürfen einen Panel-Zugang anlegen."); return true; }
        if (args.length != 1) { player.sendMessage("§eVerwendung: /apiuser <Passwort>  §7(mindestens 12 Zeichen)"); return true; }
        try {
            plugin.getApiPanelAccessManager().setPassword(player.getName(), args[0]);
            plugin.getRestApiServer().start();
            player.sendMessage("§aPanel-Zugang für §f" + player.getName() + " §awurde gespeichert.");
        } catch (IllegalArgumentException exception) { player.sendMessage("§c" + exception.getMessage()); }
        return true;
    }
}
