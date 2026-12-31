package dev.souls.smp.listener;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.Event.Result;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.service.ScoreboardService;
import dev.souls.smp.service.SoulService;
import dev.souls.smp.service.SoulShardFactory;
import dev.souls.smp.service.SoulService.RedeemResult;
import dev.souls.smp.util.Text;

/**
 * Handles right-click redemption of Soul Shards and blocks using them as a
 * crafting ingredient so tagged items cannot be duplicated through recipes.
 */
public final class ShardListener implements Listener {
    private final SoulService souls;
    private final ConfigManager config;
    private final SoulShardFactory shards;
    private final ScoreboardService scoreboards;
    private final Map<UUID, Integer> lastRedeemTick = new HashMap<>();

    public ShardListener(
            SoulService souls,
            ConfigManager config,
            SoulShardFactory shards,
            ScoreboardService scoreboards
    ) {
        this.souls = souls;
        this.config = config;
        this.shards = shards;
        this.scoreboards = scoreboards;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        EquipmentSlot hand = event.getHand();
        if (hand == null || !event.getAction().isRightClick()) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (item == null) {
            item = SoulShardFactory.itemInHand(player, hand);
        }
        if (!shards.isShard(item)) {
            return;
        }
        if (!config.settings().withdraw().redeem()) {
            return;
        }

        event.setCancelled(true);
        event.setUseInteractedBlock(Result.DENY);
        event.setUseItemInHand(Result.DENY);

        if (!player.hasPermission("souls.redeem")) {
            send(player, "no-permission");
            return;
        }

        int tick = Bukkit.getCurrentTick();
        Integer last = lastRedeemTick.get(player.getUniqueId());
        if (last != null && last == tick) {
            // Both hands can fire an interact event for the same click.
            return;
        }
        lastRedeemTick.put(player.getUniqueId(), tick);

        souls.ensureProfile(player.getUniqueId(), player.getName());
        RedeemResult result = souls.redeem(player.getUniqueId(), item.getAmount());
        Object[] placeholders = {
                "amount", result.redeemed(),
                "requested", result.requested(),
                "souls", result.soulsAfter(),
                "max", result.maximum(),
                "icon", Text.iconToken("shard")
        };
        switch (result.status()) {
            case SUCCESS -> {
                shards.consume(player, hand, result.redeemed());
                send(player, "redeem.success", placeholders);
                redeemEffects(player);
                scoreboards.updateAll();
            }
            case PARTIAL -> {
                shards.consume(player, hand, result.redeemed());
                send(player, "redeem.partial", placeholders);
                redeemEffects(player);
                scoreboards.updateAll();
            }
            case ELIMINATED -> send(player, "redeem.eliminated", placeholders);
            case DISABLED -> send(player, "redeem.disabled", placeholders);
            case AT_MAXIMUM -> send(player, "redeem.at-max", placeholders);
        }
    }

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (shards.isShard(item)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastRedeemTick.remove(event.getPlayer().getUniqueId());
    }

    private void redeemEffects(Player player) {
        player.getWorld().spawnParticle(
                Particle.TOTEM_OF_UNDYING,
                player.getLocation().add(0.0, 1.0, 0.0),
                16, 0.35, 0.5, 0.35, 0.05
        );
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.2f);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.0f);
    }

    private void send(Player player, String key, Object... placeholders) {
        player.sendMessage(Text.component(config.messages().prefixed(key, placeholders)));
    }
}
