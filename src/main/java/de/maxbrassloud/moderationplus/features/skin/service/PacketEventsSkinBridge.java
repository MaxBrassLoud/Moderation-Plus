package de.maxbrassloud.moderationplus.features.skin.service;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.TextureProperty;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rewrites the regular player-info packet for viewers other than the disguised
 * player. This leaves the sender's own profile and chat session intact, which
 * is required for signed chat on current Minecraft versions.
 */
public final class PacketEventsSkinBridge {
    private final ModerationPlusPlugin plugin;
    private final ConcurrentHashMap<UUID, SkinOverride> overrides = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Boolean> moderatorViewers = new ConcurrentHashMap<>();
    private final Set<UUID> unsignedTextureWarnings = ConcurrentHashMap.newKeySet();
    private final PacketListenerCommon packetListener;

    public PacketEventsSkinBridge(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
        packetListener = PacketEvents.getAPI().getEventManager().registerListener(new PacketListener() {
            @Override
            public void onPacketSend(PacketSendEvent event) {
                rewritePlayerInfo(event);
            }
        }, PacketListenerPriority.HIGHEST);
    }

    /** Refreshes every remote client. The subject's own client is deliberately excluded. */
    public void refresh(Player subject) {
        updateOverride(subject);
        logDebug("Starte Client-Refresh für " + subject.getName() + " ("
                + Math.max(0, Bukkit.getOnlinePlayers().size() - 1) + " andere Spieler).");
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            rememberViewer(viewer);
            refreshForViewerInternal(subject, viewer);
        }
    }

    /** Refreshes one remote client, used when a player joins. */
    public void refreshForViewer(Player subject, Player viewer) {
        updateOverride(subject);
        rememberViewer(viewer);
        refreshForViewerInternal(subject, viewer);
    }

    /** Removes this feature's packet listener before the plugin is unloaded. */
    public void shutdown() {
        PacketEvents.getAPI().getEventManager().unregisterListener(packetListener);
        overrides.clear();
        moderatorViewers.clear();
        unsignedTextureWarnings.clear();
    }

    private void refreshForViewerInternal(Player subject, Player viewer) {
        if (!subject.isOnline() || !viewer.isOnline() || viewer.equals(subject)) return;

        logDebug("Entferne den PlayerInfo-Cache von " + subject.getName() + " bei " + viewer.getName() + ".");

        // A skin is cached against the UUID in the client's player-info list.
        // hidePlayer used to always emit this removal itself, but newer Paper
        // builds may retain the player-info entry while toggling visibility.
        // In that case a subsequent ADD_PLAYER is ignored and the client keeps
        // its old/default texture. Remove the entry explicitly before asking
        // Paper to despawn and respawn the real entity.
        PacketEvents.getAPI().getPlayerManager().sendPacket(viewer,
                new WrapperPlayServerPlayerInfoRemove(subject.getUniqueId()));

        // showPlayer emits Paper's complete ADD_PLAYER packet, including the
        // remote chat session. The listener below replaces only the visible
        // name and texture data, preserving signed-chat data and entity state.
        viewer.hidePlayer(plugin, subject);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!subject.isOnline() || !viewer.isOnline()) return;
            viewer.showPlayer(plugin, subject);
            logDebug("Sende das neue Spielerprofil von " + subject.getName() + " an " + viewer.getName() + ".");
            // Do not accidentally reveal a vanished moderator after the refresh.
            plugin.getVanishmanager().refreshVisibility(subject);
        }, 1L);
    }

    /** Called only from the Bukkit main thread before a profile refresh. */
    private void updateOverride(Player subject) {
        ConfigurationSection saved = plugin.getConfig().getConfigurationSection("skin.applied." + subject.getUniqueId());
        if (saved == null) {
            overrides.remove(subject.getUniqueId());
            unsignedTextureWarnings.remove(subject.getUniqueId());
            return;
        }
        if (saved.getBoolean("default")) {
            // An empty texture-property list deliberately makes the vanilla
            // client choose Steve or Alex for this UUID.
            overrides.put(subject.getUniqueId(), new SkinOverride(subject.getName(), subject.getName(),
                    plugin.getRoleManager().tabPrefix(subject), plugin.getRoleManager().tabSuffix(subject), List.of()));
            unsignedTextureWarnings.remove(subject.getUniqueId());
            logDebug("Verwende für " + subject.getName() + " den Vanilla-Skin.");
            return;
        }

        String textureValue = saved.getString("value", "");
        if (textureValue.isBlank()) {
            overrides.remove(subject.getUniqueId());
            unsignedTextureWarnings.remove(subject.getUniqueId());
            plugin.getLogger().warning("[Skin] Für " + subject.getName()
                    + " ist kein Texturwert gespeichert; der Skin kann nicht an andere Clients gesendet werden.");
            return;
        }

        String signature = saved.getString("signature");
        if (signature == null || signature.isBlank()) {
            overrides.remove(subject.getUniqueId());
            if (unsignedTextureWarnings.add(subject.getUniqueId())) {
                plugin.getLogger().warning("[Skin] Die gespeicherte Textur für " + subject.getName()
                        + " ist nicht signiert und wird von Fremdclients abgelehnt. "
                        + "Bitte /skin <Minecraft-Name> erneut ausführen.");
            }
            return;
        }
        unsignedTextureWarnings.remove(subject.getUniqueId());
        String alias = saved.getString("alias", "").trim();
        String visibleName = alias.isEmpty() ? subject.getName() : alias;
        overrides.put(subject.getUniqueId(), new SkinOverride(subject.getName(), visibleName,
                plugin.getRoleManager().tabPrefix(subject), plugin.getRoleManager().tabSuffix(subject),
                List.of(new TextureProperty("textures", textureValue, signature))));
        logDebug("Signierte Textur für " + subject.getName() + " vorbereitet (sichtbarer Name: "
                + visibleName + ").");
    }

    /** Called on the Bukkit main thread; packet processing never touches Bukkit permissions. */
    private void rememberViewer(Player viewer) {
        moderatorViewers.put(viewer.getUniqueId(),
                viewer.hasPermission("dmb.chat.moderate") || viewer.hasPermission("dmb.admin"));
    }

    /** Runs on PacketEvents' network thread and uses only concurrent state. */
    private void rewritePlayerInfo(PacketSendEvent event) {
        if (event.getPacketType() != PacketType.Play.Server.PLAYER_INFO_UPDATE) return;

        WrapperPlayServerPlayerInfoUpdate packet = new WrapperPlayServerPlayerInfoUpdate(event);
        boolean addsPlayer = packet.getActions().contains(WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER);
        boolean updatesTabName = packet.getActions().contains(WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_DISPLAY_NAME);
        if (!addsPlayer && !updatesTabName) return;

        UUID viewerId = event.getUser().getProfile().getUUID();
        boolean moderator = moderatorViewers.getOrDefault(viewerId, false);
        boolean changed = false;
        for (WrapperPlayServerPlayerInfoUpdate.PlayerInfo info : packet.getEntries()) {
            UserProfile profile = info.getGameProfile();
            UUID subjectId = profile.getUUID();

            // Never replace the local player's entry: removing/re-adding it
            // without its remote chat session makes that player fail secure-chat
            // validation as soon as they send a message.
            if (viewerId.equals(subjectId)) continue;

            SkinOverride override = overrides.get(subjectId);
            if (override == null) continue;

            if (addsPlayer) {
                profile.setName(override.visibleName());
                profile.setTextureProperties(override.textures());
                logDebug("ADD_PLAYER für " + override.realName() + " bei Client " + viewerId
                        + " mit signierter Textur umgeschrieben.");
            }
            // Bukkit emits a separate display-name update after playerListName.
            // Rewrite it too, otherwise a normal viewer would briefly see the
            // staff-only "alias - real name" form.
            info.setDisplayName(tabName(override, moderator));
            changed = true;
        }
        if (changed) packet.write();
    }

    private Component tabName(SkinOverride override, boolean moderator) {
        Component name = override.tabPrefix().append(Component.text(override.visibleName())).append(override.tabSuffix());
        if (moderator && !override.visibleName().equals(override.realName())) {
            name = name.append(Component.text(" - " + override.realName(), NamedTextColor.DARK_GRAY));
        }
        return name;
    }

    private void logDebug(String message) {
        if (plugin.getConfig().getBoolean("skin.debug", false)) {
            plugin.getLogger().info("[Skin] " + message);
        }
    }

    private record SkinOverride(String realName, String visibleName, Component tabPrefix, Component tabSuffix,
                                List<TextureProperty> textures) { }
}
