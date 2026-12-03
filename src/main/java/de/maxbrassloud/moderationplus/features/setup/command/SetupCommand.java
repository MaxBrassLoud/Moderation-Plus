package de.maxbrassloud.moderationplus.features.setup.command;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.web.service.WebPermissionManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.List;

/** Administration command for the optional Discord bot and web dashboard. */
public final class SetupCommand implements CommandExecutor, TabCompleter {
    private static final String PERMISSION = "dmb.setup";
    private static final String WEB_PERMISSION = "dmb.webpermission";
    private final ModerationPlusPlugin plugin;
    private final WebPermissionManager webPermissions;

    public SetupCommand(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
        this.webPermissions = plugin.getWebPermissionManager();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        boolean webPermissionRequest = args.length > 0 && (args[0].equalsIgnoreCase("webpermission")
                || args[0].equalsIgnoreCase("webperm") || args[0].equalsIgnoreCase("wp"));
        if (!sender.hasPermission(PERMISSION) && !(webPermissionRequest && sender.hasPermission(WEB_PERMISSION))) {
            sender.sendMessage("§cDafür fehlt dir die Berechtigung §edmb.setup§c.");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("status")) {
            sendStatus(sender);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "discord" -> handleDiscord(sender, args);
            case "web" -> handleWeb(sender, args);
            case "webpermission", "webperm", "wp" -> handleWebPermission(sender, args);
            default -> sendUsage(sender);
        }
        return true;
    }

