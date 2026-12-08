package de.maxbrassloud.moderationplus.features.skin.command;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.profile.PlayerTextures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Lets staff use another Minecraft account's skin or a MineSkin-generated skin. */
public final class SkinCommand implements CommandExecutor, TabCompleter {
    private static final Pattern MINECRAFT_NAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    /** Original display names are kept while an alias is active so reset does not remove another plugin's formatting. */
    private static final ConcurrentHashMap<UUID, Optional<net.kyori.adventure.text.Component>> originalDisplayNames =
            new ConcurrentHashMap<>();

    private final ModerationPlusPlugin plugin;
    private final ConcurrentHashMap<UUID, Long> skinRequests = new ConcurrentHashMap<>();

    public SkinCommand(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cDieser Befehl kann nur im Spiel verwendet werden.");
            return true;
        }
        if (!player.hasPermission("dmb.skin")) {
            player.sendMessage("§cDafür hast du keine Berechtigung.");
            return true;
        }
        if (plugin.getPacketEventsSkinBridge() == null) {
            player.sendMessage("§cDas Skin-Feature benötigt PacketEvents 2.14.0 oder neuer auf dem Server.");
            return true;
        }
        if (args.length == 0 || args.length > 2) {
            usage(player);
            return true;
        }

        String source = args[0].trim();
        if (source.equalsIgnoreCase("role") || source.equalsIgnoreCase("rolle")) {
            changeDisguiseRole(player, args);
            return true;
        }
        String requestedRole = args.length == 2 ? args[1].trim() : null;
        if (requestedRole != null && (!MINECRAFT_NAME.matcher(source).matches()
                || !plugin.getRoleManager().selectableDisguiseRoleNames(player).contains(requestedRole.toLowerCase(Locale.ROOT)))) {
            player.sendMessage("§cDiese sichtbare Rolle ist nicht verfügbar. Du kannst nur eine gleich- oder niedriger gewichtete Rolle wählen.");
            player.sendMessage("§7Erlaubt: §f" + String.join(", ", plugin.getRoleManager().selectableDisguiseRoleNames(player)));
            return true;
        }
        long requestId = nextRequestId(player);
        logDebug("Neue /skin-Anfrage von " + player.getName() + " (Quelle: "
                + (isHttpUrl(source) ? "URL" : source) + ", Anfrage " + requestId + ").");
        if (source.equalsIgnoreCase("reset") || source.equalsIgnoreCase("zuruecksetzen")) {
            resetToOriginal(player);
        } else if (source.equalsIgnoreCase("default")) {
            resetToDefault(player);
        } else if (isHttpUrl(source)) {
            applyUrlSkin(player, source, requestId);
        } else if (MINECRAFT_NAME.matcher(source).matches()) {
            applyAccountSkin(player, source, requestId, requestedRole);
        } else {
            resetToDefault(player);
            player.sendMessage("§e\"" + source + "§e\" kann kein Minecraft-Konto sein – Vanilla-Skin wurde verwendet.");
        }
        return true;
    }

    private void applyAccountSkin(Player player, String accountName, long requestId, @Nullable String requestedRole) {
        logDebug("Löse Mojang-Profil für " + accountName + " auf.");
        player.sendMessage("§7Lade den Skin von §e" + accountName + "§7 …");
        CompletableFuture.supplyAsync(() -> lookupAccountSkin(accountName)).whenComplete((accountSkin, error) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline() || !isCurrentRequest(player, requestId)) return;
                    if (error != null || accountSkin == null) {
                        if (error != null) {
                            plugin.getLogger().warning("[Skin] Die Abfrage für " + accountName + " ist fehlgeschlagen: "
                                    + describe(error));
                        } else {
                            plugin.getLogger().warning("[Skin] Für " + accountName
                                    + " wurde keine gültige signierte Textur von Mojang geliefert.");
                        }
                        resetToDefault(player);
                        player.sendMessage("§eKein Minecraft-Skin für §6" + accountName
                                + "§e gefunden – Vanilla-Skin wurde verwendet.");
                        return;
                    }
                    try {
                        rememberOriginalSkin(player);
                        applyTexture(player, accountSkin.url(), accountSkin.slim(), accountSkin.value(), accountSkin.signature());
                    } catch (IOException exception) {
                        resetToDefault(player);
                        player.sendMessage("§eDer Minecraft-Skin von §6" + accountName
                                + "§e war ungültig – Vanilla-Skin wurde verwendet.");
                        return;
                    }
                    String previousName = getVisibleName(plugin, player);
                    saveSkin(player, accountSkin.url(), accountSkin.slim(), accountSkin.value(), accountSkin.signature(), accountName);
                    plugin.getRoleManager().beginDisguise(player, requestedRole);
                    applyOwnTexture(player, accountSkin.value(), accountSkin.signature());
                    refreshDisplayName(plugin, player);
                    refreshTabName(plugin, player);
                    refreshSkinForViewers(plugin, player);
                    logDebug("Signierte Textur von " + accountName + " für " + player.getName()
                            + " gespeichert und an andere Clients aktualisiert.");
                    announceIdentityChange(player, previousName);
                    player.sendMessage("§aDein Skin wurde auf §e" + accountName + "§a gesetzt.");
                }));
    }

    /**
     * Resolves Mojang profiles independently of Paper so temporary Mojang outages
     * are a quiet fallback instead of Paper logging a full HTML response.
     */
    private AccountSkin lookupAccountSkin(String accountName) {
        try {
            String encodedName = java.net.URLEncoder.encode(accountName, StandardCharsets.UTF_8);
            HttpResponse<String> account = HTTP.send(HttpRequest.newBuilder(
                            URI.create("https://api.mojang.com/users/profiles/minecraft/" + encodedName))
                    .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
            if (account.statusCode() != 200) {
                plugin.getLogger().warning("[Skin] Mojang-Kontoabfrage für " + accountName
                        + " antwortete mit HTTP " + account.statusCode() + ".");
                return null;
            }
            String id = JsonParser.parseString(account.body()).getAsJsonObject().get("id").getAsString();
            HttpResponse<String> session = HTTP.send(HttpRequest.newBuilder(
                            // Clients only accept the signed texture property for a
                            // different profile. Mojang omits its signature unless
                            // unsigned=false is requested explicitly.
                            URI.create("https://sessionserver.mojang.com/session/minecraft/profile/" + id
                                    + "?unsigned=false"))
                    .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
            if (session.statusCode() != 200) {
                plugin.getLogger().warning("[Skin] Mojang-Texturabfrage für " + accountName
                        + " antwortete mit HTTP " + session.statusCode() + ".");
                return null;
            }

            for (var property : JsonParser.parseString(session.body()).getAsJsonObject()
                    .getAsJsonArray("properties")) {
                JsonObject textureProperty = property.getAsJsonObject();
                if (!"textures".equals(textureProperty.get("name").getAsString())) continue;
                String decoded = new String(Base64.getDecoder().decode(textureProperty.get("value").getAsString()),
                        StandardCharsets.UTF_8);
                JsonObject skin = JsonParser.parseString(decoded).getAsJsonObject()
                        .getAsJsonObject("textures").getAsJsonObject("SKIN");
                String url = skin.get("url").getAsString();
                boolean slim = skin.has("metadata") && "slim".equalsIgnoreCase(
                        skin.getAsJsonObject("metadata").get("model").getAsString());
                String value = textureProperty.get("value").getAsString();
                if (!textureProperty.has("signature") || textureProperty.get("signature").getAsString().isBlank()) {
                    plugin.getLogger().warning("[Skin] Mojang lieferte für " + accountName
                            + " eine unsignierte Textur; sie wird nicht an Clients gesendet.");
                    return null;
                }
                String signature = textureProperty.get("signature").getAsString();
                if (!isMinecraftTextureUrl(url)) {
                    plugin.getLogger().warning("[Skin] Mojang lieferte für " + accountName
                            + " keine zulässige Textur-URL.");
                    return null;
                }
                logDebug("Mojang lieferte eine signierte " + (slim ? "Slim" : "Classic")
                        + "-Textur für " + accountName + ".");
                return new AccountSkin(url, slim, value, signature);
            }
        } catch (Exception exception) {
            plugin.getLogger().warning("[Skin] Mojang-Abfrage für " + accountName + " fehlgeschlagen: "
                    + describe(exception));
        }
        return null;
    }

    private void applyUrlSkin(Player player, String skinUrl, long requestId) {
        String apiKey = plugin.getConfig().getString("skin.mineskin-api-key", "").trim();
        if (apiKey.isEmpty()) {
            player.sendMessage("§cSkin-URLs sind noch nicht eingerichtet. Ein Admin muss §eskin.mineskin-api-key"
                    + " §cin der config.yml setzen.");
            return;
        }

        player.sendMessage("§7Bereite den verlinkten Skin vor …");
        logDebug("Sende URL-Skin von " + player.getName() + " an MineSkin.");
        CompletableFuture.supplyAsync(() -> generateMineSkin(skinUrl, apiKey))
                .whenComplete((generatedSkin, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline() || !isCurrentRequest(player, requestId)) return;
                    if (error != null) {
                        plugin.getLogger().warning("Skin-URL konnte nicht verarbeitet werden: " + error.getMessage());
                        player.sendMessage("§cDer Skin-Link konnte nicht verarbeitet werden. Nutze einen direkten PNG-Link"
                                + " (z. B. den Download-Link von Skindex) und versuche es später erneut.");
                        return;
                    }
                    try {
                        rememberOriginalSkin(player);
                        applyTexture(player, generatedSkin.url(), generatedSkin.slim(), generatedSkin.value(), generatedSkin.signature());
                        String previousName = getVisibleName(plugin, player);
                        saveSkin(player, generatedSkin.url(), generatedSkin.slim(), generatedSkin.value(), generatedSkin.signature(), null);
                        applyOwnTexture(player, generatedSkin.value(), generatedSkin.signature());
                        refreshDisplayName(plugin, player);
                        refreshTabName(plugin, player);
                        refreshSkinForViewers(plugin, player);
                        logDebug("Signierte MineSkin-Textur für " + player.getName()
                                + " gespeichert und an andere Clients aktualisiert.");
                        announceIdentityChange(player, previousName);
                        player.sendMessage("§aDein verlinkter Skin wurde gesetzt.");
                    } catch (IOException exception) {
                        player.sendMessage("§cDie erzeugte Skin-Textur war ungültig.");
                    }
                }));
    }

    private GeneratedSkin generateMineSkin(String skinUrl, String apiKey) {
        JsonObject body = new JsonObject();
        body.addProperty("url", skinUrl);
        body.addProperty("variant", "unknown");
        body.addProperty("visibility", "unlisted");
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.mineskin.org/v2/generate"))
                .header("Authorization", "Bearer " + apiKey)
                .header("User-Agent", "Moderation-Plus/0.2")
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(45))
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        try {
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("MineSkin HTTP " + response.statusCode());
            }
            JsonObject skin = JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonObject("skin");
            String textureUrl = skin.getAsJsonObject("texture").getAsJsonObject("url").get("skin").getAsString();
            boolean slim = "slim".equalsIgnoreCase(skin.get("variant").getAsString());
            JsonObject textureData = skin.getAsJsonObject("texture").getAsJsonObject("data");
            return new GeneratedSkin(textureUrl, slim, textureData.get("value").getAsString(),
                    textureData.get("signature").getAsString());
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("MineSkin-Anfrage fehlgeschlagen", exception);
        }
    }

    private void resetToDefault(Player player) {
        String previousName = getVisibleName(plugin, player);
        plugin.getConfig().set(skinPath(player), null);
        plugin.getConfig().set(skinPath(player) + ".default", true);
        plugin.saveConfig();
        applyOwnDefaultTexture(player);
        refreshDisplayName(plugin, player);
        refreshTabName(plugin, player);
        refreshSkinForViewers(plugin, player);
        announceIdentityChange(player, previousName);
        player.sendMessage("§aDein Skin wurde auf den Vanilla-Standard (Steve oder Alex) zurückgesetzt.");
    }

    private void resetToOriginal(Player player) {
        ConfigurationSection original = plugin.getConfig().getConfigurationSection(originalPath(player));
        if (original == null) {
            resetToDefault(player);
            player.sendMessage("§eFür dich war noch kein ursprünglicher Skin gespeichert – Vanilla-Skin wurde verwendet.");
            return;
        }

        String previousName = getVisibleName(plugin, player);
        restoreOwnOriginalTexture(player, original);
        plugin.getConfig().set(skinPath(player), null);
        plugin.getConfig().set(originalPath(player), null);
        plugin.saveConfig();
        refreshDisplayName(plugin, player);
        refreshTabName(plugin, player);
        refreshSkinForViewers(plugin, player);
        announceIdentityChange(player, previousName);
        player.sendMessage("§aDein ursprünglicher Skin und Name wurden wiederhergestellt.");
    }

    private void applyTexture(Player player, String textureUrl, boolean slim, String value, @Nullable String signature) throws IOException {
        if (!isMinecraftTextureUrl(textureUrl)) throw new IOException("Ungültige Minecraft-Textur-URL");
        new URL(textureUrl); // validates the stored URL before sending it to viewers
    }

    /** Updates only the texture property of the local player profile. The signed-chat name stays untouched. */
    private void applyOwnTexture(Player player, String value, @Nullable String signature) {
        PlayerProfile profile = player.getPlayerProfile();
        profile.removeProperty("textures");
        profile.setProperty(new ProfileProperty("textures", value, signature));
        player.setPlayerProfile(profile);
    }

    /** Makes the current client use the vanilla Steve/Alex fallback without changing its account name. */
    private static void applyOwnDefaultTexture(Player player) {
        PlayerProfile profile = player.getPlayerProfile();
        profile.removeProperty("textures");
        player.setPlayerProfile(profile);
    }

    /** Restores the texture property recorded before the first disguise. */
    private void restoreOwnOriginalTexture(Player player, ConfigurationSection original) {
        PlayerProfile profile = player.getPlayerProfile();
        profile.removeProperty("textures");
        String value = original.getString("value", "");
        if (!value.isBlank()) {
            String signature = original.getString("signature");
            profile.setProperty(new ProfileProperty("textures", value,
                    signature == null || signature.isBlank() ? null : signature));
        }
        player.setPlayerProfile(profile);
    }

    private void saveSkin(Player player, String textureUrl, boolean slim, String value, @Nullable String signature,
                          @Nullable String alias) {
        plugin.getConfig().set(skinPath(player) + ".url", textureUrl);
        plugin.getConfig().set(skinPath(player) + ".slim", slim);
        plugin.getConfig().set(skinPath(player) + ".value", value);
        plugin.getConfig().set(skinPath(player) + ".signature", signature);
        plugin.getConfig().set(skinPath(player) + ".alias", alias);
        plugin.getConfig().set(skinPath(player) + ".default", null);
        plugin.saveConfig();
    }

    private String skinPath(Player player) {
        return "skin.applied." + player.getUniqueId();
    }

    private String originalPath(Player player) {
        return "skin.original." + player.getUniqueId();
    }

    /** Saves the player's real profile once, before the first temporary skin is applied. */
    private void rememberOriginalSkin(Player player) {
        String path = originalPath(player);
        if (plugin.getConfig().contains(path)) return;
        PlayerTextures textures = player.getPlayerProfile().getTextures();
        URL skin = textures.getSkin();
        plugin.getConfig().set(path + ".present", skin != null);
        if (skin != null) {
            plugin.getConfig().set(path + ".url", skin.toExternalForm());
            plugin.getConfig().set(path + ".slim", textures.getSkinModel() == PlayerTextures.SkinModel.SLIM);
            player.getPlayerProfile().getProperties().stream()
                    .filter(property -> property.getName().equals("textures"))
                    .findFirst()
                    .ifPresent(property -> {
                        plugin.getConfig().set(path + ".value", property.getValue());
                        plugin.getConfig().set(path + ".signature", property.getSignature());
                    });
        }
        plugin.saveConfig();
    }

    private long nextRequestId(Player player) {
        return skinRequests.merge(player.getUniqueId(), 1L, Long::sum);
    }

    private boolean isCurrentRequest(Player player, long requestId) {
        return skinRequests.getOrDefault(player.getUniqueId(), 0L) == requestId;
    }

    private void logDebug(String message) {
        if (plugin.getConfig().getBoolean("skin.debug", false)) {
            plugin.getLogger().info("[Skin] " + message);
        }
    }

    private static String describe(Throwable exception) {
        String message = exception.getMessage();
        return exception.getClass().getSimpleName()
                + (message == null || message.isBlank() ? "" : ": " + message);
    }

    /** Returns the selected account name, if this player currently impersonates an account. */
    public static @Nullable String getAlias(ModerationPlusPlugin plugin, Player player) {
        String alias = plugin.getConfig().getString("skin.applied." + player.getUniqueId() + ".alias", "").trim();
        return alias.isEmpty() ? null : alias;
    }

    /** The alias is player-facing; the Bukkit account name remains for commands, persistence and moderation evidence. */
    public static String getVisibleName(ModerationPlusPlugin plugin, Player player) {
        String alias = getAlias(plugin, player);
        return alias == null ? player.getName() : alias;
    }

    /** Staff-only representation that retains the accountable account name. */
    public static String getModeratorDisplayName(ModerationPlusPlugin plugin, Player player) {
        String alias = getAlias(plugin, player);
        return alias == null ? player.getName() : alias + " - " + player.getName();
    }

    /**
     * Bukkit/Paper messages and other plugin broadcasts use the display name
     * instead of the player-info profile rewritten for viewers.
     * Keep that name in sync with the alias without losing a pre-existing name
     * supplied by another plugin when the disguise is removed.
     */
    public static void refreshDisplayName(ModerationPlusPlugin plugin, Player player) {
        String alias = getAlias(plugin, player);
        if (alias == null) {
            Optional<net.kyori.adventure.text.Component> original = originalDisplayNames.remove(player.getUniqueId());
            if (original != null) player.displayName(original.orElse(null));
            return;
        }

        originalDisplayNames.putIfAbsent(player.getUniqueId(), Optional.ofNullable(player.displayName()));
        player.displayName(net.kyori.adventure.text.Component.text(alias));
    }

    /** Shows the selected identity and the accountable real name in the server tab list. */
    public static void refreshTabName(ModerationPlusPlugin plugin, Player player) {
        plugin.getRoleManager().refreshPresentation(player);
    }

    /** Announces an identity switch like a leave followed by a join, unless vanish intentionally hides all presence. */
    private void announceIdentityChange(Player player, String previousName) {
        String currentName = getVisibleName(plugin, player);
        if (previousName.equals(currentName)) return;
        plugin.getVanishmanager().announceIdentityChange(player, previousName, currentName);
    }

    /** Re-sends the player entity to viewers so the new texture is rendered immediately. */
    public static void refreshSkinForViewers(ModerationPlusPlugin plugin, Player player) {
        if (plugin.getPacketEventsSkinBridge() != null) {
            plugin.getPacketEventsSkinBridge().refresh(player);
            return;
        }
    }

    /** Restores a persisted texture after the player has joined the server. */
    public static void restoreSavedSkin(ModerationPlusPlugin plugin, Player player) {
        ConfigurationSection saved = plugin.getConfig().getConfigurationSection("skin.applied." + player.getUniqueId());
        if (saved == null) return;
        if (saved.getBoolean("default")) {
            applyOwnDefaultTexture(player);
            refreshDisplayName(plugin, player);
            refreshTabName(plugin, player);
            refreshSkinForViewers(plugin, player);
            return;
        }
        String textureUrl = saved.getString("url", "");
        if (!isMinecraftTextureUrl(textureUrl)) {
            plugin.getLogger().warning("Ungültige gespeicherte Skin-URL für " + player.getName());
            plugin.getConfig().set("skin.applied." + player.getUniqueId(), null);
            plugin.saveConfig();
            return;
        }
        try {
            new URL(textureUrl);
            String value = saved.getString("value", "");
            if (!value.isBlank()) {
                String signature = saved.getString("signature");
                PlayerProfile profile = player.getPlayerProfile();
                profile.removeProperty("textures");
                profile.setProperty(new ProfileProperty("textures", value,
                        signature == null || signature.isBlank() ? null : signature));
                player.setPlayerProfile(profile);
            }
            refreshDisplayName(plugin, player);
            refreshTabName(plugin, player);
            refreshSkinForViewers(plugin, player);
        } catch (IOException exception) {
            plugin.getLogger().warning("Gespeicherter Skin für " + player.getName() + " konnte nicht geladen werden.");
        }
    }

    private static boolean isMinecraftTextureUrl(String value) {
        try {
            URI uri = new URI(value);
            boolean http = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            return http && "textures.minecraft.net".equalsIgnoreCase(uri.getHost());
        } catch (URISyntaxException ignored) {
            return false;
        }
    }

    private boolean isHttpUrl(String value) {
        try {
            String scheme = new URI(value).getScheme();
            return scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
        } catch (URISyntaxException ignored) {
            return false;
        }
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                  @NotNull String alias, @NotNull String[] args) {
        if (!(sender instanceof Player player) || !sender.hasPermission("dmb.skin")) return List.of();
        if (args.length == 1) {
            String query = args[0].toLowerCase(Locale.ROOT);
            return List.of("default", "reset", "role").stream().filter(option -> option.startsWith(query)).toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("role") || MINECRAFT_NAME.matcher(args[0]).matches())) {
            String query = args[1].toLowerCase(Locale.ROOT);
            return plugin.getRoleManager().selectableDisguiseRoleNames(player).stream()
                    .filter(role -> role.startsWith(query)).toList();
        }
        return List.of();
    }

    private void changeDisguiseRole(Player player, String[] args) {
        if (getAlias(plugin, player) == null) {
            player.sendMessage("§cDu musst zuerst mit /skin <Minecraft-Name> eine andere Identität annehmen.");
            return;
        }
        List<String> allowed = plugin.getRoleManager().selectableDisguiseRoleNames(player);
        if (args.length == 1) {
            player.sendMessage("§7Sichtbare Rolle: §f" + plugin.getRoleManager().displayedDisguiseRoleName(player));
            player.sendMessage("§7Erlaubt: §f" + String.join(", ", allowed));
            return;
        }
        if (args.length != 2 || !allowed.contains(args[1].toLowerCase(Locale.ROOT))
                || !plugin.getRoleManager().setDisguiseRole(player, args[1])) {
            player.sendMessage("§cDiese sichtbare Rolle ist nicht verfügbar. Du kannst nur eine gleich- oder niedriger gewichtete Rolle wählen.");
            return;
        }
        refreshTabName(plugin, player);
        refreshSkinForViewers(plugin, player);
        player.sendMessage("§aSichtbare Rolle auf §f" + plugin.getRoleManager().displayedDisguiseRoleName(player) + " §agesetzt. Deine Rechte bleiben unverändert.");
    }

    private void usage(Player player) {
        player.sendMessage("§e/skin <Minecraft-Name> [sichtbare Rolle]");
        player.sendMessage("§e/skin <Skin-URL|default|reset>");
        player.sendMessage("§e/skin role [Rolle] §8– §7sichtbare Rolle während einer Verkleidung ändern");
    }

    private record GeneratedSkin(String url, boolean slim, String value, String signature) { }
    private record AccountSkin(String url, boolean slim, String value, String signature) { }
}
