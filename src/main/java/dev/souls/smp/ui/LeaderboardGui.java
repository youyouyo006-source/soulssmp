package dev.souls.smp.ui;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.Plugin;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Messages;
import dev.souls.smp.config.Settings;
import dev.souls.smp.data.PlayerProfile;
import dev.souls.smp.service.EffectService;
import dev.souls.smp.service.SoulService;
import dev.souls.smp.util.Numbers;
import dev.souls.smp.util.Text;
import net.kyori.adventure.text.Component;

/**
 * Paged leaderboard menu. The holder is created fresh for every opened
 * inventory, so clicks can never be confused with another menu.
 */
public final class LeaderboardGui {
    public static final int PAGE_SIZE = 45;

    private static final int SIZE = 54;
    private static final int PREVIOUS_SLOT = 45;
    private static final int YOUR_RANK_SLOT = 48;
    private static final int PAGE_SLOT = 49;
    private static final int CLOSE_SLOT = 50;
    private static final int NEXT_SLOT = 53;
    private static final int EMPTY_SLOT = 22;

    private final Plugin plugin;
    private final SoulService souls;
    private final ConfigManager config;
    private final EffectService effects;

    public LeaderboardGui(Plugin plugin, SoulService souls, ConfigManager config, EffectService effects) {
        this.plugin = plugin;
        this.souls = souls;
        this.config = config;
        this.effects = effects;
    }

    public void open(Player player, int requestedPage) {
        List<PlayerProfile> entries = souls.leaderboard();
        int pages = Math.max(1, (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.max(1, Math.min(pages, requestedPage));

        Settings settings = config.settings();
        Messages messages = config.messages();
        Holder holder = new Holder(page, pages);
        Inventory inventory = Bukkit.createInventory(holder, SIZE, Text.component(settings.leaderboard().title()));
        holder.inventory = inventory;

        ItemStack filler = filler();
        for (int slot = 0; slot < SIZE; slot++) {
            inventory.setItem(slot, filler);
        }

        if (entries.isEmpty()) {
            inventory.setItem(EMPTY_SLOT, item(Material.PAPER, messages.raw("gui.empty")));
        } else {
            int start = (page - 1) * PAGE_SIZE;
            int end = Math.min(entries.size(), start + PAGE_SIZE);
            for (int index = start; index < end; index++) {
                PlayerProfile profile = entries.get(index);
                inventory.setItem(index - start, head(profile, index + 1, settings, messages));
            }
        }

        if (page > 1) {
            inventory.setItem(PREVIOUS_SLOT, item(Material.ARROW, messages.raw("gui.previous-page")));
        }
        inventory.setItem(PAGE_SLOT, item(Material.PAPER, messages.raw("gui.page", "page", page, "pages", pages)));
        inventory.setItem(CLOSE_SLOT, item(Material.BARRIER, messages.raw("gui.close")));
        if (page < pages) {
            inventory.setItem(NEXT_SLOT, item(Material.ARROW, messages.raw("gui.next-page")));
        }

        PlayerProfile self = souls.profile(player.getUniqueId()).orElse(null);
        Object[] selfPlaceholders = {
                "rank", souls.rankOf(player.getUniqueId()),
                "souls", self == null ? 0 : self.getSouls()
        };
        inventory.setItem(YOUR_RANK_SLOT, item(Material.NETHER_STAR, messages.raw("gui.your-rank", selfPlaceholders)));

        player.openInventory(inventory);
    }

    private ItemStack head(PlayerProfile profile, int rank, Settings settings, Messages messages) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta rawMeta = head.getItemMeta();
        if (!(rawMeta instanceof SkullMeta meta)) {
            return item(Material.PAPER, messages.raw("gui.entry-name", "rank", rank, "player", profile.getName()));
        }

        Object[] placeholders = {
                "rank", rank,
                "player", profile.getName(),
                "souls", profile.getSouls(),
                "damage_bonus", Numbers.decimal(settings.damageBonus(profile.getSouls())),
                "status", messages.raw(profile.isEliminated() ? "gui.status-eliminated" : "gui.status-active"),
                "ability", Text.abilityLabel(settings.abilities(), profile.getAbility())
        };
        meta.setOwningPlayer(Bukkit.getOfflinePlayer(profile.getUuid()));
        meta.displayName(Text.component(messages.raw("gui.entry-name", placeholders)));

        List<Component> lore = new ArrayList<>();
        for (String line : messages.rawList("gui.entry-lore", placeholders)) {
            lore.add(Text.component(line));
        }
        meta.lore(lore);
        head.setItemMeta(meta);
        return head;
    }

    private ItemStack item(Material material, String name) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Text.component(name));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private ItemStack filler() {
        ItemStack stack = new ItemStack(Material.BLACK_STAINED_GLASS_PANE);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Text.component(" "));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public void handleClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        int rawSlot = event.getRawSlot();
        if (rawSlot < 0 || rawSlot >= SIZE) {
            return;
        }
        if (rawSlot == PREVIOUS_SLOT && holder.page > 1) {
            effects.click(player);
            open(player, holder.page - 1);
        } else if (rawSlot == NEXT_SLOT && holder.page < holder.pages) {
            effects.click(player);
            open(player, holder.page + 1);
        } else if (rawSlot == CLOSE_SLOT) {
            effects.click(player);
            player.closeInventory();
        }
    }

    public void handleDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    public void closeMenus() {
        for (Player player : new ArrayList<>(plugin.getServer().getOnlinePlayers())) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Holder) {
                player.closeInventory();
            }
        }
    }

    public static final class Holder implements InventoryHolder {
        private final int page;
        private final int pages;
        private Inventory inventory;

        private Holder(int page, int pages) {
            this.page = page;
            this.pages = pages;
        }

        public int page() {
            return page;
        }

        public int pages() {
            return pages;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
