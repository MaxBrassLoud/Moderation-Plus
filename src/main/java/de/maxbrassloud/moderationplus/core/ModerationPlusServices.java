package de.maxbrassloud.moderationplus.core;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.core.database.DatabaseManager;
import de.maxbrassloud.moderationplus.features.adminmode.service.AdminModeManager;
import de.maxbrassloud.moderationplus.features.inventory.service.InventoryStoreManager;
import de.maxbrassloud.moderationplus.features.vanish.service.VanishManager;
import de.maxbrassloud.moderationplus.features.chat.service.ChatManager;
import de.maxbrassloud.moderationplus.features.punishment.service.DefaultPunishmentsLoader;
import de.maxbrassloud.moderationplus.core.localization.LanguageManager;
import de.maxbrassloud.moderationplus.features.mute.service.MuteManager;
import de.maxbrassloud.moderationplus.features.punishment.service.PunishmentManager;
import de.maxbrassloud.moderationplus.features.roles.service.RoleManager;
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
    private AdminModeManager adminModeManager;
    private InventoryStoreManager inventoryStoreManager;
    private ChatManager chatManager;
    private RoleManager roleManager;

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
        adminModeManager = new AdminModeManager(plugin);
        inventoryStoreManager = new InventoryStoreManager(plugin);
        roleManager = new RoleManager(plugin);
        roleManager.initialize();
        chatManager = new ChatManager(plugin);

        new DefaultPunishmentsLoader(plugin).loadDefaults();
        return true;
    }

    public void stop() {
        if (vanishManager != null) vanishManager.shutdown();
        if (muteManager != null) muteManager.shutdown();
        if (roleManager != null) roleManager.shutdown();
        if (databaseManager != null) databaseManager.disconnect();
    }

    public DatabaseManager database() { return databaseManager; }
    public LanguageManager language() { return languageManager; }
    public PunishmentManager punishments() { return punishmentManager; }
    public MuteManager mutes() { return muteManager; }
    public VanishManager vanish() { return vanishManager; }
    public WhitelistManager whitelist() { return whitelistManager; }
    public AdminModeManager adminMode() { return adminModeManager; }
    public InventoryStoreManager inventories() { return inventoryStoreManager; }
    public ChatManager chat() { return chatManager; }
    public RoleManager roles() { return roleManager; }
}
