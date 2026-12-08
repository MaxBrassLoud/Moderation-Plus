package de.maxbrassloud.moderationplus.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.inventory.storage.OfflineInventoryStore;
import de.maxbrassloud.moderationplus.features.resourcepack.service.ResourcePackManager;
import de.maxbrassloud.moderationplus.features.roles.service.RoleManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.ConcurrentHashMap;

/** Small authenticated HTTP facade. Every Bukkit access is executed on the server thread. */
public final class RestApiServer {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final int MAX_BODY_BYTES = 256 * 1024;
    private final ModerationPlusPlugin plugin;
    private HttpServer server;
    private ExecutorService executor;
    private final Map<String, PanelSession> sessions = new ConcurrentHashMap<>();

    public RestApiServer(ModerationPlusPlugin plugin) { this.plugin = plugin; }

    public void start() {
        if (server != null) return;
        List<String> keys = plugin.getConfig().getStringList("api.keys");
        boolean hasApiKey = keys.stream().anyMatch(key -> key != null && !key.isBlank());
        boolean hasPanelUser = plugin.getConfig().getConfigurationSection("api.panel-users") != null
                && !plugin.getConfig().getConfigurationSection("api.panel-users").getKeys(false).isEmpty();
        boolean hasHostedResourcePack = plugin.getResourcePackManager().isHosted();
        if (!hasApiKey && !hasPanelUser && !hasHostedResourcePack) {
            plugin.getLogger().info("REST-API wartet auf einen API-Key oder ein Panel-Konto (/apiuser <Passwort> als OP).");
            return;
        }
        try {
            String bind = plugin.getConfig().getString("api.bind-address", "127.0.0.1");
            int port = plugin.getConfig().getInt("api.port", 8765);
            server = HttpServer.create(new InetSocketAddress(bind, port), 0);
            executor = Executors.newVirtualThreadPerTaskExecutor();
            server.setExecutor(executor);
            server.createContext("/api/v1", this::handle);
            server.createContext(ResourcePackManager.ENDPOINT, this::handleResourcePack);
            server.createContext("/", this::handlePanel);
            server.start();
            plugin.getLogger().info("REST-API gestartet auf http://" + bind + ":" + port + "/api/v1");
            if (hasHostedResourcePack) plugin.getLogger().info("Rollen-Pack wird unter " + ResourcePackManager.ENDPOINT + " ausgeliefert.");
        } catch (IOException exception) {
            plugin.getLogger().severe("REST-API konnte nicht gestartet werden: " + exception.getMessage());
        }
    }