    private void handleDiscord(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("§e/setup discord <start|restart|guild|channel>");
            return;
        }
        switch (args[1].toLowerCase()) {
            case "start" -> {
                if (plugin.startDiscordBot()) {
                    sender.sendMessage("§aDiscord-Bot wurde gestartet.");
                } else {
                    sender.sendMessage("§cBot konnte nicht gestartet werden. Prüfe den Bot-Token in der config.yml.");
                }
            }
            case "restart" -> {
                if (plugin.restartDiscordBot()) {
                    sender.sendMessage("§aDiscord-Bot wurde neu gestartet.");
                } else {
                    sender.sendMessage("§cBot konnte nicht gestartet werden. Prüfe die Konfiguration in der Konsole.");
                }
            }
            case "guild" -> {
                if (!requireValue(sender, args, "§e/setup discord guild <Server-ID>")) return;
                saveValue("discord.guild-id", args[2]);
                sender.sendMessage("§aDiscord-Server-ID gespeichert. Nutze §e/setup discord restart§a zum Anwenden.");
            }
            case "channel" -> {
                if (!requireValue(sender, args, "§e/setup discord channel <Kanal-ID>")) return;
                saveValue("discord.whitelist-channel", args[2]);
                sender.sendMessage("§aWhitelist-Kanal-ID gespeichert. Nutze §e/setup discord restart§a zum Anwenden.");
            }
            default -> sender.sendMessage("§e/setup discord <start|restart|guild|channel>");
        }
    }

    private void handleWeb(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("§e/setup web <start|stop|restart|port|client-id|redirect>");
            return;
        }
        switch (args[1].toLowerCase()) {
            case "start" -> sendWebResult(sender, plugin.startWebServer(), "gestartet");
            case "stop" -> {
                plugin.stopWebServer();
                sender.sendMessage("§aWebseite wurde gestoppt.");
            }
            case "restart" -> sendWebResult(sender, plugin.restartWebServer(), "neu gestartet");
            case "port" -> configurePort(sender, args);
            case "client-id" -> {
                if (!requireValue(sender, args, "§e/setup web client-id <Discord-Client-ID>")) return;
                saveValue("web.discord.client-id", args[2]);
                sender.sendMessage("§aDiscord-Client-ID gespeichert. Nutze §e/setup web restart§a zum Anwenden.");
            }
            case "redirect" -> {
                if (!requireValue(sender, args, "§e/setup web redirect <OAuth-Redirect-URL>")) return;
                saveValue("web.discord.redirect-uri", args[2]);
                sender.sendMessage("§aOAuth-Redirect-URL gespeichert. Nutze §e/setup web restart§a zum Anwenden.");
            }
            default -> sender.sendMessage("§e/setup web <start|stop|restart|port|client-id|redirect>");
        }
    }

    private void handleWebPermission(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("§cBenutzung: §e/setup webpermission <grant|remove> <Spieler>");
            return;
        }
        String action = args[1].toLowerCase();
        if (!action.equals("grant") && !action.equals("remove")) {
            sender.sendMessage("§cAktion muss §egrant §coder §eremove §csein.");
            return;
        }

        @SuppressWarnings("deprecation")
        OfflinePlayer target = Bukkit.getOfflinePlayer(args[2]);
        if (!target.hasPlayedBefore() && !target.isOnline()) {
            sender.sendMessage("§cSpieler §e" + args[2] + " §cwurde nie auf dem Server gesehen!");
            return;
        }

        String targetName = target.getName() != null ? target.getName() : args[2];
        if (action.equals("grant")) {
            if (!webPermissions.hasDiscordLink(target.getUniqueId(), targetName)) {
                sender.sendMessage("§c§e" + targetName + " §chat keinen verknüpften Discord-Account!");
                sender.sendMessage("§7Der Spieler muss zuerst in Discord §f/link §7und danach im Spiel §f/link <Code> §7nutzen.");
                return;
            }
            String grantedBy = sender instanceof Player player ? player.getName() : "Konsole";
            if (!webPermissions.grantPermission(target.getUniqueId(), targetName, grantedBy)) {
                sender.sendMessage("§c✘ Fehler beim Gewähren des Dashboard-Zugangs. Siehe Konsole.");
                return;
            }
            sender.sendMessage("§a✓ Dashboard-Zugang für §e" + targetName + " §agewährt!");
            Player online = Bukkit.getPlayer(target.getUniqueId());
            if (online != null) online.sendMessage("§a✓ Dir wurde Zugang zum Web-Dashboard gewährt.");
            return;
        }

        if (webPermissions.revokePermission(target.getUniqueId(), targetName)) {
            sender.sendMessage("§a✓ Dashboard-Zugang für §e" + targetName + " §aentfernt!");
        } else {
            sender.sendMessage("§c✘ §e" + targetName + " §chat keinen Dashboard-Zugang.");
        }
    }

    private void configurePort(CommandSender sender, String[] args) {
        if (!requireValue(sender, args, "§e/setup web port <1-65535>")) return;
        try {
            int port = Integer.parseInt(args[2]);
            if (port < 1 || port > 65535) throw new NumberFormatException();
            saveValue("web.port", port);
            sender.sendMessage("§aWeb-Port §e" + port + " §agespeichert. Die Webseite wird jetzt neu gestartet.");
            sendWebResult(sender, plugin.restartWebServer(), "neu gestartet");
        } catch (NumberFormatException exception) {
            sender.sendMessage("§cDer Port muss zwischen 1 und 65535 liegen.");
        }
    }

    private void sendWebResult(CommandSender sender, boolean success, String action) {
        if (success) {
            int port = plugin.getWebServer().getPort();
            sender.sendMessage("§aWebseite wurde " + action + ": §ehttp://localhost:" + port);
        } else {
            sender.sendMessage("§cWebseite konnte nicht gestartet werden. Prüfe, ob der Port bereits belegt ist.");
        }
    }

    private boolean requireValue(CommandSender sender, String[] args, String usage) {
        if (args.length >= 3 && !args[2].isBlank()) return true;
        sender.sendMessage("§cBenutzung: " + usage);
        return false;
    }

    private void saveValue(String path, Object value) {
        plugin.getConfig().set(path, value);
        plugin.saveConfig();
    }

    private void sendStatus(CommandSender sender) {
        String token = plugin.getConfig().getString("discord.bot-token", "");
        boolean discordConfigured = !token.isBlank() && !token.startsWith("DEIN_");
        String clientId = plugin.getConfig().getString("web.discord.client-id", "");
        String clientSecret = plugin.getConfig().getString("web.discord.client-secret", "");
        boolean oauthConfigured = configured(clientId) && configured(clientSecret);
        boolean webRunning = plugin.getWebServer() != null && plugin.getWebServer().isRunning();

        sender.sendMessage("§6§l━━━━━━ Moderation-Plus Setup ━━━━━━");
        sender.sendMessage("§7Discord: " + (discordConfigured ? "§akonfiguriert" : "§cnicht konfiguriert"));
        sender.sendMessage("§7Discord OAuth: " + (oauthConfigured ? "§akonfiguriert" : "§cnicht vollständig konfiguriert"));
        sender.sendMessage("§7Webseite: " + (webRunning ? "§aläuft" : "§cgestoppt")
                + " §8(Port " + plugin.getConfig().getInt("web.port", 8080) + ")");
        sender.sendMessage("§e/setup discord start §7– Bot mit gespeichertem Token starten");
        sender.sendMessage("§e/setup web restart §7– Webseite neu starten");
        sender.sendMessage("§e/setup web port <Port> §7– Port setzen und neu starten");
        sender.sendMessage("§e/setup webpermission grant <Spieler> §7– Dashboard-Zugang gewähren");
        sender.sendMessage("§7Token und OAuth-Client-Secret: §f"
                + new File(plugin.getDataFolder(), "config.yml").getPath());
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage("§e/setup [status]");
        sender.sendMessage("§e/setup discord <start|restart|guild|channel>");
        sender.sendMessage("§e/setup web <start|stop|restart|port|client-id|redirect>");
        sender.sendMessage("§e/setup webpermission <grant|remove> <Spieler>");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERMISSION) && !sender.hasPermission(WEB_PERMISSION)) return List.of();
        if (args.length == 1) return prefix(args[0], List.of("status", "discord", "web", "webpermission"));
        if (args.length == 2 && args[0].equalsIgnoreCase("discord")) {
            return prefix(args[1], List.of("start", "restart", "guild", "channel"));
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("web")) {
            return prefix(args[1], List.of("start", "stop", "restart", "port", "client-id", "redirect"));
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("webpermission")
                || args[0].equalsIgnoreCase("webperm") || args[0].equalsIgnoreCase("wp"))) {
            return prefix(args[1], List.of("grant", "remove"));
        }
        if (args.length == 3 && (args[0].equalsIgnoreCase("webpermission")
                || args[0].equalsIgnoreCase("webperm") || args[0].equalsIgnoreCase("wp"))) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(name -> name.toLowerCase().startsWith(args[2].toLowerCase())).toList();
        }
        return List.of();
    }

    private List<String> prefix(String input, List<String> options) {
        return options.stream().filter(option -> option.startsWith(input.toLowerCase())).toList();
    }

    private boolean configured(String value) {
        return value != null && !value.isBlank() && !value.startsWith("DEIN_");
    }
}
