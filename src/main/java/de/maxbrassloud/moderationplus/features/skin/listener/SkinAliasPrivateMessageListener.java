package de.maxbrassloud.moderationplus.features.skin.listener;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.skin.command.SkinCommand;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolves an aliased player's name before Minecraft resolves a /msg target. */
public final class SkinAliasPrivateMessageListener implements Listener {
    private static final Pattern PRIVATE_MESSAGE = Pattern.compile("^/([^\\s]+)(\\s+)(\\S+)(.*)$");
    private static final Pattern REPLY_MESSAGE = Pattern.compile("^/([^\\s]+)\\s+(.+)$");
    private static final Set<String> PRIVATE_MESSAGE_COMMANDS = Set.of("message", "tell", "w", "whisper");
    private static final Set<String> REPLY_COMMANDS = Set.of("r", "reply");
    private static final Set<String> VANILLA_PRIVATE_MESSAGE_COMMANDS = Set.of(
            "minecraft:msg", "minecraft:message", "minecraft:tell", "minecraft:w", "minecraft:whisper");

    private final ModerationPlusPlugin plugin;
    private final Map<UUID, UUID> lastAliasMessagePeers = new ConcurrentHashMap<>();

    public SkinAliasPrivateMessageListener(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrivateMessageCommand(PlayerCommandPreprocessEvent event) {
        Matcher command = PRIVATE_MESSAGE.matcher(event.getMessage());
        if (!command.matches() || !isPrivateMessageCommand(command.group(1))) return;

        String requestedName = command.group(3);
        Player disguisedPlayer = resolveTarget(event.getPlayer(), requestedName);
        if (disguisedPlayer == null) return;

        String message = command.group(4).stripLeading();
        if (message.isEmpty()) return;

        sendPrivateMessage(event, disguisedPlayer, message);
    }

    /** Blocks the namespaced Vanilla route even if a client has cached it. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onVanillaPrivateMessageCommand(PlayerCommandPreprocessEvent event) {
        String command = event.getMessage().split("\\s+", 2)[0];
        if (command.startsWith("/")) command = command.substring(1);
        if (!VANILLA_PRIVATE_MESSAGE_COMMANDS.contains(command.toLowerCase(Locale.ROOT))) return;

        event.setCancelled(true);
        event.getPlayer().sendMessage(Component.text("Nutze /msg mit dem sichtbaren Spielernamen.", NamedTextColor.RED));
    }

    /** Prevents the hidden Vanilla root from being sent in the client command tree. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommandSend(PlayerCommandSendEvent event) {
        event.getCommands().removeIf(command -> VANILLA_PRIVATE_MESSAGE_COMMANDS.contains(command.toLowerCase(Locale.ROOT)));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onReplyCommand(PlayerCommandPreprocessEvent event) {
        Matcher command = REPLY_MESSAGE.matcher(event.getMessage());
        if (!command.matches() || !isReplyCommand(command.group(1))) return;

        UUID targetId = lastAliasMessagePeers.get(event.getPlayer().getUniqueId());
        Player target = targetId == null ? null : Bukkit.getPlayer(targetId);
        if (target == null || !plugin.getVanishmanager().canSee(event.getPlayer(), target)) return;

        sendPrivateMessage(event, target, command.group(2).strip());
    }

    private boolean isPrivateMessageCommand(String label) {
        int namespace = label.lastIndexOf(':');
        String command = (namespace >= 0 ? label.substring(namespace + 1) : label).toLowerCase(Locale.ROOT);
        return PRIVATE_MESSAGE_COMMANDS.contains(command);
    }

    private boolean isReplyCommand(String label) {
        int namespace = label.lastIndexOf(':');
        String command = (namespace >= 0 ? label.substring(namespace + 1) : label).toLowerCase(Locale.ROOT);
        return REPLY_COMMANDS.contains(command);
    }

    /** Sends an alias-private message without letting Vanilla render the real account name. */
    private void sendPrivateMessage(PlayerCommandPreprocessEvent event, Player target, String message) {
        if (message.isEmpty()) return;

        event.setCancelled(true);
        sendPrivateMessage(event.getPlayer(), target, message);
    }

    /** Delivers a private message without ever rendering the target's accountable account name. */
    public void sendPrivateMessage(Player sender, Player target, String message) {
        if (message.isEmpty()) return;

        String senderName = SkinCommand.getVisibleName(plugin, sender);
        String targetName = SkinCommand.getVisibleName(plugin, target);
        sender.sendMessage(whisper("commands.message.display.outgoing", targetName, message));
        // Also deliver to the target when it is the sender's own alias. This
        // makes an alias address behave like a real private-message target
        // instead of silently producing only the sender acknowledgement.
        target.sendMessage(whisper("commands.message.display.incoming", senderName, message));
        if (!sender.equals(target)) {
            lastAliasMessagePeers.put(sender.getUniqueId(), target.getUniqueId());
            lastAliasMessagePeers.put(target.getUniqueId(), sender.getUniqueId());
        }
    }

    /** Alias matches win over real-account matches so a disguise cannot be bypassed by name collision. */
    public Player resolveTarget(Player viewer, String requestedName) {
        Player aliasTarget = Bukkit.getOnlinePlayers().stream()
                .filter(player -> plugin.getVanishmanager().canSee(viewer, player))
                .filter(player -> requestedName.equals(SkinCommand.getAlias(plugin, player)))
                .findFirst()
                .orElse(null);
        if (aliasTarget != null) return aliasTarget;

        return Bukkit.getOnlinePlayers().stream()
                .filter(player -> plugin.getVanishmanager().canSee(viewer, player))
                .filter(player -> requestedName.equalsIgnoreCase(player.getName()))
                .findFirst()
                .orElse(null);
    }

    /** Returns all names that may be shown to this viewer in a private-message suggestion. */
    public java.util.stream.Stream<String> visibleTargetNames(Player viewer) {
        return Bukkit.getOnlinePlayers().stream()
                .filter(player -> plugin.getVanishmanager().canSee(viewer, player))
                .map(player -> SkinCommand.getVisibleName(plugin, player));
    }

    private static Component whisper(String translationKey, String name, String message) {
        return Component.translatable(translationKey, Component.text(name), Component.text(message))
                .color(NamedTextColor.GRAY);
    }
}
