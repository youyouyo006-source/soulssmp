package dev.souls.smp.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings.ItemSettings;
import dev.souls.smp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * Creates, recognises and consumes Soul Shard items. The PDC marker is what
 * makes a shard redeemable, so renamed copies of another item never work.
 */
public final class SoulShardFactory {
    private final ConfigManager config;
    private final NamespacedKey shardKey;

    public SoulShardFactory(Plugin plugin, ConfigManager config) {
        this.config = config;
        this.shardKey = new NamespacedKey(plugin, "soul_shard");
    }

    public NamespacedKey key() {
        return shardKey;
    }

    public boolean isShard(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        Byte tag = meta.getPersistentDataContainer().get(shardKey, PersistentDataType.BYTE);
        return tag != null && tag == 1;
    }

    /**
     * Builds one stack. Amounts above the material's stack size are split by
     * {@link #give(Player, int)} instead.
     */
    public ItemStack create(int amount) {
        Material material = material();
        int count = Math.max(1, Math.min(amount, Math.max(1, material.getMaxStackSize())));
        ItemStack stack = new ItemStack(material, count);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }

        ItemSettings item = config.settings().withdraw().item();
        meta.displayName(plain(Text.component(item.name())));
        List<Component> lore = new ArrayList<>(item.lore().size());
        for (String line : item.lore()) {
            lore.add(plain(Text.component(line)));
        }
        meta.lore(lore);
        if (!item.itemModel().isEmpty()) {
            NamespacedKey model = NamespacedKey.fromString(item.itemModel());
            if (model != null) {
                meta.setItemModel(model);
            }
        }
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(shardKey, PersistentDataType.BYTE, (byte) 1);
        stack.setItemMeta(meta);
        return stack;
    }

    /**
     * Gives Shards in stacks that fit the configured material and returns how
     * many Shards had to be dropped at the player's feet.
     */
    public int give(Player player, int total) {
        if (total <= 0) {
            return 0;
        }
        int stackSize = Math.max(1, material().getMaxStackSize());
        int remaining = total;
        int dropped = 0;
        while (remaining > 0) {
            int count = Math.min(stackSize, remaining);
            ItemStack stack = create(count);
            Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack);
            for (ItemStack rest : leftover.values()) {
                dropped += rest.getAmount();
                player.getWorld().dropItemNaturally(player.getLocation(), rest);
            }
            remaining -= count;
        }
        return dropped;
    }

    /**
     * Removes up to {@code amount} Shards from one hand and returns how many
     * were actually removed.
     */
    public int consume(Player player, EquipmentSlot hand, int amount) {
        if (amount <= 0) {
            return 0;
        }
        ItemStack stack = itemInHand(player, hand);
        if (!isShard(stack)) {
            return 0;
        }
        int removed = Math.min(amount, stack.getAmount());
        int left = stack.getAmount() - removed;
        if (left <= 0) {
            setItemInHand(player, hand, new ItemStack(Material.AIR));
        } else {
            stack.setAmount(left);
            setItemInHand(player, hand, stack);
        }
        return removed;
    }

    public static ItemStack itemInHand(Player player, EquipmentSlot hand) {
        if (hand == EquipmentSlot.OFF_HAND) {
            return player.getInventory().getItemInOffHand();
        }
        return player.getInventory().getItemInMainHand();
    }

    private static void setItemInHand(Player player, EquipmentSlot hand, ItemStack stack) {
        if (hand == EquipmentSlot.OFF_HAND) {
            player.getInventory().setItemInOffHand(stack);
        } else {
            player.getInventory().setItemInMainHand(stack);
        }
    }

    /**
     * Custom items read better upright, like vanilla item names instead of the
     * italic default for renamed items.
     */
    private static Component plain(Component component) {
        return component.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private Material material() {
        Material material = Material.matchMaterial(config.settings().withdraw().item().material());
        return material == null || material.isAir() ? Material.ECHO_SHARD : material;
    }
}
