package dev.souls.smp.listener;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.service.AnnouncementService;
import dev.souls.smp.service.EffectService;
import dev.souls.smp.service.EliminationHandler;
import dev.souls.smp.service.ScoreboardService;
import dev.souls.smp.service.SoulService;
import dev.souls.smp.util.Numbers;
import dev.souls.smp.util.Text;

public final class CombatListener implements Listener {
    private final SoulService souls;
    private final ConfigManager config;
    private final EffectService effects;
    private final AnnouncementService announcements;
    private final EliminationHandler elimination;
    private final ScoreboardService scoreboards;
    private final Set<UUID> resolvingDeaths = ConcurrentHashMap.newKeySet();

    public CombatListener(
            SoulService souls,
            ConfigManager config,
            EffectService effects,
            AnnouncementService announcements,
            EliminationHandler elimination,
            ScoreboardService scoreboards
    ) {
        this.souls = souls;
        this.config = config;
        this.effects = effects;
        this.announcements = announcements;
        this.elimination = elimination;
        this.scoreboards = scoreboards;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Player attacker = attackerOf(event);
        if (attacker == null) {
            return;
        }
        double bonus = souls.damageBonus(attacker.getUniqueId());
        if (bonus > 0.0) {
            event.setDamage(event.getDamage() + bonus);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        // Some death plugins fire a second event while handling the first one.
        if (!resolvingDeaths.add(victim.getUniqueId())) {
            return;
        }
        try {
            resolveKill(event, killer, victim);
        } finally {
            resolvingDeaths.remove(victim.getUniqueId());
        }
    }

    private void resolveKill(PlayerDeathEvent event, Player killer, Player victim) {
        SoulService.KillResult result = souls.handleKill(
                killer.getUniqueId(),
                killer.getName(),
                victim.getUniqueId(),
                victim.getName(),
                System.currentTimeMillis()
        );
        Object[] placeholders = {
                "killer", killer.getName(),
                "victim", victim.getName(),
                "amount", result.transferred(),
                "killer_souls", result.killerSouls(),
                "victim_souls", result.victimSouls(),
                "max", souls.settings().maximumSouls()
        };

        switch (result.status()) {
            case TRANSFERRED -> {
                killer.sendMessage(Text.component(config.messages().prefixed("kill.attacker", placeholders)));
                victim.sendMessage(Text.component(config.messages().prefixed("kill.victim", placeholders)));
                event.deathMessage(Text.component(config.messages().raw(
                        result.eliminatedNow() ? "death.eliminated" : "death.pvp", placeholders)));

                effects.gain(killer);
                effects.loss(victim);
                announcements.kill(
                        victim.getLocation(),
                        killer.getName(),
                        victim.getName(),
                        result.transferred(),
                        result.killerSouls(),
                        result.victimSouls()
                );
                scoreboards.updateAll();

                if (result.eliminatedNow()) {
                    elimination.eliminate(victim, killer, true);
                }
            }
            case COOLDOWN -> {
                killer.sendMessage(Text.component(config.messages().prefixed(
                        "kill.cooldown",
                        "victim", victim.getName(),
                        "time", Numbers.duration(result.cooldownRemainingMillis())
                )));
                event.deathMessage(Text.component(config.messages().raw("death.pvp-no-transfer", placeholders)));
            }
            case VICTIM_AT_MINIMUM -> {
                killer.sendMessage(Text.component(config.messages().prefixed("kill.victim-floor", placeholders)));
                event.deathMessage(Text.component(config.messages().raw("death.pvp-no-transfer", placeholders)));
            }
            case KILLER_AT_MAXIMUM -> {
                killer.sendMessage(Text.component(config.messages().prefixed("kill.killer-cap", placeholders)));
                event.deathMessage(Text.component(config.messages().raw("death.pvp-no-transfer", placeholders)));
            }
            case IGNORED -> {
            }
        }
    }

    private Player attackerOf(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player) {
            return player;
        }
        if (event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            return player;
        }
        return null;
    }
}
