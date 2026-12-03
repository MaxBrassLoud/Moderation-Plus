package de.maxbrassloud.moderationplus.features.maintenance.command;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.maintenance.MaintenanceManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public final class MaintenanceCommand implements CommandExecutor, TabCompleter {
    private final MaintenanceManager maintenance;
    public MaintenanceCommand(ModerationPlusPlugin plugin) { this.maintenance = plugin.getMaintenanceManager(); }
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("dmb.maintenance")) { sender.sendMessage("§cDafür hast du keine Berechtigung."); return true; }
        if (args.length == 0) { usage(sender, label); return true; }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "on" -> activate(sender, args);
            case "schedule" -> schedule(sender, args);
            case "off", "cancel" -> { maintenance.stop(); sender.sendMessage("§aWartungsmodus bzw. Planung beendet."); }
            case "reason" -> { if (args.length < 2) usage(sender, label); else { maintenance.setReason(join(args, 1)); sender.sendMessage("§aGrund gespeichert."); } }
            case "motd" -> { if (args.length < 2) usage(sender, label); else { maintenance.setMaintenanceMotd(join(args, 1)); sender.sendMessage("§aWartungs-MOTD gespeichert."); } }
            case "normalmotd" -> { if (args.length < 2) usage(sender, label); else { maintenance.setNormalMotd(join(args, 1)); sender.sendMessage("§aNormale MOTD gespeichert."); } }
            case "add" -> allow(sender, args);
            case "remove" -> { if (args.length < 2) usage(sender, label); else sender.sendMessage(maintenance.removeAllowedPlayer(args[1]) ? "§aFreigabe entfernt." : "§cKeine Freigabe gefunden."); }
            case "status" -> status(sender);
            case "help" -> help(sender, label);
            default -> usage(sender, label);
        }
        return true;
    }
    private void activate(CommandSender sender, String[] args) {
        Long duration = args.length > 1 ? parseDurationMillis(args[1]) : null;
        int reasonStart = duration == null ? 1 : 2;
        maintenance.start(duration, args.length > reasonStart ? join(args, reasonStart) : maintenance.getReason());
        sender.sendMessage("§aWartungsmodus aktiviert." + (duration == null ? "" : " §7Dauer: §f" + maintenance.formatDuration(duration)));
    }
    private void schedule(CommandSender sender, String[] args) {
        if (args.length < 2) { usage(sender, "maintenance"); return; }
        Long startIn = parseDurationMillis(args[1]);
        if (startIn == null) { sender.sendMessage("§cUngültiger Startzeitraum. Beispiel: 10m"); return; }
        Long duration = args.length > 2 ? parseDurationMillis(args[2]) : null;
        int reasonStart = duration == null ? 2 : 3;
        String reason = args.length > reasonStart ? join(args, reasonStart) : maintenance.getReason();
        maintenance.schedule(System.currentTimeMillis() + startIn, duration, reason);
        sender.sendMessage("§aWartung geplant für §f" + maintenance.formatDuration(startIn) + "§a. Grund: §f" + reason);
    }
    private void allow(CommandSender sender, String[] args) {
        if (args.length < 2) { usage(sender, "maintenance"); return; }
        Long duration = args.length > 2 ? parseDurationMillis(args[2]) : null;
        if (args.length > 2 && duration == null) { sender.sendMessage("§cUngültige Dauer. Beispiel: 2h"); return; }
        sender.sendMessage(maintenance.allowPlayer(args[1], sender.getName(), duration == null ? null : System.currentTimeMillis() + duration) ? "§a" + args[1] + " darf während der Wartung beitreten." : "§cFreigabe konnte nicht gespeichert werden.");
    }
    private void status(CommandSender sender) {
        sender.sendMessage("§7Wartungsmodus: " + (maintenance.isEnabled() ? "§aaktiv" : "§cinaktiv"));
        if (maintenance.getScheduledAt() != null) sender.sendMessage("§7Beginnt in: §f" + maintenance.formatDuration(maintenance.getScheduledAt() - System.currentTimeMillis()));
        if (maintenance.getEndsAt() != null) sender.sendMessage("§7Restdauer: §f" + maintenance.formatDuration(maintenance.getEndsAt() - System.currentTimeMillis()));
        sender.sendMessage("§7Grund: §f" + maintenance.getReason());
        List<String> allowed = maintenance.getAllowedPlayers().stream().map(entry -> entry.playerName()).collect(Collectors.toList());
        if (!allowed.isEmpty()) sender.sendMessage("§7Freigegeben: §f" + String.join(", ", allowed));
    }
    private void usage(CommandSender sender, String label) {
        sender.sendMessage("§6Maintenance §8– §e/" + label + " help §7für Erklärungen");
        sender.sendMessage("§e/" + label + " on [Dauer] [Grund]");
        sender.sendMessage("§e/" + label + " schedule <Start-in> [Dauer] [Grund]");
        sender.sendMessage("§e/" + label + " add <Spieler> [Dauer] | remove <Spieler>");
        sender.sendMessage("§e/" + label + " reason <Grund> | motd <Text> | normalmotd <Text> | status | off");
    }
    private void help(CommandSender sender, String label) {
        sender.sendMessage("§6§lMaintenance Mode");
        sender.sendMessage("§e/" + label + " on [Dauer] [Grund] §8– §7Startet sofort und kickt Nicht-Teammitglieder.");
        sender.sendMessage("§e/" + label + " schedule <Start-in> [Dauer] [Grund] §8– §7Plant eine Wartung, z. B. 10m 2h Update.");
        sender.sendMessage("§e/" + label + " add/remove §8– §7Erlaubt bzw. entfernt einen Spieler für die Wartung.");
        sender.sendMessage("§e/" + label + " reason <Grund> §8– §7Ändert den Grund für MOTD und Kick-Nachricht.");
        sender.sendMessage("§e/" + label + " motd/normalmotd §8– §7Ändert die angezeigte Serverlisten-Nachricht.");
        sender.sendMessage("§7Dauer-Format: §f30m§7, §f2h§7, §f1d12h§7 oder §f45s");
    }
    private String join(String[] args, int start) { return String.join(" ", Arrays.copyOfRange(args, start, args.length)); }
    private Long parseDurationMillis(String input) {
        if (input == null) return null;
        long seconds = 0; StringBuilder number = new StringBuilder();
        for (char character : input.toLowerCase(Locale.ROOT).toCharArray()) {
            if (Character.isDigit(character)) number.append(character);
            else if (character == 'd' || character == 'h' || character == 'm' || character == 's') {
                if (number.isEmpty()) return null;
                try { long value = Long.parseLong(number.toString()); seconds = Math.addExact(seconds, switch (character) { case 'd' -> Math.multiplyExact(value, 86400L); case 'h' -> Math.multiplyExact(value, 3600L); case 'm' -> Math.multiplyExact(value, 60L); default -> value; }); }
                catch (ArithmeticException | NumberFormatException exception) { return null; }
                number.setLength(0);
            } else return null;
        }
        try { return number.isEmpty() && seconds > 0 ? Math.multiplyExact(seconds, 1000L) : null; } catch (ArithmeticException exception) { return null; }
    }
    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("dmb.maintenance")) return Collections.emptyList();
        if (args.length == 1) return matching(args[0], "on", "schedule", "off", "cancel", "reason", "add", "remove", "status", "motd", "normalmotd", "help");
        String subcommand = args[0].toLowerCase(Locale.ROOT);
        if ((subcommand.equals("on") || subcommand.equals("schedule")) && args.length == 2) return matching(args[1], durations());
        if (subcommand.equals("schedule") && args.length == 3) return matching(args[2], durations());
        if (subcommand.equals("add") && args.length == 2) return matching(args[1], Bukkit.getOnlinePlayers().stream().map(player -> player.getName()).toList());
        if (subcommand.equals("add") && args.length == 3) return matching(args[2], durations());
        if (subcommand.equals("remove") && args.length == 2) return matching(args[1], maintenance.getAllowedPlayers().stream().map(entry -> entry.playerName()).toList());
        return Collections.emptyList();
    }
    private List<String> durations() { return Arrays.asList("15m", "30m", "1h", "2h", "4h", "12h", "1d"); }
    private List<String> matching(String input, String... values) { return matching(input, Arrays.asList(values)); }
    private List<String> matching(String input, List<String> values) { return values.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(input.toLowerCase(Locale.ROOT))).toList(); }
}