    public void stop() {
        if (server != null) server.stop(0);
        if (executor != null) executor.shutdownNow();
        server = null;
        executor = null;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath().substring("/api/v1".length());
            String method = exchange.getRequestMethod();
            JsonObject body = body(exchange);
            if (path.equals("/auth/login") && method.equals("POST")) { respond(exchange, 200, login(exchange, body)); return; }
            if (path.equals("/auth/logout") && method.equals("POST")) { logout(exchange); respond(exchange, 200, Map.of("loggedOut", true)); return; }
            if (!authorized(exchange)) { respond(exchange, 401, Map.of("error", "unauthorized")); return; }
            Object response = route(method, path, body);
            respond(exchange, 200, response);
        } catch (ApiException exception) {
            respond(exchange, exception.status, Map.of("error", exception.getMessage()));
        } catch (Exception exception) {
            plugin.getLogger().warning("API-Fehler: " + exception.getMessage());
            respond(exchange, 500, Map.of("error", "internal_error"));
        } finally { exchange.close(); }
    }

    private void handlePanel(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            if (!exchange.getRequestMethod().equals("GET") || !(path.equals("/") || path.equals("/panel"))) { exchange.sendResponseHeaders(404, -1); return; }
            byte[] page = PanelPage.HTML.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(200, page.length);
            exchange.getResponseBody().write(page);
        } finally { exchange.close(); }
    }

    /** Public by design: Minecraft clients cannot attach the panel's API credentials to a pack download. */
    private void handleResourcePack(HttpExchange exchange) throws IOException {
        try {
            if (!exchange.getRequestMethod().equals("GET")) { exchange.sendResponseHeaders(405, -1); return; }
            byte[] archive = plugin.getResourcePackManager().archive();
            if (archive == null || !plugin.getResourcePackManager().isHosted()) { exchange.sendResponseHeaders(404, -1); return; }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Cache-Control", "public, max-age=3600");
            exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=Moderation-Plus-Ranks.zip");
            exchange.sendResponseHeaders(200, archive.length);
            exchange.getResponseBody().write(archive);
        } finally { exchange.close(); }
    }

    private Object route(String method, String path, JsonObject body) throws Exception {
        if (method.equals("GET") && path.equals("/health")) return Map.of("status", "ok", "plugin", plugin.getDescription().getVersion());
        if (method.equals("GET") && path.equals("/features")) return Map.of("endpoints", List.of("players", "inventories", "whitelist", "maintenance", "moderation", "roles", "commands"));
        if (method.equals("GET") && path.equals("/players")) return onServer(() -> players());
        if (method.equals("GET") && path.equals("/players/offline")) return onServer(() -> offlinePlayers());
        if (method.equals("GET") && path.equals("/auth/me")) return Map.of("authenticated", true);
        if (method.equals("GET") && path.equals("/whitelist")) return onServer(() -> whitelist());
        if (method.equals("GET") && path.equals("/maintenance")) return onServer(() -> maintenance());
        if (method.equals("GET") && path.equals("/roles")) return onServer(this::roles);
        if (method.equals("POST") && path.equals("/roles")) return onServer(() -> createRole(body));

        String[] parts = Arrays.stream(path.split("/")).filter(s -> !s.isBlank()).toArray(String[]::new);
        if (parts.length == 2 && parts[0].equals("players") && method.equals("GET")) return onServer(() -> player(parts[1]));
        if (parts.length == 3 && parts[0].equals("players") && parts[2].equals("history") && method.equals("GET")) return onServer(() -> history(parts[1]));
        if (parts.length == 3 && parts[0].equals("players") && parts[2].equals("roles")) {
            if (method.equals("GET")) return onServer(() -> playerRoles(parts[1]));
            if (method.equals("PUT")) return onServer(() -> updatePlayerRoles(parts[1], body));
        }
        if (parts.length == 3 && parts[0].equals("players") && parts[2].equals("actions") && method.equals("POST")) return onServer(() -> playerAction(parts[1], body));
        if (parts.length == 3 && parts[0].equals("players") && parts[2].equals("vanish")) {
            if (method.equals("POST")) return onServer(() -> setVanish(parts[1], true));
            if (method.equals("DELETE")) return onServer(() -> setVanish(parts[1], false));
        }
        if (parts.length == 3 && parts[0].equals("players") && parts[2].equals("admin-mode")) {
            if (method.equals("POST")) return onServer(() -> setAdminMode(parts[1], true));
            if (method.equals("DELETE")) return onServer(() -> setAdminMode(parts[1], false));
        }
        if (parts.length == 3 && parts[0].equals("players") && parts[2].equals("inventory")) {
            if (method.equals("GET")) return onServer(() -> inventory(parts[1], false));
            if (method.equals("PUT")) return onServer(() -> updateInventory(parts[1], false, body));
        }
        if (parts.length == 3 && parts[0].equals("players") && parts[2].equals("ender-chest")) {
            if (method.equals("GET")) return onServer(() -> inventory(parts[1], true));
            if (method.equals("PUT")) return onServer(() -> updateInventory(parts[1], true, body));
        }
        if (parts.length == 2 && parts[0].equals("whitelist")) {
            if (method.equals("POST")) return onServer(() -> { plugin.getWhitelistManager().addToWhitelist(parts[1]); return Map.of("player", parts[1], "whitelisted", true); });
            if (method.equals("DELETE")) return onServer(() -> { plugin.getWhitelistManager().removeFromWhitelist(parts[1]); return Map.of("player", parts[1], "whitelisted", false); });
        }
        if (parts.length == 2 && parts[0].equals("maintenance") && method.equals("POST")) return onServer(() -> maintenanceAction(parts[1], body));
        if (parts.length == 2 && parts[0].equals("moderation") && method.equals("POST")) return onServer(() -> moderation(parts[1], body));
        if (parts.length == 2 && parts[0].equals("roles") && parts[1].equals("default") && method.equals("PUT")) return onServer(() -> setDefaultRole(body));
        if (parts.length == 2 && parts[0].equals("roles")) {
            if (method.equals("PUT")) return onServer(() -> updateRole(parts[1], body));
            if (method.equals("DELETE")) return onServer(() -> deleteRole(parts[1]));
        }
        if (path.equals("/commands") && method.equals("POST")) return onServer(() -> command(body));
        throw new ApiException(404, "not_found");
    }

    private List<Map<String, Object>> players() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) result.add(playerInfo(player, true));
        return result;
    }

    private List<Map<String, Object>> offlinePlayers() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
            if (!player.isOnline() && player.hasPlayedBefore()) result.add(Map.of(
                    "name", player.getName(), "uuid", player.getUniqueId().toString(),
                    "online", false, "whitelisted", player.isWhitelisted(), "lastPlayedAt", player.getLastPlayed()));
        }
        return result;
    }

    private Map<String, Object> player(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return playerInfo(online, true);
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        if (!offline.hasPlayedBefore()) throw new ApiException(404, "player_not_found");
        return Map.of("name", offline.getName(), "uuid", offline.getUniqueId().toString(), "online", false,
                "whitelisted", offline.isWhitelisted(), "lastPlayedAt", offline.getLastPlayed());
    }

    private Map<String, Object> history(String name) {
        OfflinePlayer player = knownPlayer(name);
        try {
            List<Map<String, Object>> violations = plugin.getDatabaseManager().getViolationHistory(player.getUniqueId().toString()).stream().map(v -> Map.<String, Object>of(
                    "id", v.violationId, "reason", v.reason, "type", v.punishmentType, "executor", v.executor, "createdAt", v.createdAt)).toList();
            List<Map<String, Object>> points = plugin.getDatabaseManager().getPunishmentPointHistory(player.getUniqueId().toString()).stream().map(p -> Map.<String, Object>of(
                    "id", p.pointId, "points", p.points, "reason", p.reason, "severity", p.severity, "executor", p.executor, "createdAt", p.createdAt, "expiresAt", p.expiresAt, "active", p.active)).toList();
            return Map.of("player", player.getName(), "totalPoints", plugin.getDatabaseManager().getTotalPunishmentPoints(player.getUniqueId().toString()), "violations", violations, "pointHistory", points);
        } catch (java.sql.SQLException exception) { throw new ApiException(500, "history_load_failed"); }
    }

    private Map<String, Object> playerAction(String name, JsonObject body) {
        Player player = Bukkit.getPlayerExact(name);
        if (player == null) throw new ApiException(409, "player_must_be_online");
        String action = requiredString(body, "action");
        switch (action) {
            case "message" -> player.sendMessage(requiredString(body, "message"));
            case "heal" -> { player.setHealth(player.getMaxHealth()); player.setFoodLevel(20); player.setFireTicks(0); }
            case "kill" -> player.setHealth(0);
            case "gamemode" -> { try { player.setGameMode(org.bukkit.GameMode.valueOf(requiredString(body, "gameMode").toUpperCase(Locale.ROOT))); } catch (IllegalArgumentException exception) { throw new ApiException(400, "invalid_game_mode"); } }
            case "experience" -> player.giveExp(requiredInt(body, "amount"));
            case "teleport" -> {
                org.bukkit.World world = Bukkit.getWorld(requiredString(body, "world")); if (world == null) throw new ApiException(400, "world_not_found");
                player.teleport(new org.bukkit.Location(world, requiredDouble(body, "x"), requiredDouble(body, "y"), requiredDouble(body, "z"), (float) doubleValue(body, "yaw", 0), (float) doubleValue(body, "pitch", 0)));
            }
            default -> throw new ApiException(400, "unknown_action");
        }
        return Map.of("updated", true, "player", player.getName(), "action", action);
    }

    private Map<String, Object> setVanish(String name, boolean state) {
        Player player = Bukkit.getPlayerExact(name); if (player == null) throw new ApiException(409, "player_must_be_online");
        plugin.getVanishmanager().setVanish(player, state); return Map.of("player", player.getName(), "vanished", state);
    }

    private Map<String, Object> setAdminMode(String name, boolean state) {
        Player player = Bukkit.getPlayerExact(name); if (player == null) throw new ApiException(409, "player_must_be_online");
        boolean active = plugin.getAdminModeManager().isActive(player.getUniqueId());
        if (state && !active) plugin.getAdminModeManager().activate(player);
        if (!state && active) plugin.getAdminModeManager().deactivate(player);
        plugin.getModeStatusBossBar().refresh(player);
        return Map.of("player", player.getName(), "adminMode", state);
    }

    private Map<String, Object> playerInfo(Player player, boolean online) {
        return Map.of("name", player.getName(), "uuid", player.getUniqueId().toString(), "online", online,
                "whitelisted", player.isWhitelisted(), "health", player.getHealth(), "gameMode", player.getGameMode().name(),
                "vanished", plugin.getVanishmanager().isVanished(player), "adminMode", plugin.getAdminModeManager().isActive(player.getUniqueId()),
                "location", Map.of("world", player.getWorld().getName(), "x", player.getLocation().getX(), "y", player.getLocation().getY(), "z", player.getLocation().getZ()));
    }

    private List<Map<String, Object>> whitelist() {
        return Bukkit.getWhitelistedPlayers().stream().map(p -> Map.<String, Object>of("name", p.getName(), "uuid", p.getUniqueId().toString())).toList();
    }

    private Map<String, Object> maintenance() {
        var manager = plugin.getMaintenanceManager();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", manager.isEnabled()); result.put("reason", manager.getReason());
        result.put("startedAt", manager.getStartedAt()); result.put("endsAt", manager.getEndsAt()); result.put("scheduledAt", manager.getScheduledAt());
        return result;
    }

    private Map<String, Object> roles() {
        RoleManager manager = plugin.getRoleManager();
        List<Map<String, Object>> definitions = manager.roleNames().stream()
                .map(name -> roleView(manager.role(name), manager.isDefaultRole(name))).toList();
        return Map.of("defaultRole", manager.defaultRoleName(), "roles", definitions,
                "permissions", manager.availablePermissionNodes());
    }

    private Map<String, Object> createRole(JsonObject body) {
        try {
            RoleManager manager = plugin.getRoleManager();
            RoleManager.RoleDefinition saved = manager.saveRole("", roleFromBody(body, ""), booleanValue(body, "default", false));
            return roleView(manager.role(saved.name()), manager.isDefaultRole(saved.name()));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(400, exception.getMessage());
        }
    }

    private Map<String, Object> updateRole(String previousName, JsonObject body) {
        try {
            RoleManager manager = plugin.getRoleManager();
            RoleManager.RoleDefinition existing = manager.role(previousName);
            if (existing == null) throw new ApiException(404, "role_not_found");
            RoleManager.RoleDefinition saved = manager.saveRole(previousName, roleFromBody(body, existing.name()), booleanValue(body, "default", false));
            return roleView(manager.role(saved.name()), manager.isDefaultRole(saved.name()));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(400, exception.getMessage());
        }
    }

    private Map<String, Object> deleteRole(String name) {
        try {
            plugin.getRoleManager().deleteRole(name);
            return Map.of("deleted", true, "role", name);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(400, exception.getMessage());
        }
    }

    private Map<String, Object> setDefaultRole(JsonObject body) {
        String name = requiredString(body, "role");
        try {
            plugin.getRoleManager().setDefaultRole(name);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(400, exception.getMessage());
        }
        RoleManager.RoleDefinition role = plugin.getRoleManager().role(name);
        return roleView(role, true);
    }

    private Map<String, Object> playerRoles(String name) {
        OfflinePlayer player = knownPlayer(name);
        RoleManager manager = plugin.getRoleManager();
        return Map.of("player", player.getName(), "assignedRoles", manager.assignedRoleNames(player.getUniqueId()),
                "effectiveRoles", manager.effectiveRoles(player.getUniqueId()).stream().map(RoleManager.RoleDefinition::name).toList(),
                "defaultRole", manager.defaultRoleName());
    }

    private Map<String, Object> updatePlayerRoles(String name, JsonObject body) {
        if (!body.has("roles") || !body.get("roles").isJsonArray()) throw new ApiException(400, "roles_array_required");
        RoleManager manager = plugin.getRoleManager();
        List<String> requested = new ArrayList<>();
        for (JsonElement element : body.getAsJsonArray("roles")) {
            if (!element.isJsonPrimitive()) throw new ApiException(400, "invalid_role");
            String role = element.getAsString();
            if (manager.role(role) == null || manager.isDefaultRole(role)) throw new ApiException(400, "unknown_or_default_role");
            requested.add(role);
        }
        OfflinePlayer player = knownPlayer(name);
        manager.setRoles(player, requested);
        return playerRoles(player.getName());
    }

    private RoleManager.RoleDefinition roleFromBody(JsonObject body, String fallbackName) {
        String name = body.has("name") ? requiredString(body, "name") : fallbackName;
        if (name.isBlank()) throw new ApiException(400, "name_required");
        if (!body.has("permissions") || !body.get("permissions").isJsonArray()) throw new ApiException(400, "permissions_array_required");
        List<String> permissions = new ArrayList<>();
        for (JsonElement element : body.getAsJsonArray("permissions")) {
            if (!element.isJsonPrimitive()) throw new ApiException(400, "invalid_permission");
            permissions.add(element.getAsString());
        }
        return new RoleManager.RoleDefinition(name, integer(body, "weight", 0),
                string(body, "tabPrefix", ""), string(body, "chatPrefix", ""), string(body, "nameplatePrefix", ""),
                string(body, "tabSuffix", ""), string(body, "chatSuffix", ""), string(body, "nameplateSuffix", ""), permissions);
    }

    private Map<String, Object> roleView(RoleManager.RoleDefinition role, boolean defaultRole) {
        return Map.of("name", role.name(), "weight", role.weight(), "tabPrefix", role.tabPrefix(),
                "chatPrefix", role.chatPrefix(), "nameplatePrefix", role.nameplatePrefix(),
                "tabSuffix", role.tabSuffix(), "chatSuffix", role.chatSuffix(), "nameplateSuffix", role.nameplateSuffix(),
                "permissions", role.permissions(), "default", defaultRole);
    }

    private Map<String, Object> maintenanceAction(String action, JsonObject body) {
        var manager = plugin.getMaintenanceManager(); String reason = string(body, "reason", "Kein Grund angegeben");
        Long duration = duration(body);
        switch (action) {
            case "start" -> manager.start(duration, reason);
            case "schedule" -> { long startAt = requiredLong(body, "startsAt"); if (startAt <= System.currentTimeMillis()) throw new ApiException(400, "startsAt_must_be_in_future"); manager.schedule(startAt, duration, reason); }
            case "stop" -> manager.stop();
            default -> throw new ApiException(404, "not_found");
        }
        return maintenance();
    }

    private Map<String, Object> moderation(String action, JsonObject body) {
        String player = requiredString(body, "player"); String reason = string(body, "reason", "Kein Grund angegeben");
        String line = switch (action) {
            case "ban" -> "ban " + token(player) + " " + token(string(body, "duration", "perm")) + " " + token(reason);
            case "unban" -> "unban " + token(player) + " " + token(reason);
            case "kick", "warn" -> action + " " + token(player) + " " + token(reason);
            case "mute" -> "mute " + token(player) + " " + token(requiredString(body, "duration")) + " " + token(reason);
            case "unmute" -> "unmute " + token(player) + " " + token(reason);
            default -> throw new ApiException(404, "not_found");
        };
        boolean accepted = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line);
        return Map.of("accepted", accepted, "action", action, "player", player);
    }

    private Map<String, Object> command(JsonObject body) {
        String line = requiredString(body, "command").trim();
        if (line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0 || line.indexOf(0) >= 0) throw new ApiException(400, "invalid_command");
        String label = line.split("\\s+", 2)[0].replaceFirst("^/", "").toLowerCase(Locale.ROOT);
        if (!Set.of("ban", "unban", "kick", "warn", "mute", "unmute", "whitelist", "maintenance", "vanish", "adminmode", "punish", "punishment", "invsee", "chatdelete", "chattp").contains(label)) throw new ApiException(400, "command_not_allowed");
        return Map.of("accepted", Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line.replaceFirst("^/", "")));
    }

    private Map<String, Object> inventory(String name, boolean ender) {
        OfflinePlayer player = knownPlayer(name); Player online = player.getPlayer();
        ItemStack[] items = online != null ? (ender ? online.getEnderChest().getContents() : onlineInventory(online)) : (ender ? store(player).readEnderChest() : store(player).readInventory());
        List<Map<String, Object>> slots = new ArrayList<>();
        for (int i = 0; i < items.length; i++) if (items[i] != null && !items[i].getType().isAir()) slots.add(Map.of("slot", i, "material", items[i].getType().name(), "amount", items[i].getAmount(), "item", items[i].serialize()));
        return Map.of("player", player.getName(), "online", online != null, "type", ender ? "ender-chest" : "inventory", "slots", slots);
    }

    private Map<String, Object> updateInventory(String name, boolean ender, JsonObject body) {
        OfflinePlayer player = knownPlayer(name); Player online = player.getPlayer();
        if (!body.has("slots") || !body.get("slots").isJsonArray()) throw new ApiException(400, "slots_array_required");
        int size = ender ? 27 : 54; ItemStack[] items = new ItemStack[size];
        for (JsonElement element : body.getAsJsonArray("slots")) {
            if (!element.isJsonObject()) throw new ApiException(400, "invalid_slot"); JsonObject slot = element.getAsJsonObject(); int index = requiredInt(slot, "slot");
            if (index < 0 || index >= size) throw new ApiException(400, "slot_out_of_range");
            if ((!slot.has("material") || slot.get("material").isJsonNull()) && !slot.has("item")) continue;
            try { items[index] = slot.has("item") ? ItemStack.deserialize(jsonMap(slot.getAsJsonObject("item"))) : new ItemStack(org.bukkit.Material.valueOf(slot.get("material").getAsString().toUpperCase(Locale.ROOT)), Math.max(1, Math.min(64, integer(slot, "amount", 1)))); }
            catch (IllegalArgumentException exception) { throw new ApiException(400, "invalid_material"); }
        }
        if (online != null) {
            if (ender) online.getEnderChest().setContents(items); else setOnlineInventory(online, items);
        } else if (ender ? !store(player).writeEnderChest(items) : !store(player).writeInventory(items)) throw new ApiException(500, "inventory_save_failed");
        return Map.of("updated", true, "player", player.getName(), "online", online != null);
    }

    private OfflinePlayer knownPlayer(String name) { OfflinePlayer player = Bukkit.getOfflinePlayer(name); if (!player.hasPlayedBefore() && !player.isOnline()) throw new ApiException(404, "player_not_found"); return player; }
    private OfflineInventoryStore store(OfflinePlayer player) { return plugin.getInventoryStoreManager().storeFor(player.getUniqueId()); }
    private ItemStack[] onlineInventory(Player player) { ItemStack[] result = new ItemStack[54]; System.arraycopy(player.getInventory().getStorageContents(), 0, result, 0, 36); ItemStack[] armor = player.getInventory().getArmorContents(); result[36] = armor[0]; result[37] = armor[1]; result[38] = armor[2]; result[39] = armor[3]; result[40] = player.getInventory().getItemInOffHand(); return result; }
    private void setOnlineInventory(Player player, ItemStack[] input) { player.getInventory().setStorageContents(Arrays.copyOf(input, 36)); player.getInventory().setArmorContents(new ItemStack[]{input[36], input[37], input[38], input[39]}); player.getInventory().setItemInOffHand(input[40]); }

    private <T> T onServer(Callable<T> call) throws Exception {
        if (Bukkit.isPrimaryThread()) return call.call();
        try {
            return Bukkit.getScheduler().callSyncMethod(plugin, call).get(10, TimeUnit.SECONDS);
        } catch (TimeoutException exception) {
            throw new ApiException(503, "server_thread_timeout");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApiException(503, "server_thread_interrupted");
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof ApiException apiException) throw apiException;
            if (cause instanceof RuntimeException runtimeException) throw runtimeException;
            throw new ApiException(500, "server_task_failed");
        }
    }
    private boolean authorized(HttpExchange exchange) { if (panelSession(exchange) != null) return true; String key = exchange.getRequestHeaders().getFirst("X-API-Key"); if (key == null) { String auth = exchange.getRequestHeaders().getFirst("Authorization"); if (auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7)) key = auth.substring(7); } if (key == null) return false; byte[] given = key.getBytes(StandardCharsets.UTF_8); for (String configured : plugin.getConfig().getStringList("api.keys")) if (configured != null && MessageDigest.isEqual(given, configured.getBytes(StandardCharsets.UTF_8))) return true; return false; }
    private Map<String, Object> login(HttpExchange exchange, JsonObject body) { String username = requiredString(body, "username"); if (!plugin.getApiPanelAccessManager().verify(username, requiredString(body, "password"))) throw new ApiException(401, "invalid_credentials"); String id = UUID.randomUUID().toString().replace("-", ""); sessions.put(id, new PanelSession(username, System.currentTimeMillis() + TimeUnit.HOURS.toMillis(8))); exchange.getResponseHeaders().add("Set-Cookie", "mp_panel=" + id + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=28800"); return Map.of("loggedIn", true, "username", username); }
    private void logout(HttpExchange exchange) { PanelSession session = panelSession(exchange); if (session != null) sessions.entrySet().removeIf(entry -> entry.getValue() == session); exchange.getResponseHeaders().add("Set-Cookie", "mp_panel=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0"); }
    private PanelSession panelSession(HttpExchange exchange) { String cookie = exchange.getRequestHeaders().getFirst("Cookie"); if (cookie == null) return null; for (String part : cookie.split(";")) { String[] pair = part.trim().split("=", 2); if (pair.length == 2 && pair[0].equals("mp_panel")) { PanelSession session = sessions.get(pair[1]); if (session != null && session.expiresAt > System.currentTimeMillis()) return session; sessions.remove(pair[1]); } } return null; }
    private JsonObject body(HttpExchange exchange) throws IOException { if (exchange.getRequestBody() == null) return new JsonObject(); byte[] data = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1); if (data.length > MAX_BODY_BYTES) throw new ApiException(413, "body_too_large"); if (data.length == 0) return new JsonObject(); try { JsonElement parsed = JsonParser.parseString(new String(data, StandardCharsets.UTF_8)); if (!parsed.isJsonObject()) throw new ApiException(400, "json_object_required"); return parsed.getAsJsonObject(); } catch (com.google.gson.JsonParseException exception) { throw new ApiException(400, "invalid_json"); } }
    private void respond(HttpExchange exchange, int status, Object payload) throws IOException { byte[] data = JSON.toJson(payload).getBytes(StandardCharsets.UTF_8); exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8"); exchange.getResponseHeaders().set("Cache-Control", "no-store"); exchange.sendResponseHeaders(status, data.length); exchange.getResponseBody().write(data); }
    private static String token(String value) { return value.replaceAll("[\\r\\n\\u0000]", " ").replace(' ', '_'); }
    private static String string(JsonObject body, String key, String fallback) { return body.has(key) && !body.get(key).isJsonNull() ? body.get(key).getAsString() : fallback; }
    private static String requiredString(JsonObject body, String key) { String value = string(body, key, "").trim(); if (value.isEmpty()) throw new ApiException(400, key + "_required"); return value; }
    private static boolean booleanValue(JsonObject body, String key, boolean fallback) { return body.has(key) && !body.get(key).isJsonNull() ? body.get(key).getAsBoolean() : fallback; }
    private static int integer(JsonObject body, String key, int fallback) { return body.has(key) ? body.get(key).getAsInt() : fallback; }
    private static int requiredInt(JsonObject body, String key) { if (!body.has(key)) throw new ApiException(400, key + "_required"); return body.get(key).getAsInt(); }
    private static double requiredDouble(JsonObject body, String key) { if (!body.has(key)) throw new ApiException(400, key + "_required"); return body.get(key).getAsDouble(); }
    private static double doubleValue(JsonObject body, String key, double fallback) { return body.has(key) ? body.get(key).getAsDouble() : fallback; }
    private static long requiredLong(JsonObject body, String key) { if (!body.has(key)) throw new ApiException(400, key + "_required"); return body.get(key).getAsLong(); }
    private static Long duration(JsonObject body) { if (!body.has("durationSeconds") || body.get("durationSeconds").isJsonNull()) return null; long seconds = body.get("durationSeconds").getAsLong(); if (seconds <= 0) throw new ApiException(400, "durationSeconds_must_be_positive"); return Duration.ofSeconds(seconds).toMillis(); }
    private static final class ApiException extends RuntimeException { final int status; ApiException(int status, String message) { super(message); this.status = status; } }
    private static final class PanelSession { final String username; final long expiresAt; PanelSession(String username, long expiresAt) { this.username = username; this.expiresAt = expiresAt; } }
    @SuppressWarnings("unchecked") private static Map<String, Object> jsonMap(JsonObject object) { return JSON.fromJson(object, Map.class); }
}
