package de.maxbrassloud.moderationplus.features.punishment.ui;

import de.maxbrassloud.moderationplus.ModerationPlusPlugin;
import de.maxbrassloud.moderationplus.features.punishment.service.PunishmentManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Inventory UI for applying the existing escalating punishment rules. */
public final class PunishmentMenu implements Listener {
    private static final int MENU_SIZE = 54;
    private static final int MAX_REASONS = 45;
    private static final int CUSTOM_SLOT = 48;

    private final ModerationPlusPlugin plugin;
    private final Map<UUID, CustomInputSession> customInputs = new ConcurrentHashMap<>();

    public PunishmentMenu(ModerationPlusPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player moderator, Player target) {
        open(moderator, target, 0);
    }

    private void open(Player moderator, Player target, int page) {
        Map<Integer, String> reasonsBySlot = new LinkedHashMap<>();
        List<PunishmentManager.PunishmentReason> reasons = allReasons();
        int pageCount = Math.max(1, (int) Math.ceil(reasons.size() / (double) MAX_REASONS));
        int safePage = Math.max(0, Math.min(page, pageCount - 1));
        MenuHolder holder = new MenuHolder(target.getUniqueId(), reasonsBySlot, safePage, pageCount);
        Inventory inventory = Bukkit.createInventory(holder, MENU_SIZE,
                Component.text("Bestrafen: " + target.getName(), NamedTextColor.DARK_RED));
        holder.inventory = inventory;

        int first = safePage * MAX_REASONS;
        int last = Math.min(first + MAX_REASONS, reasons.size());
        int slot = 0;
        for (PunishmentManager.PunishmentReason reason : reasons.subList(first, last)) {
            inventory.setItem(slot, reasonItem(reason));
            reasonsBySlot.put(slot++, reason.getReason());
        }
        if (reasonsBySlot.isEmpty()) {
            inventory.setItem(22, item(Material.BARRIER, "Keine Gründe konfiguriert",
                    List.of("Lege Gründe über /punishment add an.")));
        }
        inventory.setItem(45, item(Material.ARROW, "Vorherige Seite",
                List.of("Seite " + (safePage + 1) + " von " + pageCount)));
        inventory.setItem(CUSTOM_SLOT, item(Material.WRITABLE_BOOK, "Eigene Strafe",
                List.of("Klicke und gib Typ | Dauer | Grund", "Beispiel: MUTE | 30m | Chat-Spam")));
        inventory.setItem(49, playerInfo(target));
        inventory.setItem(53, item(Material.ARROW, "Nächste Seite",
                List.of("Seite " + (safePage + 1) + " von " + pageCount)));
        moderator.openInventory(inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player moderator)) return;
        if (event.getRawSlot() == 45 && holder.page > 0) {
            Player target = Bukkit.getPlayer(holder.targetId);
            if (target != null) open(moderator, target, holder.page - 1);
            return;
        }
        if (event.getRawSlot() == 53 && holder.page + 1 < holder.pageCount) {
            Player target = Bukkit.getPlayer(holder.targetId);
            if (target != null) open(moderator, target, holder.page + 1);
            return;
        }
        if (event.getRawSlot() == 49) {
            moderator.closeInventory();
            return;
        }
        if (event.getRawSlot() == CUSTOM_SLOT) {
            moderator.closeInventory();
            customInputs.put(moderator.getUniqueId(), new CustomInputSession(holder.targetId,
                    System.currentTimeMillis() + 60_000L));
            moderator.sendMessage(Component.text("Eigene Strafe eingeben: ", NamedTextColor.GOLD)
                    .append(Component.text("TYP | DAUER | GRUND", NamedTextColor.YELLOW)));
            moderator.sendMessage(Component.text("Beispiele: WARN | - | Regelverstoß, "
                    + "MUTE | 30m | Spam, KICK | - | Störung, BAN | 7d | Griefing", NamedTextColor.GRAY));
            return;
        }
        String reason = holder.reasonsBySlot.get(event.getRawSlot());
        if (reason == null) return;
        if (!moderator.hasPermission("dmb.punish") && !moderator.hasPermission("dmb.admin")) {
            moderator.closeInventory();
            moderator.sendMessage(Component.text("Keine Berechtigung.", NamedTextColor.RED));
            return;
        }
        Player target = Bukkit.getPlayer(holder.targetId);
        if (target == null || !target.isOnline()) {
            moderator.closeInventory();
            moderator.sendMessage(Component.text("Der Spieler ist nicht mehr online.", NamedTextColor.RED));
            return;
        }
        moderator.closeInventory();
        if (plugin.getPunishmentManager().executePunishment(target, reason, moderator)) {
            moderator.sendMessage(Component.text("Strafe für " + target.getName() + " ausgeführt: " + reason,
                    NamedTextColor.GREEN));
        } else {
            moderator.sendMessage(Component.text("Die Strafe konnte nicht ausgeführt werden.", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof MenuHolder) event.setCancelled(true);
    }

    /** Captures the next chat message only after the moderator clicked the custom button. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCustomInput(AsyncPlayerChatEvent event) {
        Player moderator = event.getPlayer();
        CustomInputSession session = customInputs.remove(moderator.getUniqueId());
        if (session == null) return;
        event.setCancelled(true);
        if (session.expiresAt < System.currentTimeMillis()) {
            moderator.sendMessage(Component.text("Die Eingabe ist abgelaufen.", NamedTextColor.RED));
            return;
        }
        String[] parts = event.getMessage().split("\\|", 3);
        if (parts.length != 3) {
            moderator.sendMessage(Component.text("Ungültiges Format. Nutze: TYP | DAUER | GRUND", NamedTextColor.RED));
            return;
        }
        String type = parts[0].trim().toUpperCase();
        String duration = parts[1].trim();
        String reason = parts[2].trim();
        if (!List.of("WARN", "MUTE", "KICK", "BAN").contains(type) || reason.isBlank()) {
            moderator.sendMessage(Component.text("Erlaubte Typen: WARN, MUTE, KICK, BAN.", NamedTextColor.RED));
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> executeCustom(moderator, session.targetId, type, duration, reason));
    }

    private void executeCustom(Player moderator, UUID targetId, String type, String duration, String reason) {
        Player target = Bukkit.getPlayer(targetId);
        if (target == null || !target.isOnline()) {
            moderator.sendMessage(Component.text("Der Spieler ist nicht mehr online.", NamedTextColor.RED));
            return;
        }
        if (plugin.getPunishmentManager().executeCustomPunishment(target, type, duration, reason, moderator)) {
            moderator.sendMessage(Component.text("Eigene Strafe ausgeführt: " + type + " – " + reason,
                    NamedTextColor.GREEN));
        } else {
            moderator.sendMessage(Component.text("Ungültige Dauer oder Strafe konnte nicht ausgeführt werden.",
                    NamedTextColor.RED));
        }
    }

    private List<PunishmentManager.PunishmentReason> allReasons() {
        Map<String, PunishmentManager.PunishmentReason> distinct = new LinkedHashMap<>();
        for (String type : List.of("WARN", "KICK", "MUTE", "BAN")) {
            for (PunishmentManager.PunishmentReason reason : plugin.getPunishmentManager().getReasons(type)) {
                distinct.putIfAbsent(reason.getReason(), reason);
            }
        }
        return new ArrayList<>(distinct.values());
    }

    private ItemStack playerInfo(Player target) {
        return item(Material.PLAYER_HEAD, target.getName(), List.of("Wähle einen Grund für diesen Spieler."));
    }

    private ItemStack reasonItem(PunishmentManager.PunishmentReason reason) {
        Material material = switch (reason.getType().toUpperCase()) {
            case "WARN" -> Material.PAPER;
            case "KICK" -> Material.IRON_BOOTS;
            case "MUTE" -> Material.GRAY_DYE;
            case "BAN" -> Material.RED_DYE;
            default -> Material.BOOK;
        };
        return item(material, reason.getReason(), List.of(
                "Typ: " + reason.getType(),
                "Schweregrad: " + reason.getSeverity(),
                "Klicken, um die Eskalationsstrafe auszuführen."
        ));
    }

    private ItemStack item(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.YELLOW));
        meta.lore(lore.stream().map(line -> Component.text(line, NamedTextColor.GRAY)).toList());
        item.setItemMeta(meta);
        return item;
    }

    private static final class MenuHolder implements InventoryHolder {
        private final UUID targetId;
        private final Map<Integer, String> reasonsBySlot;
        private final int page;
        private final int pageCount;
        private Inventory inventory;

        private MenuHolder(UUID targetId, Map<Integer, String> reasonsBySlot, int page, int pageCount) {
            this.targetId = targetId;
            this.reasonsBySlot = reasonsBySlot;
            this.page = page;
            this.pageCount = pageCount;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private record CustomInputSession(UUID targetId, long expiresAt) { }
}
