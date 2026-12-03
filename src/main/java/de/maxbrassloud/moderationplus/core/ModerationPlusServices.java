package de.maxbrassloud.moderationplus.core;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.core.database.DatabaseManager;
import de.maxbrassloud.moderationplus.features.discord.DiscordBot;
import de.maxbrassloud.moderationplus.features.adminmode.service.AdminModeManager;
import de.maxbrassloud.moderationplus.features.inventory.service.InventoryStoreManager;
import de.maxbrassloud.moderationplus.features.vanish.service.VanishManager;
import de.maxbrassloud.moderationplus.features.web.service.WebPermissionManager;
import de.maxbrassloud.moderationplus.features.web.service.WebServer;
import de.maxbrassloud.moderationplus.features.web.service.WebSessionManager;
import de.maxbrassloud.moderationplus.features.chat.service.ChatManager;
import de.maxbrassloud.moderationplus.features.link.service.AccountLinkManager;
import de.maxbrassloud.moderationplus.features.punishment.service.DefaultPunishmentsLoader;
import de.maxbrassloud.moderationplus.core.localization.LanguageManager;
import de.maxbrassloud.moderationplus.features.mute.service.MuteManager;
import de.maxbrassloud.moderationplus.features.punishment.service.PunishmentManager;
import de.maxbrassloud.moderationplus.features.discord.service.TicketManager;
import de.maxbrassloud.moderationplus.features.whitelist.service.WhitelistManager;

/**
 * Owns every Moderation-Plus feature service and enforces a single startup
 * and shutdown order. Commands and listeners receive the plugin facade;
 * the facade delegates service access here.
 */
public final class ModerationPlusServices {
    private final ModerationPlusPlugin plugin;
    private DatabaseManager databaseManager;
    private LanguageManager languageManager;
    private PunishmentManager punishmentManager;
    private MuteManager muteManager;
    private VanishManager vanishManager;
    private WhitelistManager whitelistManager;
    private TicketManager ticketManager;
    private DiscordBot discordBot;
    private AdminModeManager adminModeManager;
    private InventoryStoreManager inventoryStoreManager;
    private WebServer webServer;
    private WebSessionManager webSessionManager;
    private WebPermissionManager webPermissionManager;
    private ChatManager chatManager;
    private AccountLinkManager accountLinkManager;

    public ModerationPlusServices(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    /** Starts mandatory Minecraft services first; optional integrations never block the plugin. */
    public boolean start() {
        databaseManager = new DatabaseManager(plugin);
        if (!databaseManager.connect()) {
            plugin.getLogger().severe("Datenbankverbindung fehlgeschlagen.");
            return false;
        }

        languageManager = new LanguageManager(plugin);
        languageManager.loadLanguages();
        punishmentManager = new PunishmentManager(plugin);
        muteManager = new MuteManager(plugin);
        muteManager.loadActiveMutes();
        vanishManager = new VanishManager(plugin);
        whitelistManager = new WhitelistManager(plugin);
        ticketManager = new TicketManager(plugin);
        adminModeManager = new AdminModeManager(plugin);
        inventoryStoreManager = new InventoryStoreManager(plugin);
        chatManager = new ChatManager(plugin);
        accountLinkManager = new AccountLinkManager(plugin);

        webSessionManager = new WebSessionManager();
        webPermissionManager = new WebPermissionManager(plugin);
        webServer = new WebServer(plugin);
        webServer.start();

        new DefaultPunishmentsLoader(plugin).loadDefaults();
        startDiscordBot();
        return true;
    }

    /** Starts the optional Discord integration when a real token is configured. */
    public synchronized boolean startDiscordBot() {
        if (discordBot != null) return true;
        String token = plugin.getConfig().getString("discord.bot-token", "");
        if (token.isBlank() || token.startsWith("DEIN_")) {
            plugin.getLogger().info("Discord-Integration übersprungen (kein Bot-Token konfiguriert).");
            return false;
        }
        discordBot = new DiscordBot(plugin, token);
        if (!discordBot.start()) {
            plugin.getLogger().warning("Discord Bot konnte nicht gestartet werden; Discord-Funktionen bleiben deaktiviert.");
            discordBot = null;
            return false;
        }
        return true;
    }

    public synchronized boolean restartDiscordBot() {
        if (discordBot != null) {
            discordBot.shutdown();
            discordBot = null;
        }
        return startDiscordBot();
    }

    public synchronized boolean startWebServer() {
        if (webServer == null) webServer = new WebServer(plugin);
        return webServer.start();
    }

    public synchronized boolean restartWebServer() {
        if (webServer != null) webServer.stop();
        webServer = new WebServer(plugin);
        return webServer.start();
    }

    public synchronized void stopWebServer() {
        if (webServer != null) webServer.stop();
    }

    public void stop() {
        if (discordBot != null) discordBot.shutdown();
        if (webServer != null) webServer.stop();
        if (webSessionManager != null) webSessionManager.shutdown();
        if (vanishManager != null) vanishManager.shutdown();
        if (muteManager != null) muteManager.shutdown();
        if (databaseManager != null) databaseManager.disconnect();
    }

    public DatabaseManager database() { return databaseManager; }
    public LanguageManager language() { return languageManager; }
    public PunishmentManager punishments() { return punishmentManager; }
    public MuteManager mutes() { return muteManager; }
    public VanishManager vanish() { return vanishManager; }
    public WhitelistManager whitelist() { return whitelistManager; }
    public TicketManager tickets() { return ticketManager; }
    public DiscordBot discord() { return discordBot; }
    public AdminModeManager adminMode() { return adminModeManager; }
    public InventoryStoreManager inventories() { return inventoryStoreManager; }
    public ChatManager chat() { return chatManager; }
    public AccountLinkManager accountLinks() { return accountLinkManager; }
    public WebServer webServer() { return webServer; }
    public WebSessionManager webSessions() { return webSessionManager; }
    public WebPermissionManager webPermissions() { return webPermissionManager; }
}
