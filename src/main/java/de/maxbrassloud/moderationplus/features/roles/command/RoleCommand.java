package de.maxbrassloud.moderationplus.features.roles.command;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.roles.service.RoleManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Administrative role assignment and inspection command. Role definitions themselves stay in roles.yml. */
public final class RoleCommand implements CommandExecutor, TabCompleter {
    private static final String PERMISSION = "dmb.role.manage";
    private final RoleManager roles;

    public RoleCommand(ModerationPlusPlugin plugin) { this.roles = plugin.getRoleManager(); }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            sender.sendMessage("§cDafür hast du keine Berechtigung.");
            return true;
        }
        if (args.length == 0) { help(sender, label); return true; }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "help" -> help(sender, label);
            case "list" -> list(sender);
            case "info" -> info(sender, args);
            case "set" -> set(sender, args);
            case "add" -> add(sender, args);
            case "remove" -> remove(sender, args);
            case "clear" -> clear(sender, args);
            case "reload" -> reload(sender);
            case "permissions" -> permissions(sender, args);
            default -> help(sender, label);
        }
        return true;
    }

    private void list(CommandSender sender) {
        if (roles.roleNames().isEmpty()) { sender.sendMessage("§cKeine Rollen in roles.yml gefunden."); return; }
        sender.sendMessage("§6Rollen §8(§7Name / Gewicht§8):");
        for (String name : roles.roleNames()) {
            RoleManager.RoleDefinition role = roles.role(name);
            sender.sendMessage("§e- " + role.name() + " §8/ §f" + role.weight()
                    + (roles.isDefaultRole(name) ? " §7(Standard)" : ""));
        }
    }

    private void info(CommandSender sender, String[] args) {
        if (args.length != 2) { sender.sendMessage("§e/role info <Rolle>"); return; }
        RoleManager.RoleDefinition role = roles.role(args[1]);
        if (role == null) { unknownRole(sender, args[1]); return; }
        sender.sendMessage("§6Rolle §e" + role.name() + " §8– §7Gewicht: §f" + role.weight());
        sender.sendMessage("§7Berechtigungen (" + role.permissions().size() + "): §f"
                + (role.permissions().isEmpty() ? "keine" : String.join(", ", role.permissions())));
    }

    private void set(CommandSender sender, String[] args) {
        if (args.length < 3) { sender.sendMessage("§e/role set <Spieler> <Rolle> [weitere Rolle]"); return; }
        Collection<String> requested = Arrays.asList(Arrays.copyOfRange(args, 2, args.length));
        for (String role : requested) if (roles.role(role) == null || roles.isDefaultRole(role)) { unknownRole(sender, role); return; }
        OfflinePlayer player = Bukkit.getOfflinePlayer(args[1]);
        roles.setRoles(player, requested);
        sender.sendMessage("§aRollen von §f" + displayName(player, args[1]) + "§a gesetzt: §f" + String.join(", ", requested));
    }

    private void add(CommandSender sender, String[] args) {
        if (args.length != 3) { sender.sendMessage("§e/role add <Spieler> <Rolle>"); return; }
        if (!roles.addRole(Bukkit.getOfflinePlayer(args[1]), args[2])) { unknownRole(sender, args[2]); return; }
        sender.sendMessage("§aRolle §f" + args[2] + " §afür §f" + args[1] + " §avergeben.");
    }

    private void remove(CommandSender sender, String[] args) {
        if (args.length != 3) { sender.sendMessage("§e/role remove <Spieler> <Rolle>"); return; }
        if (!roles.removeRole(Bukkit.getOfflinePlayer(args[1]), args[2])) {
            sender.sendMessage("§cDiese Rolle ist nicht explizit vergeben oder ist die Standardrolle.");
            return;
        }
        sender.sendMessage("§aRolle §f" + args[2] + " §avon §f" + args[1] + " §aentfernt.");
    }

    private void clear(CommandSender sender, String[] args) {
        if (args.length != 2) { sender.sendMessage("§e/role clear <Spieler>"); return; }
        roles.clearRoles(Bukkit.getOfflinePlayer(args[1]));
        sender.sendMessage("§aAlle expliziten Rollen von §f" + args[1] + " §aentfernt.");
    }

    private void reload(CommandSender sender) {
        try {
            roles.reload();
            sender.sendMessage("§aRollen, Berechtigungsübersicht und alle Online-Spieler wurden aktualisiert.");
        } catch (RuntimeException exception) {
            sender.sendMessage("§cRollen konnten nicht geladen werden. Details stehen in der Konsole.");
            throw exception;
        }
    }

    private void permissions(CommandSender sender, String[] args) {
        String filter = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        List<String> matching = roles.availablePermissionNodes().stream()
                .filter(node -> node.toLowerCase(Locale.ROOT).contains(filter)).limit(25).toList();
        sender.sendMessage("§6Verfügbare Berechtigungen" + (filter.isEmpty() ? "" : " §7für §f" + filter) + "§6:");
        sender.sendMessage(matching.isEmpty() ? "§7Keine Treffer." : "§f" + String.join("§7, §f", matching));
        if (matching.size() == 25) sender.sendMessage("§7Anzeige auf 25 Treffer begrenzt. Nutze einen genaueren Filter oder available-permissions.yml.");
    }

    private void help(CommandSender sender, String label) {
        sender.sendMessage("§6§lModeration-Plus Rollen");
        sender.sendMessage("§e/" + label + " list|info <Rolle>|permissions [Filter]");
        sender.sendMessage("§e/" + label + " set <Spieler> <Rolle> [weitere Rolle]");
        sender.sendMessage("§e/" + label + " add|remove <Spieler> <Rolle> §8| §e/" + label + " clear <Spieler>");
        sender.sendMessage("§e/" + label + " reload §8– §7Rollen aus roles.yml neu laden");
    }

    private void unknownRole(CommandSender sender, String name) {
        sender.sendMessage("§cUnbekannte oder nicht vergebbare Rolle: §f" + name + "§c. Siehe /role list.");
    }

    private String displayName(OfflinePlayer player, String fallback) { return player.getName() == null ? fallback : player.getName(); }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERMISSION)) return Collections.emptyList();
        if (args.length == 1) return matching(args[0], List.of("list", "info", "set", "add", "remove", "clear", "reload", "permissions", "help"));
        String action = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && List.of("set", "add", "remove", "clear").contains(action)) {
            return matching(args[1], Bukkit.getOnlinePlayers().stream().map(player -> player.getName()).toList());
        }
        if (args.length == 2 && action.equals("info")) return matching(args[1], roles.roleNames());
        if (args.length == 3 && List.of("set", "add", "remove").contains(action)) return matching(args[2], roles.roleNames());
        if (args.length > 3 && action.equals("set")) return matching(args[args.length - 1], roles.roleNames());
        if (args.length == 2 && action.equals("permissions")) return matching(args[1], roles.availablePermissionNodes());
        return Collections.emptyList();
    }

    private List<String> matching(String input, List<String> choices) {
        String normalized = input.toLowerCase(Locale.ROOT);
        return choices.stream().filter(choice -> choice.toLowerCase(Locale.ROOT).startsWith(normalized)).limit(100).toList();
    }
}
