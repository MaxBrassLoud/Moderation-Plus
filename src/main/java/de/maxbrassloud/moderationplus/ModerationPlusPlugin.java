package de.maxbrassloud.moderationplus;

import de.maxbrassloud.moderationplus.core.ModerationPlusServices;
import de.maxbrassloud.moderationplus.core.ModeStatusBossBar;
import de.maxbrassloud.moderationplus.core.database.DatabaseManager;
import de.maxbrassloud.moderationplus.core.localization.LanguageManager;
import de.maxbrassloud.moderationplus.features.adminmode.command.AdminModeCommand;
import de.maxbrassloud.moderationplus.features.adminmode.service.AdminModeManager;
import de.maxbrassloud.moderationplus.features.ban.command.BanCommand;
import de.maxbrassloud.moderationplus.features.ban.command.UnbanCommand;
import de.maxbrassloud.moderationplus.features.ban.listener.BanListener;
import de.maxbrassloud.moderationplus.features.chat.command.ChatDeleteCommand;
import de.maxbrassloud.moderationplus.features.chat.command.ChatTpCommand;
import de.maxbrassloud.moderationplus.features.chat.service.ChatManager;
import de.maxbrassloud.moderationplus.features.discord.DiscordBot;
import de.maxbrassloud.moderationplus.features.discord.service.TicketManager;
import de.maxbrassloud.moderationplus.features.inventory.command.InvSeeCommand;
import de.maxbrassloud.moderationplus.features.inventory.service.InventoryStoreManager;
import de.maxbrassloud.moderationplus.features.link.command.LinkCommand;
import de.maxbrassloud.moderationplus.features.link.service.AccountLinkManager;
import de.maxbrassloud.moderationplus.features.maintenance.MaintenanceManager;
import de.maxbrassloud.moderationplus.features.maintenance.MaintenanceBossBar;
import de.maxbrassloud.moderationplus.features.maintenance.command.MaintenanceCommand;
import de.maxbrassloud.moderationplus.features.maintenance.listener.MaintenanceMotdListener;
import de.maxbrassloud.moderationplus.features.mute.command.MuteCommand;
import de.maxbrassloud.moderationplus.features.mute.command.UnmuteCommand;
import de.maxbrassloud.moderationplus.features.mute.listener.ChatListener;
import de.maxbrassloud.moderationplus.features.mute.service.MuteManager;
import de.maxbrassloud.moderationplus.features.player.listener.PlayerJoinListener;
import de.maxbrassloud.moderationplus.features.punishment.command.KickCommand;
import de.maxbrassloud.moderationplus.features.punishment.command.PunishCommand;
import de.maxbrassloud.moderationplus.features.punishment.command.PunishmentCommand;
import de.maxbrassloud.moderationplus.features.punishment.command.WarnCommand;
import de.maxbrassloud.moderationplus.features.punishment.service.PunishmentManager;
import de.maxbrassloud.moderationplus.features.punishment.ui.PunishmentMenu;
import de.maxbrassloud.moderationplus.features.setup.command.SetupCommand;
import de.maxbrassloud.moderationplus.features.vanish.command.VanishCommand;
import de.maxbrassloud.moderationplus.features.vanish.listener.VanishJoinQuitListener;
import de.maxbrassloud.moderationplus.features.vanish.listener.VanishProtectionListener;
import de.maxbrassloud.moderationplus.features.vanish.service.VanishManager;
import de.maxbrassloud.moderationplus.features.web.service.WebPermissionManager;
import de.maxbrassloud.moderationplus.features.web.service.WebServer;
import de.maxbrassloud.moderationplus.features.web.service.WebSessionManager;
import de.maxbrassloud.moderationplus.features.whitelist.command.WhitelistCommand;
import de.maxbrassloud.moderationplus.features.whitelist.service.WhitelistManager;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

/** Main facade for Moderation-Plus. Feature state is owned by {@link ModerationPlusServices}. */
public final class ModerationPlusPlugin extends JavaPlugin {
    private static ModerationPlusPlugin instance;
    private ModerationPlusServices services;
    private PunishmentMenu punishmentMenu;
    private ModeStatusBossBar modeStatusBossBar;
    private MaintenanceManager maintenanceManager;
    private MaintenanceBossBar maintenanceBossBar;

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        // Existing installations keep their configuration; newly introduced
        // defaults (such as punishment escalation) are merged safely.
        getConfig().options().copyDefaults(true);
        saveConfig();
        maintenanceBossBar = new MaintenanceBossBar(this);
        maintenanceManager = new MaintenanceManager(this);
        maintenanceManager.applyMotd();
        services = new ModerationPlusServices(this);
        modeStatusBossBar = new ModeStatusBossBar(this);
        if (!services.start()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        punishmentMenu = new PunishmentMenu(this);
        registerCommands();
        registerListeners();
        getLogger().info("Moderation-Plus wurde aktiviert.");
    }

