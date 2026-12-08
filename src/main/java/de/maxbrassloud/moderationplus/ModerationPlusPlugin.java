package de.maxbrassloud.moderationplus;

import de.maxbrassloud.moderationplus.core.ModerationPlusServices;
import de.maxbrassloud.moderationplus.core.ModeStatusBossBar;
import de.maxbrassloud.moderationplus.core.database.DatabaseManager;
import de.maxbrassloud.moderationplus.core.localization.LanguageManager;
import de.maxbrassloud.moderationplus.api.RestApiServer;
import de.maxbrassloud.moderationplus.api.ApiPanelAccessManager;
import de.maxbrassloud.moderationplus.api.ApiUserCommand;
import de.maxbrassloud.moderationplus.features.adminmode.command.AdminModeCommand;
import de.maxbrassloud.moderationplus.features.adminmode.service.AdminModeManager;
import de.maxbrassloud.moderationplus.features.ban.command.BanCommand;
import de.maxbrassloud.moderationplus.features.ban.command.UnbanCommand;
import de.maxbrassloud.moderationplus.features.ban.listener.BanListener;
import de.maxbrassloud.moderationplus.features.chat.command.ChatDeleteCommand;
import de.maxbrassloud.moderationplus.features.chat.command.ChatTpCommand;
import de.maxbrassloud.moderationplus.features.chat.service.ChatManager;
import de.maxbrassloud.moderationplus.features.inventory.command.InvSeeCommand;
import de.maxbrassloud.moderationplus.features.inventory.service.InventoryStoreManager;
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
import de.maxbrassloud.moderationplus.features.roles.command.RoleCommand;
import de.maxbrassloud.moderationplus.features.roles.listener.RoleListener;
import de.maxbrassloud.moderationplus.features.roles.service.RoleManager;
import de.maxbrassloud.moderationplus.features.resourcepack.listener.ResourcePackListener;
import de.maxbrassloud.moderationplus.features.resourcepack.service.ResourcePackManager;
import de.maxbrassloud.moderationplus.features.skin.command.SkinCommand;
import de.maxbrassloud.moderationplus.features.skin.command.SkinMessageCommand;
import de.maxbrassloud.moderationplus.features.skin.listener.SkinAdvancementListener;
import de.maxbrassloud.moderationplus.features.skin.listener.SkinAliasPrivateMessageListener;
import de.maxbrassloud.moderationplus.features.skin.listener.IdentityDeathListener;
import de.maxbrassloud.moderationplus.features.skin.listener.SkinJoinListener;
import de.maxbrassloud.moderationplus.features.skin.service.PacketEventsSkinBridge;
import de.maxbrassloud.moderationplus.features.vanish.command.VanishCommand;
import de.maxbrassloud.moderationplus.features.vanish.listener.VanishJoinQuitListener;
import de.maxbrassloud.moderationplus.features.vanish.listener.VanishProtectionListener;
import de.maxbrassloud.moderationplus.features.vanish.service.VanishManager;
import de.maxbrassloud.moderationplus.features.whitelist.command.WhitelistCommand;
import de.maxbrassloud.moderationplus.features.whitelist.service.WhitelistManager;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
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
    private RestApiServer restApiServer;
    private ApiPanelAccessManager apiPanelAccessManager;
    private PacketEventsSkinBridge packetEventsSkinBridge;
    private SkinAliasPrivateMessageListener skinAliasPrivateMessageListener;
    private ResourcePackManager resourcePackManager;

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        // Existing installations keep their configuration; newly introduced
        // defaults (such as punishment escalation) are merged safely.
        getConfig().options().copyDefaults(true);
        saveConfig();
        resourcePackManager = new ResourcePackManager(this);
        maintenanceBossBar = new MaintenanceBossBar(this);
        maintenanceManager = new MaintenanceManager(this);
        maintenanceManager.applyMotd();
        services = new ModerationPlusServices(this);
        modeStatusBossBar = new ModeStatusBossBar(this);
        if (!services.start()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        if (getServer().getPluginManager().isPluginEnabled("packetevents")) {
            packetEventsSkinBridge = new PacketEventsSkinBridge(this);
            getLogger().info("PacketEvents-Skin- und Nameplate-Refresh aktiviert.");
        } else {
            getLogger().warning("PacketEvents 2.14.0+ nicht gefunden: /skin ist deaktiviert, damit keine defekten Skins gespeichert werden.");
        }
        punishmentMenu = new PunishmentMenu(this);
        skinAliasPrivateMessageListener = new SkinAliasPrivateMessageListener(this);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS,
                event -> SkinMessageCommand.register(event.registrar(), skinAliasPrivateMessageListener));
        registerCommands();
        registerListeners();
        apiPanelAccessManager = new ApiPanelAccessManager(this);
        restApiServer = new RestApiServer(this);
        restApiServer.start();
        resourcePackManager.logConfigurationHint();
        getLogger().info("Moderation-Plus wurde aktiviert.");
    }

    @Override
    public void onDisable() {
        if (restApiServer != null) restApiServer.stop();
        if (packetEventsSkinBridge != null) packetEventsSkinBridge.shutdown();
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
        register("adminmode", new AdminModeCommand(this));
        register("chatdelete", new ChatDeleteCommand(this));
        register("chattp", new ChatTpCommand(this));
        register("maintenance", new MaintenanceCommand(this));
        register("skin", new SkinCommand(this));
        register("apiuser", new ApiUserCommand(this));
        register("role", new RoleCommand(this));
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
        getServer().getPluginManager().registerEvents(new IdentityDeathListener(this), this);
        getServer().getPluginManager().registerEvents(new SkinAdvancementListener(this), this);
        getServer().getPluginManager().registerEvents(skinAliasPrivateMessageListener, this);
        getServer().getPluginManager().registerEvents(new SkinJoinListener(this), this);
        getServer().getPluginManager().registerEvents(new MaintenanceMotdListener(this), this);
        getServer().getPluginManager().registerEvents(new RoleListener(this), this);
        getServer().getPluginManager().registerEvents(new ResourcePackListener(this), this);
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
    public AdminModeManager getAdminModeManager() { return services.adminMode(); }
    public InventoryStoreManager getInventoryStoreManager() { return services.inventories(); }
    public ChatManager getChatManager() { return services.chat(); }
    public RoleManager getRoleManager() { return services.roles(); }
    public ResourcePackManager getResourcePackManager() { return resourcePackManager; }
    public ModeStatusBossBar getModeStatusBossBar() { return modeStatusBossBar; }
    public MaintenanceManager getMaintenanceManager() { return maintenanceManager; }
    public MaintenanceBossBar getMaintenanceBossBar() { return maintenanceBossBar; }
    public ApiPanelAccessManager getApiPanelAccessManager() { return apiPanelAccessManager; }
    public RestApiServer getRestApiServer() { return restApiServer; }
    public PacketEventsSkinBridge getPacketEventsSkinBridge() { return packetEventsSkinBridge; }
}
