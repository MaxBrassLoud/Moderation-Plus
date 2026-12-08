package de.maxbrassloud.moderationplus.features.resourcepack.service;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Owns the bundled rank-icon pack and sends it using the configured public URL. */
public final class ResourcePackManager {
    public static final String RESOURCE_PATH = "resourcepacks/Moderation-Plus-Ranks.zip";
    public static final String ENDPOINT = "/resource-pack/Moderation-Plus-Ranks.zip";

    private static final LegacyComponentSerializer FORMAT = LegacyComponentSerializer.legacyAmpersand();
    private final ModerationPlusPlugin plugin;
    private final byte[] archive;
    private final byte[] sha1;

    public ResourcePackManager(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
        this.archive = loadArchive();
        this.sha1 = archive == null ? null : sha1(archive);
        if (archive == null) plugin.getLogger().severe("Das eingebettete Moderation-Plus-Rollen-Pack fehlt; Resource-Pack-Hosting ist deaktiviert.");
    }

    public boolean isHosted() { return enabled() && archive != null; }
    public byte[] archive() { return archive == null ? null : archive.clone(); }
    public byte[] sha1() { return sha1 == null ? null : sha1.clone(); }

    /** Sends the pack only when both delivery and a client-reachable public URL are configured. */
    public void sendOnJoin(Player player) {
        if (!isHosted() || !plugin.getConfig().getBoolean("resource-pack.send-on-join", true)) return;
        String url = publicUrl();
        if (url.isBlank()) return;
        boolean force = plugin.getConfig().getBoolean("resource-pack.force", false);
        String prompt = plugin.getConfig().getString("resource-pack.prompt", "&eDieser Server verwendet das Moderation-Plus-Rollen-Pack.");
        player.setResourcePack(url, sha1(), FORMAT.deserialize(prompt), force);
    }

    public String publicUrl() { return plugin.getConfig().getString("resource-pack.public-url", "").trim(); }

    public void logConfigurationHint() {
        if (isHosted() && publicUrl().isBlank()) {
            plugin.getLogger().warning("Rollen-Pack wird unter " + ENDPOINT + " bereitgestellt, aber resource-pack.public-url ist leer. Es wird keinem Spieler gesendet.");
        }
    }

    private boolean enabled() { return plugin.getConfig().getBoolean("resource-pack.enabled", true); }

    private byte[] loadArchive() {
        try (InputStream input = plugin.getResource(RESOURCE_PATH)) {
            return input == null ? null : input.readAllBytes();
        } catch (IOException exception) {
            plugin.getLogger().severe("Rollen-Pack konnte nicht gelesen werden: " + exception.getMessage());
            return null;
        }
    }

    private static byte[] sha1(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(input);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-1 ist in dieser Java-Laufzeit nicht verfügbar.", exception);
        }
    }
}