    @Override
    public void onDisable() {
        if (services != null) services.stop();
        if (modeStatusBossBar != null) modeStatusBossBar.shutdown();
        if (maintenanceManager != null) maintenanceManager.shutdown();
        if (maintenanceBossBar != null) maintenanceBossBar.shutdown();
        getLogger().info("Moderation-Plus wurde deaktiviert.");
    }

    private void registerCommands() {
        register("ban", new BanCommand(this));
        register("unban", new UnbanCommand(this));
        register("mute", new MuteCommand(this));
        register("unmute", new UnmuteCommand(this));
        register("warn", new WarnCommand(this));
        register("kick", new KickCommand(this));
        register("punishment", new PunishmentCommand(this));
        register("punish", new PunishCommand(this));
        register("vanish", new VanishCommand(this));
        register("whitelist", new WhitelistCommand(this));
        register("invsee", new InvSeeCommand(this));
        register("link", new LinkCommand(this));
        register("adminmode", new AdminModeCommand(this));
        register("chatdelete", new ChatDeleteCommand(this));
        register("chattp", new ChatTpCommand(this));
        register("setup", new SetupCommand(this));
        register("maintenance", new MaintenanceCommand(this));
    }

    private void register(String name, org.bukkit.command.CommandExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) throw new IllegalStateException("Befehl fehlt in plugin.yml: " + name);
        command.setExecutor(executor);
        if (executor instanceof org.bukkit.command.TabCompleter completer) command.setTabCompleter(completer);
    }

    private void registerListeners() {
        getServer().getPluginManager().registerEvents(new BanListener(this), this);
        getServer().getPluginManager().registerEvents(new ChatListener(this), this);
        getServer().getPluginManager().registerEvents(new VanishJoinQuitListener(this), this);
        getServer().getPluginManager().registerEvents(new VanishProtectionListener(this), this);
        getServer().getPluginManager().registerEvents(new PlayerJoinListener(this), this);
        getServer().getPluginManager().registerEvents(new MaintenanceMotdListener(this), this);
        getServer().getPluginManager().registerEvents(punishmentMenu, this);
    }

    public static ModerationPlusPlugin getInstance() { return instance; }
    public DatabaseManager getDatabaseManager() { return services.database(); }
    public LanguageManager getLanguageManager() { return services.language(); }
    public PunishmentManager getPunishmentManager() { return services.punishments(); }
    public PunishmentMenu getPunishmentMenu() { return punishmentMenu; }
    public MuteManager getMuteManager() { return services.mutes(); }
    public VanishManager getVanishmanager() { return services.vanish(); }
    public WhitelistManager getWhitelistManager() { return services.whitelist(); }
    public TicketManager getTicketManager() { return services.tickets(); }
    public DiscordBot getDiscordBot() { return services.discord(); }
    public AdminModeManager getAdminModeManager() { return services.adminMode(); }
    public InventoryStoreManager getInventoryStoreManager() { return services.inventories(); }
    public ChatManager getChatManager() { return services.chat(); }
    public AccountLinkManager getAccountLinkManager() { return services.accountLinks(); }
    public WebServer getWebServer() { return services.webServer(); }
    public WebSessionManager getWebSessionManager() { return services.webSessions(); }
    public WebPermissionManager getWebPermissionManager() { return services.webPermissions(); }
    public ModeStatusBossBar getModeStatusBossBar() { return modeStatusBossBar; }
    public MaintenanceManager getMaintenanceManager() { return maintenanceManager; }
    public MaintenanceBossBar getMaintenanceBossBar() { return maintenanceBossBar; }
    public boolean startDiscordBot() { return services.startDiscordBot(); }
    public boolean restartDiscordBot() { return services.restartDiscordBot(); }
    public boolean startWebServer() { return services.startWebServer(); }
    public boolean restartWebServer() { return services.restartWebServer(); }
    public void stopWebServer() { services.stopWebServer(); }
}
