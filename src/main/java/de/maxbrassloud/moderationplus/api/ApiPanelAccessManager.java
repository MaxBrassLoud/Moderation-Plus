package de.maxbrassloud.moderationplus.api;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** Stores password hashes for the local management panel; passwords are never persisted in clear text. */
public final class ApiPanelAccessManager {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int ITERATIONS = 210_000;
    private final ModerationPlusPlugin plugin;

    public ApiPanelAccessManager(ModerationPlusPlugin plugin) { this.plugin = plugin; }

    public void setPassword(String minecraftName, String password) {
        if (!minecraftName.matches("[A-Za-z0-9_]{3,16}")) throw new IllegalArgumentException("Ungültiger Minecraft-Name");
        if (password.length() < 12) throw new IllegalArgumentException("Das Passwort muss mindestens 12 Zeichen lang sein");
        byte[] salt = new byte[16]; RANDOM.nextBytes(salt);
        String path = "api.panel-users." + minecraftName.toLowerCase();
        plugin.getConfig().set(path + ".salt", Base64.getEncoder().encodeToString(salt));
        plugin.getConfig().set(path + ".hash", Base64.getEncoder().encodeToString(hash(password.toCharArray(), salt)));
        plugin.saveConfig();
    }

    public boolean verify(String minecraftName, String password) {
        String path = "api.panel-users." + minecraftName.toLowerCase();
        String saltText = plugin.getConfig().getString(path + ".salt");
        String expected = plugin.getConfig().getString(path + ".hash");
        if (saltText == null || expected == null) return false;
        try { return MessageDigest.isEqual(Base64.getDecoder().decode(expected), hash(password.toCharArray(), Base64.getDecoder().decode(saltText))); }
        catch (IllegalArgumentException exception) { return false; }
    }

    private byte[] hash(char[] password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, 256);
            byte[] result = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            spec.clearPassword();
            return result;
        } catch (Exception exception) { throw new IllegalStateException("Passwort-Hash konnte nicht erstellt werden", exception); }
    }
}
