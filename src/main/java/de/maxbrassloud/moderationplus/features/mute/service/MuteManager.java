package de.maxbrassloud.moderationplus.features.mute.service;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Manages text mutes and optionally synchronizes them to Simple Voice Chat. */
public final class MuteManager {
    private static final String VOICE_SERVICE = "de.maxhenkel.voicechat.api.BukkitVoicechatService";
    private static final String VOICE_PLUGIN = "de.maxhenkel.voicechat.api.VoicechatPlugin";

    private final ModerationPlusPlugin plugin;
    private final Map<UUID, Long> mutedPlayers = new ConcurrentHashMap<>();
    private Object voicechatApi;
    private boolean voicechatEnabled;

    public MuteManager(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
        initializeVoiceChat();
        startMuteChecker();
    }

    /**
     * Uses reflection deliberately: Simple Voice Chat is an optional server
     * plugin. Its classes must never be linked while it is absent.
     */
    private void initializeVoiceChat() {
        if (!plugin.getConfig().getBoolean("mute.voice-chat.enabled", true)) return;
        Plugin voicePlugin = Bukkit.getPluginManager().getPlugin("voicechat");
        if (voicePlugin == null) voicePlugin = Bukkit.getPluginManager().getPlugin("SimpleVoiceChat");
        if (voicePlugin == null) voicePlugin = Bukkit.getPluginManager().getPlugin("Simple Voice Chat");
        if (voicePlugin == null) {
            plugin.getLogger().info("Simple Voice Chat nicht gefunden – nur Text-Mutes sind aktiv.");
            return;
        }
        try {
            ClassLoader loader = voicePlugin.getClass().getClassLoader();
            Class<?> serviceType = Class.forName(VOICE_SERVICE, true, loader);
            Class<?> voicePluginType = Class.forName(VOICE_PLUGIN, true, loader);
            Object service = plugin.getServer().getServicesManager().load(serviceType);
            if (service == null) {
                plugin.getLogger().warning("Simple Voice Chat ist installiert, aber seine API ist noch nicht verfügbar.");
                return;
            }
            Object bridge = Proxy.newProxyInstance(loader, new Class<?>[]{voicePluginType}, (proxy, method, args) -> {
                if (method.getName().equals("getPluginId")) return "moderation-plus";
                if (method.getName().equals("initialize") && args != null && args.length == 1) {
                    voicechatApi = args[0];
                    voicechatEnabled = true;
                    plugin.getLogger().info("Simple Voice Chat Integration aktiviert.");
                }
                return null;
            });
            serviceType.getMethod("registerPlugin", voicePluginType).invoke(service, bridge);
        } catch (ReflectiveOperationException | LinkageError exception) {
            voicechatApi = null;
            voicechatEnabled = false;
            plugin.getLogger().warning("Simple Voice Chat konnte nicht aktiviert werden: " + exception.getMessage());
        }
    }

    public void mutePlayer(UUID playerUuid, long expireTime) {
        mutedPlayers.put(playerUuid, expireTime);
        applyVoiceMute(playerUuid, true);
    }

    public void unmutePlayer(UUID playerUuid) {
        mutedPlayers.remove(playerUuid);
        applyVoiceMute(playerUuid, false);
    }

    public boolean isMuted(UUID playerUuid) {
        Long expireTime = mutedPlayers.get(playerUuid);
        if (expireTime == null) return false;
        if (System.currentTimeMillis() < expireTime) return true;
        unmutePlayer(playerUuid);
        return false;
    }

    public long getMuteExpireTime(UUID playerUuid) {
        return mutedPlayers.getOrDefault(playerUuid, 0L);
    }

    public void loadActiveMutes() {
        try {
            Map<UUID, Long> activeMutes = plugin.getDatabaseManager().getActiveMutes();
            mutedPlayers.putAll(activeMutes);
            plugin.getLogger().info(activeMutes.size() + " aktive Mutes geladen.");
            Bukkit.getScheduler().runTaskLater(plugin, () -> activeMutes.keySet()
                    .forEach(uuid -> applyVoiceMute(uuid, true)), 40L);
        } catch (Exception exception) {
            plugin.getLogger().severe("Fehler beim Laden der Mutes: " + exception.getMessage());
        }
    }

    public void onPlayerJoin(Player player) {
        if (isMuted(player.getUniqueId())) {
            Bukkit.getScheduler().runTaskLater(plugin,
                    () -> applyVoiceMute(player.getUniqueId(), true), 20L);
        }
    }

    public boolean isVoiceChatEnabled() {
        return voicechatEnabled && voicechatApi != null;
    }

    public int getMutedPlayerCount() {
        return mutedPlayers.size();
    }

    private void applyVoiceMute(UUID playerUuid, boolean muted) {
        if (!isVoiceChatEnabled()) return;
        try {
            Object connection = voicechatApi.getClass()
                    .getMethod("getConnectionOf", UUID.class)
                    .invoke(voicechatApi, playerUuid);
            if (connection != null) {
                connection.getClass().getMethod("setDisabled", boolean.class).invoke(connection, muted);
            }
        } catch (ReflectiveOperationException | LinkageError exception) {
            plugin.getLogger().fine("Voice-Mute konnte nicht gesetzt werden: " + exception.getMessage());
        }
    }

    private void startMuteChecker() {
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            long now = System.currentTimeMillis();
            mutedPlayers.entrySet().removeIf(entry -> {
                if (now < entry.getValue()) return false;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    applyVoiceMute(entry.getKey(), false);
                    Player player = Bukkit.getPlayer(entry.getKey());
                    if (player != null) player.sendMessage(plugin.getLanguageManager()
                            .getMessage("minecraft.mute.expired"));
                });
                return true;
            });
        }, 200L, 200L);
    }

    public void shutdown() {
        mutedPlayers.keySet().forEach(uuid -> applyVoiceMute(uuid, false));
        mutedPlayers.clear();
        voicechatApi = null;
        voicechatEnabled = false;
    }
}
