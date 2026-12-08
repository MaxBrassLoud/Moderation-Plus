package de.maxbrassloud.moderationplus.features.roles.service;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.skin.command.SkinCommand;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * File-backed roles with Bukkit permission attachments. An attachment is part of
 * Bukkit's normal permission calculation, so permission nodes owned by other
 * plugins work as long as those plugins use {@link Player#hasPermission(String)}.
 */
public final class RoleManager {
    private static final String TEAM_PREFIX = "mpr";
    private static final LegacyComponentSerializer FORMAT = LegacyComponentSerializer.legacyAmpersand();
    private static final Pattern ROLE_NAME = Pattern.compile("[a-z0-9_-]{1,32}");

    private final ModerationPlusPlugin plugin;
    private final File rolesFile;
    private final File discoveredPermissionsFile;
    private final Map<String, RoleDefinition> roles = new LinkedHashMap<>();
    private final Map<UUID, Set<String>> assignments = new HashMap<>();
    private final Map<UUID, PermissionAttachment> attachments = new HashMap<>();

    private YamlConfiguration configuration;
    private String defaultRole;

    public RoleManager(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
        this.rolesFile = new File(plugin.getDataFolder(), "roles.yml");
        this.discoveredPermissionsFile = new File(plugin.getDataFolder(), "available-permissions.yml");
    }

    public void initialize() {
        plugin.saveResource("roles.yml", false);
        reload();
    }

    /** Reloads role definitions, writes the current Bukkit permission registry and reapplies every online player. */
    public void reload() {
        configuration = YamlConfiguration.loadConfiguration(rolesFile);
        loadRoles();
        writeAvailablePermissions();
        refreshAll();
    }

    private void loadRoles() {
        roles.clear();
        assignments.clear();

        defaultRole = normalize(configuration.getString("settings.default-role", ""));
        ConfigurationSection rolesSection = configuration.getConfigurationSection("roles");
        if (rolesSection != null) {
            for (String key : rolesSection.getKeys(false)) {
                ConfigurationSection section = rolesSection.getConfigurationSection(key);
                if (section == null) continue;

                String name = normalize(section.getString("role.name", key));
                if (name.isEmpty()) {
                    plugin.getLogger().warning("Rolle '" + key + "' wurde übersprungen: role.name fehlt.");
                    continue;
                }
                if (roles.containsKey(name)) {
                    plugin.getLogger().warning("Rolle '" + name + "' wurde doppelt definiert und übersprungen.");
                    continue;
                }

                roles.put(name, new RoleDefinition(
                        name,
                        section.getInt("role.weight", 0),
                        section.getString("prefix.tab", ""),
                        section.getString("prefix.chat", ""),
                        section.getString("prefix.nameplate", ""),
                        section.getString("suffix.tab", ""),
                        section.getString("suffix.chat", ""),
                        section.getString("suffix.nameplate", ""),
                        List.copyOf(section.getStringList("permissions"))
                ));
            }
        }

        if (!defaultRole.isEmpty() && !roles.containsKey(defaultRole)) {
            plugin.getLogger().warning("settings.default-role '" + defaultRole + "' existiert nicht; es gibt keine Standardrolle.");
            defaultRole = "";
        }

        ConfigurationSection users = configuration.getConfigurationSection("users");
        if (users == null) return;
        for (String rawUuid : users.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(rawUuid);
                Set<String> assigned = new HashSet<>();
                for (String roleName : users.getStringList(rawUuid + ".roles")) {
                    String normalized = normalize(roleName);
                    if (roles.containsKey(normalized) && !normalized.equals(defaultRole)) assigned.add(normalized);
                    else if (!normalized.isEmpty()) plugin.getLogger().warning(
                            "Unbekannte Rolle '" + roleName + "' für " + rawUuid + " wurde ignoriert.");
                }
                if (!assigned.isEmpty()) assignments.put(uuid, assigned);
            } catch (IllegalArgumentException exception) {
                plugin.getLogger().warning("Ungültige UUID in roles.yml: " + rawUuid);
            }
        }
    }

    /** Applies all permissions and presentation data to one online player. Must run on the server thread. */
    public void apply(Player player) {
        removeAttachment(player);

        PermissionAttachment attachment = player.addAttachment(plugin);
        for (RoleDefinition role : effectiveRoles(player.getUniqueId()).stream()
                .sorted(Comparator.comparingInt(RoleDefinition::weight)).toList()) {
            for (String configuredPermission : role.permissions()) {
                String node = configuredPermission == null ? "" : configuredPermission.trim();
                if (node.isEmpty()) continue;
                boolean value = !node.startsWith("-");
                if (!value) node = node.substring(1).trim();
                if (!node.isEmpty()) attachment.setPermission(node, value);
            }
        }
        attachments.put(player.getUniqueId(), attachment);
        applyPresentation(player);
        // The packet bridge caches tab components for aliases. Refresh it when a
        // real role change makes a selected disguise role no longer valid.
        if (player.isOnline() && SkinCommand.getAlias(plugin, player) != null) {
            SkinCommand.refreshSkinForViewers(plugin, player);
        }
    }

    public void release(Player player) {
        removeAttachment(player);
        removePresentation(player);
    }

    public void refreshAll() {
        for (Player player : Bukkit.getOnlinePlayers()) apply(player);
    }

    public void shutdown() {
        for (Player player : Bukkit.getOnlinePlayers()) release(player);
        // Only teams with this deliberately unique prefix are owned by Moderation-Plus.
        Scoreboard board = mainScoreboard();
        if (board != null) {
            new ArrayList<>(board.getTeams()).stream()
                    .filter(team -> team.getName().startsWith(TEAM_PREFIX))
                    .forEach(Team::unregister);
        }
    }

    public boolean setRoles(OfflinePlayer player, Collection<String> requestedRoles) {
        Set<String> normalized = normalizeExistingRoles(requestedRoles);
        assignments.put(player.getUniqueId(), normalized);
        persistAssignments(player.getUniqueId());
        if (player.isOnline()) apply(player.getPlayer());
        return true;
    }

    public boolean addRole(OfflinePlayer player, String roleName) {
        String normalized = normalize(roleName);
        if (!roles.containsKey(normalized) || normalized.equals(defaultRole)) return false;
        assignments.computeIfAbsent(player.getUniqueId(), ignored -> new HashSet<>()).add(normalized);
        persistAssignments(player.getUniqueId());
        if (player.isOnline()) apply(player.getPlayer());
        return true;
    }

    public boolean removeRole(OfflinePlayer player, String roleName) {
        String normalized = normalize(roleName);
        if (normalized.equals(defaultRole)) return false;
        Set<String> playerRoles = assignments.get(player.getUniqueId());
        if (playerRoles == null || !playerRoles.remove(normalized)) return false;
        if (playerRoles.isEmpty()) assignments.remove(player.getUniqueId());
        persistAssignments(player.getUniqueId());
        if (player.isOnline()) apply(player.getPlayer());
        return true;
    }

    public void clearRoles(OfflinePlayer player) {
        assignments.remove(player.getUniqueId());
        persistAssignments(player.getUniqueId());
        if (player.isOnline()) apply(player.getPlayer());
    }

    public List<RoleDefinition> effectiveRoles(UUID uuid) {
        Set<String> names = new HashSet<>(assignments.getOrDefault(uuid, Set.of()));
        if (!defaultRole.isEmpty()) names.add(defaultRole);
        return names.stream().map(roles::get).filter(java.util.Objects::nonNull)
                .sorted(Comparator.comparingInt(RoleDefinition::weight).reversed().thenComparing(RoleDefinition::name))
                .toList();
    }

    public List<String> assignedRoleNames(UUID uuid) {
        return assignments.getOrDefault(uuid, Set.of()).stream().sorted().toList();
    }

    public RoleDefinition role(String roleName) { return roles.get(normalize(roleName)); }
    public List<String> roleNames() { return roles.values().stream().map(RoleDefinition::name).sorted().toList(); }
    public String defaultRoleName() { return defaultRole; }
    public boolean isDefaultRole(String roleName) { return normalize(roleName).equals(defaultRole); }
    public List<String> availablePermissionNodes() {
        return plugin.getServer().getPluginManager().getPermissions().stream()
                .map(Permission::getName).sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    /**
     * Creates or updates a role and immediately reapplies every affected presentation and permission attachment.
     * Role IDs deliberately use a conservative character set because they are also YAML keys and API path segments.
     */
    public RoleDefinition saveRole(String previousName, RoleDefinition requested) {
        return saveRole(previousName, requested, false);
    }

    /** Saves a role and, when requested, makes it the default in the same file write and refresh. */
    public RoleDefinition saveRole(String previousName, RoleDefinition requested, boolean makeDefault) {
        String previous = normalize(previousName);
        String name = normalize(requested.name());
        if (!ROLE_NAME.matcher(name).matches() || name.equals("default")) {
            throw new IllegalArgumentException("Die Rollen-ID darf nur Kleinbuchstaben, Zahlen, _ und - enthalten (maximal 32 Zeichen); 'default' ist reserviert.");
        }
        if (!previous.isEmpty() && !roles.containsKey(previous)) throw new IllegalArgumentException("Die Rolle existiert nicht.");
        if (previous.isEmpty() && roles.containsKey(name)) throw new IllegalArgumentException("Eine Rolle mit dieser ID existiert bereits.");
        if (!previous.isEmpty() && !previous.equals(name) && roles.containsKey(name)) {
            throw new IllegalArgumentException("Eine Rolle mit dieser ID existiert bereits.");
        }

        RoleDefinition sanitized = new RoleDefinition(name, requested.weight(),
                text(requested.tabPrefix()), text(requested.chatPrefix()), text(requested.nameplatePrefix()),
                text(requested.tabSuffix()), text(requested.chatSuffix()), text(requested.nameplateSuffix()),
                cleanPermissions(requested.permissions()));
        if (!previous.isEmpty() && !previous.equals(name)) {
            String oldKey = roleConfigurationKey(previous);
            if (oldKey != null) configuration.set("roles." + oldKey, null);
            renameAssignments(previous, name);
            if (previous.equals(defaultRole)) {
                defaultRole = name;
                configuration.set("settings.default-role", name);
            }
        }
        if (makeDefault) {
            defaultRole = name;
            configuration.set("settings.default-role", name);
            removeRoleFromAssignments(name);
        }
        writeRole(sanitized);
        saveAndReload();
        return role(name);
    }

    /** Removes a non-default role and clears it from all persisted player assignments. */
    public void deleteRole(String roleName) {
        String name = normalize(roleName);
        if (!roles.containsKey(name)) throw new IllegalArgumentException("Die Rolle existiert nicht.");
        if (name.equals(defaultRole)) throw new IllegalArgumentException("Die Standardrolle kann nicht gelöscht werden. Lege zuerst eine andere Standardrolle fest.");
        String key = roleConfigurationKey(name);
        if (key != null) configuration.set("roles." + key, null);
        removeRoleFromAssignments(name);
        saveAndReload();
    }

    /** Changes the role that every player receives implicitly. */
    public void setDefaultRole(String roleName) {
        String name = normalize(roleName);
        if (!roles.containsKey(name)) throw new IllegalArgumentException("Die Rolle existiert nicht.");
        configuration.set("settings.default-role", name);
        removeRoleFromAssignments(name);
        saveAndReload();
    }

    public Component chatPrefix(Player player) { return component(presentationRole(player).map(RoleDefinition::chatPrefix).orElse("")); }
    public Component chatSuffix(Player player) { return component(presentationRole(player).map(RoleDefinition::chatSuffix).orElse("")); }
    public Component tabPrefix(Player player) { return component(presentationRole(player).map(RoleDefinition::tabPrefix).orElse("")); }
    public Component tabSuffix(Player player) { return component(presentationRole(player).map(RoleDefinition::tabSuffix).orElse("")); }

    /** Roles an aliased player may show without appearing more privileged than their real highest role. */
    public List<String> selectableDisguiseRoleNames(Player player) {
        int maximumWeight = actualRole(player).map(RoleDefinition::weight).orElse(Integer.MIN_VALUE);
        return roles.values().stream().filter(role -> role.weight() <= maximumWeight)
                .sorted(Comparator.comparingInt(RoleDefinition::weight).reversed().thenComparing(RoleDefinition::name))
                .map(RoleDefinition::name).toList();
    }

    /** Stores a cosmetic role only; PermissionAttachments always come from effectiveRoles(). */
    public boolean setDisguiseRole(Player player, String requestedRole) {
        if (SkinCommand.getAlias(plugin, player) == null) return false;
        RoleDefinition requested = role(requestedRole);
        int maximumWeight = actualRole(player).map(RoleDefinition::weight).orElse(Integer.MIN_VALUE);
        if (requested == null || requested.weight() > maximumWeight) return false;
        plugin.getConfig().set(disguiseRolePath(player), requested.name());
        plugin.saveConfig();
        refreshPresentation(player);
        return true;
    }

    /** Begins a new account disguise with Mitglied (or the configured default-role as fallback). */
    public void beginDisguise(Player player, String requestedRole) {
        RoleDefinition fallback = defaultDisguiseRole(player);
        String selected = fallback == null ? "" : fallback.name();
        if (requestedRole != null) {
            RoleDefinition requested = role(requestedRole);
            int maximumWeight = actualRole(player).map(RoleDefinition::weight).orElse(Integer.MIN_VALUE);
            if (requested != null && requested.weight() <= maximumWeight) selected = requested.name();
        }
        plugin.getConfig().set(disguiseRolePath(player), selected.isEmpty() ? null : selected);
        plugin.saveConfig();
        refreshPresentation(player);
    }

    public String displayedDisguiseRoleName(Player player) {
        return disguiseRole(player).map(RoleDefinition::name).orElse("");
    }

    /** Chooses visual metadata only. It never influences permissions. */
    private java.util.Optional<RoleDefinition> presentationRole(Player player) {
        if (SkinCommand.getAlias(plugin, player) != null) return disguiseRole(player);
        return actualRole(player);
    }

    private java.util.Optional<RoleDefinition> actualRole(Player player) {
        return effectiveRoles(player.getUniqueId()).stream().findFirst();
    }

    private java.util.Optional<RoleDefinition> disguiseRole(Player player) {
        int maximumWeight = actualRole(player).map(RoleDefinition::weight).orElse(Integer.MIN_VALUE);
        RoleDefinition selected = role(plugin.getConfig().getString(disguiseRolePath(player), ""));
        if (selected != null && selected.weight() <= maximumWeight) return java.util.Optional.of(selected);
        return java.util.Optional.ofNullable(defaultDisguiseRole(player));
    }

    private RoleDefinition defaultDisguiseRole(Player player) {
        RoleDefinition member = roles.get("mitglied");
        int maximumWeight = actualRole(player).map(RoleDefinition::weight).orElse(Integer.MIN_VALUE);
        if (member != null && member.weight() <= maximumWeight) return member;
        return actualRole(player).orElse(null);
    }

    private void applyPresentation(Player player) {
        RoleDefinition display = presentationRole(player).orElse(null);
        String tabPrefix = display == null ? "" : display.tabPrefix();
        String tabSuffix = display == null ? "" : display.tabSuffix();
        player.playerListName(component(tabPrefix).append(Component.text(SkinCommand.getVisibleName(plugin, player))).append(component(tabSuffix)));

        // Paper orders the list in ascending order. Inverting the weight puts a larger role.weight higher up.
        int weight = display == null ? 0 : Math.max(0, display.weight());
        player.setPlayerListOrder(Integer.MAX_VALUE - weight);

        removeFromRoleTeams(player);
        if (display == null || (isBlank(display.nameplatePrefix()) && isBlank(display.nameplateSuffix()))) return;
        Scoreboard board = mainScoreboard();
        if (board == null) return;
        String teamName = teamName(display.name());
        Team team = board.getTeam(teamName);
        if (team == null) team = board.registerNewTeam(teamName);
        team.prefix(component(display.nameplatePrefix()));
        team.suffix(component(display.nameplateSuffix()));
        team.addEntry(player.getName());
    }

    private void removePresentation(Player player) {
        removeFromRoleTeams(player);
        player.playerListName(Component.text(player.getName()));
        player.setPlayerListOrder(Integer.MAX_VALUE);
    }

    private void removeAttachment(Player player) {
        PermissionAttachment old = attachments.remove(player.getUniqueId());
        if (old != null) player.removeAttachment(old);
    }

    private void removeFromRoleTeams(Player player) {
        Scoreboard board = mainScoreboard();
        if (board == null) return;
        for (Team team : board.getTeams()) {
            if (team.getName().startsWith(TEAM_PREFIX) && team.hasEntry(player.getName())) team.removeEntry(player.getName());
        }
    }

    private Scoreboard mainScoreboard() {
        return Bukkit.getScoreboardManager() == null ? null : Bukkit.getScoreboardManager().getMainScoreboard();
    }

    private void persistAssignments(UUID uuid) {
        Set<String> playerRoles = assignments.get(uuid);
        String path = "users." + uuid + ".roles";
        if (playerRoles == null || playerRoles.isEmpty()) configuration.set("users." + uuid, null);
        else configuration.set(path, playerRoles.stream().sorted().toList());
        try {
            configuration.save(rolesFile);
        } catch (IOException exception) {
            throw new IllegalStateException("roles.yml konnte nicht gespeichert werden.", exception);
        }
    }

    private void writeRole(RoleDefinition role) {
        String base = "roles." + role.name();
        configuration.set(base + ".role.name", role.name());
        configuration.set(base + ".role.weight", role.weight());
        configuration.set(base + ".prefix.tab", role.tabPrefix());
        configuration.set(base + ".prefix.chat", role.chatPrefix());
        configuration.set(base + ".prefix.nameplate", role.nameplatePrefix());
        configuration.set(base + ".suffix.tab", role.tabSuffix());
        configuration.set(base + ".suffix.chat", role.chatSuffix());
        configuration.set(base + ".suffix.nameplate", role.nameplateSuffix());
        configuration.set(base + ".permissions", role.permissions());
    }

    private void renameAssignments(String oldName, String newName) {
        ConfigurationSection users = configuration.getConfigurationSection("users");
        if (users == null) return;
        for (String uuid : users.getKeys(false)) {
            List<String> assigned = users.getStringList(uuid + ".roles");
            boolean changed = false;
            List<String> updated = new ArrayList<>();
            for (String role : assigned) {
                String replacement = normalize(role).equals(oldName) ? newName : role;
                changed |= !replacement.equals(role);
                if (!updated.contains(replacement)) updated.add(replacement);
            }
            if (changed) configuration.set("users." + uuid + ".roles", updated);
        }
    }

    private void removeRoleFromAssignments(String roleName) {
        ConfigurationSection users = configuration.getConfigurationSection("users");
        if (users == null) return;
        for (String uuid : new ArrayList<>(users.getKeys(false))) {
            List<String> assigned = users.getStringList(uuid + ".roles");
            List<String> updated = assigned.stream().filter(role -> !normalize(role).equals(roleName)).toList();
            if (updated.size() == assigned.size()) continue;
            if (updated.isEmpty()) configuration.set("users." + uuid, null);
            else configuration.set("users." + uuid + ".roles", updated);
        }
    }

    private String roleConfigurationKey(String roleName) {
        ConfigurationSection rolesSection = configuration.getConfigurationSection("roles");
        if (rolesSection == null) return null;
        for (String key : rolesSection.getKeys(false)) {
            ConfigurationSection section = rolesSection.getConfigurationSection(key);
            if (section != null && normalize(section.getString("role.name", key)).equals(roleName)) return key;
        }
        return null;
    }

    private void saveAndReload() {
        try {
            configuration.save(rolesFile);
        } catch (IOException exception) {
            throw new IllegalStateException("roles.yml konnte nicht gespeichert werden.", exception);
        }
        reload();
    }

    private static List<String> cleanPermissions(Collection<String> permissions) {
        if (permissions == null) return List.of();
        List<String> result = new ArrayList<>();
        for (String permission : permissions) {
            String node = permission == null ? "" : permission.trim();
            if (!node.isEmpty() && !result.contains(node)) result.add(node);
        }
        return List.copyOf(result);
    }

    private static String text(String value) { return value == null ? "" : value; }

    /** Re-renders only cosmetic role data; actual Bukkit permissions are untouched. */
    public void refreshPresentation(Player player) { applyPresentation(player); }

    private String disguiseRolePath(Player player) {
        return "skin.applied." + player.getUniqueId() + ".display-role";
    }

    private Set<String> normalizeExistingRoles(Collection<String> requestedRoles) {
        Set<String> result = new HashSet<>();
        for (String name : requestedRoles) {
            String normalized = normalize(name);
            if (!normalized.isEmpty() && roles.containsKey(normalized) && !normalized.equals(defaultRole)) result.add(normalized);
        }
        return result;
    }

    private void writeAvailablePermissions() {
        Map<String, String> sources = new HashMap<>();
        for (Plugin installed : plugin.getServer().getPluginManager().getPlugins()) {
            for (Permission permission : installed.getDescription().getPermissions()) {
                sources.putIfAbsent(permission.getName(), installed.getName());
            }
        }

        List<Map<String, Object>> permissions = new ArrayList<>();
        for (Permission permission : plugin.getServer().getPluginManager().getPermissions().stream()
                .sorted(Comparator.comparing(Permission::getName, String.CASE_INSENSITIVE_ORDER)).toList()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("node", permission.getName());
            entry.put("plugin", sources.getOrDefault(permission.getName(), "dynamisch/Bukkit"));
            if (permission.getDescription() != null && !permission.getDescription().isBlank()) {
                entry.put("description", permission.getDescription());
            }
            entry.put("default", permission.getDefault().name());
            permissions.add(entry);
        }

        YamlConfiguration discovered = new YamlConfiguration();
        discovered.set("generated-at", System.currentTimeMillis());
        discovered.set("note", "Automatisch erzeugt. Diese Datei dient nur als Übersicht; Rollen werden in roles.yml konfiguriert.");
        discovered.set("permissions", permissions);
        try {
            discovered.save(discoveredPermissionsFile);
        } catch (IOException exception) {
            plugin.getLogger().warning("available-permissions.yml konnte nicht geschrieben werden: " + exception.getMessage());
        }
    }

    private static Component component(String value) {
        return isBlank(value) ? Component.empty() : FORMAT.deserialize(value);
    }

    private static boolean isBlank(String value) { return value == null || value.isBlank(); }
    private static String normalize(String value) { return value == null ? "" : value.trim().toLowerCase(Locale.ROOT); }

    private static String teamName(String roleName) {
        String uuid = UUID.nameUUIDFromBytes(roleName.getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
        return TEAM_PREFIX + uuid.substring(0, 13);
    }

    public record RoleDefinition(String name, int weight, String tabPrefix, String chatPrefix, String nameplatePrefix,
                                 String tabSuffix, String chatSuffix, String nameplateSuffix, List<String> permissions) { }
}
