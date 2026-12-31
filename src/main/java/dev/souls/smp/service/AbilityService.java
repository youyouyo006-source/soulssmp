package dev.souls.smp.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings;
import dev.souls.smp.config.Settings.AbilityDefinition;
import dev.souls.smp.data.PlayerProfile;

/**
 * Activates the weapon ability stored on a player's profile. Cooldowns are
 * kept in memory and start only after a cast actually happens.
 */
public final class AbilityService {
    private static final double CONE_MINIMUM_DOT = 0.35;
    private static final double VOLLEY_STEP_RADIANS = Math.toRadians(8.0);

    private final SoulService souls;
    private final ConfigManager config;
    private final Map<UUID, Long> readyAt = new HashMap<>();

    public AbilityService(SoulService souls, ConfigManager config) {
        this.souls = souls;
        this.config = config;
    }

    public enum Status {
        SUCCESS,
        ELIMINATED,
        NO_ABILITY,
        WRONG_WEAPON,
        COOLDOWN
    }

    public record ActivationResult(Status status, AbilityDefinition ability, long remainingMillis) {
    }

    public synchronized ActivationResult activate(Player player) {
        long now = System.currentTimeMillis();
        readyAt.entrySet().removeIf(entry -> entry.getValue() <= now);

        PlayerProfile profile = souls.ensureProfile(player.getUniqueId(), player.getName());
        Settings settings = config.settings();
        AbilityDefinition ability = settings.abilities().ability(profile.getAbility());
        if (ability == null) {
            ability = settings.abilities().ability(settings.abilities().defaultAbility());
        }

        if (profile.isEliminated()) {
            return new ActivationResult(Status.ELIMINATED, ability, 0L);
        }
        if (ability == null) {
            return new ActivationResult(Status.NO_ABILITY, null, 0L);
        }

        Long ready = readyAt.get(player.getUniqueId());
        if (ready != null && ready > now) {
            return new ActivationResult(Status.COOLDOWN, ability, ready - now);
        }

        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand == null || !ability.weapon().matches(hand.getType().name())) {
            return new ActivationResult(Status.WRONG_WEAPON, ability, 0L);
        }

        cast(player, ability);
        long cooldown = ability.cooldownMillis();
        if (cooldown > 0L) {
            readyAt.put(player.getUniqueId(), now + cooldown);
        } else {
            readyAt.remove(player.getUniqueId());
        }
        return new ActivationResult(Status.SUCCESS, ability, 0L);
    }

    public synchronized void clearCooldown(UUID playerId) {
        readyAt.remove(playerId);
    }

    public synchronized void clearAll() {
        readyAt.clear();
    }

    private void cast(Player player, AbilityDefinition ability) {
        switch (ability.type()) {
            case KABOOM -> kaboom(player, ability);
            case TIDAL_SURGE -> tidalSurge(player, ability);
            case SOUL_SLASH -> soulSlash(player, ability);
            case ARROW_VOLLEY -> arrowVolley(player, ability);
            case WHIRLWIND -> whirlwind(player, ability);
        }
    }

    private void kaboom(Player player, AbilityDefinition ability) {
        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        Vector look = eye.getDirection().normalize();
        double range = ability.range();

        RayTraceResult blockHit = world.rayTraceBlocks(eye, look, range, FluidCollisionMode.NEVER, true);
        double blockDistance = range;
        if (blockHit != null && blockHit.getHitPosition() != null) {
            blockDistance = Math.min(range, blockHit.getHitPosition().distance(eye.toVector()));
        }
        RayTraceResult entityHit = world.rayTraceEntities(
                eye,
                look,
                blockDistance,
                0.35,
                entity -> isTarget(entity, player)
        );

        Location center;
        if (entityHit != null && entityHit.getHitPosition() != null) {
            center = entityHit.getHitPosition().toLocation(world);
        } else if (blockHit != null && blockHit.getHitPosition() != null) {
            center = blockHit.getHitPosition().toLocation(world);
        } else {
            center = eye.clone().add(look.clone().multiply(range));
        }

        world.spawnParticle(Particle.EXPLOSION_EMITTER, center, 1, 0.0, 0.0, 0.0, 0.0);
        world.spawnParticle(Particle.CLOUD, center, 30, 1.2, 0.8, 1.2, 0.05);
        world.spawnParticle(Particle.SMOKE, center, 24, 1.0, 0.8, 1.0, 0.03);
        world.spawnParticle(Particle.FLAME, center, 20, 0.8, 0.8, 0.8, 0.02);
        world.spawnParticle(Particle.SOUL, center, 12, 1.0, 0.8, 1.0, 0.02);
        world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1.0f);

        damageArea(player, center, ability.radius(), ability.damage(), ability.knockback(), center);
    }

    private void tidalSurge(Player player, AbilityDefinition ability) {
        Vector direction = player.getEyeLocation().getDirection();
        if (direction.lengthSquared() < 1.0e-9) {
            return;
        }
        direction.normalize();
        Vector velocity = direction.multiply(ability.power());
        if (velocity.getY() < 0.15) {
            velocity.setY(0.15);
        }
        player.setFallDistance(0.0f);
        player.setVelocity(velocity);

        Location from = player.getLocation().add(0.0, 0.5, 0.0);
        World world = player.getWorld();
        world.spawnParticle(Particle.CLOUD, from, 18, 0.4, 0.3, 0.4, 0.06);
        world.spawnParticle(Particle.SOUL, from, 12, 0.3, 0.4, 0.3, 0.02);
        world.playSound(from, Sound.ITEM_TRIDENT_RIPTIDE_1, 1.0f, 1.0f);
    }

    private void soulSlash(Player player, AbilityDefinition ability) {
        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        Vector look = eye.getDirection().normalize();
        double range = ability.range();

        for (Entity entity : world.getNearbyEntities(eye, range, range, range)) {
            if (!isTarget(entity, player)) {
                continue;
            }
            LivingEntity target = (LivingEntity) entity;
            Location targetCenter = centerOf(target);
            Vector toTarget = targetCenter.toVector().subtract(eye.toVector());
            double distance = toTarget.length();
            if (distance < 0.01 || distance > range) {
                continue;
            }
            if (!AbilityMath.inCone(look, toTarget, CONE_MINIMUM_DOT)) {
                continue;
            }
            if (!player.hasLineOfSight(target)) {
                continue;
            }
            double amount = ability.damage() * AbilityMath.falloff(distance, range);
            if (amount > 0.0) {
                target.damage(amount, player);
            }
            applyKnockback(target, toTarget, ability.knockback(), 0.25);
        }

        for (int i = -3; i <= 3; i++) {
            double angle = Math.toRadians(i * 13.0);
            Vector direction = AbilityMath.rotateY(look, angle).normalize();
            Location point = eye.clone().add(direction.multiply(range * 0.75));
            world.spawnParticle(Particle.SWEEP_ATTACK, point, 1, 0.0, 0.0, 0.0, 0.0);
            world.spawnParticle(Particle.SOUL, point, 2, 0.1, 0.1, 0.1, 0.01);
        }
        world.playSound(player.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.0f, 1.0f);
    }

    private void arrowVolley(Player player, AbilityDefinition ability) {
        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        Vector base = eye.getDirection().normalize();

        for (int i = 0; i < ability.count(); i++) {
            double angle = AbilityMath.spreadAngle(i, ability.count(), VOLLEY_STEP_RADIANS);
            Vector direction = AbilityMath.rotateY(base, angle).normalize();
            Arrow arrow = player.launchProjectile(Arrow.class, direction.multiply(ability.power()));
            arrow.setDamage(ability.damage());
            arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            arrow.setCritical(true);
        }

        Location muzzle = eye.clone().add(base.clone().multiply(1.5));
        world.spawnParticle(Particle.CRIT, muzzle, 14, 0.3, 0.3, 0.3, 0.1);
        world.playSound(player.getLocation(), Sound.ENTITY_ARROW_SHOOT, 1.0f, 1.0f);
    }

    private void whirlwind(Player player, AbilityDefinition ability) {
        World world = player.getWorld();
        Location center = centerOf(player);
        double radius = ability.radius();

        for (Entity entity : world.getNearbyEntities(center, radius, radius, radius)) {
            if (!isTarget(entity, player)) {
                continue;
            }
            LivingEntity target = (LivingEntity) entity;
            Location targetCenter = centerOf(target);
            double distance = targetCenter.distance(center);
            if (distance > radius) {
                continue;
            }
            double amount = ability.damage() * AbilityMath.falloff(distance, radius);
            if (amount > 0.0) {
                target.damage(amount, player);
            }
            Vector push = targetCenter.toVector().subtract(center.toVector());
            push.setY(0.0);
            if (push.lengthSquared() < 1.0e-6) {
                push = player.getLocation().getDirection().clone().setY(0.0);
            }
            if (push.lengthSquared() < 1.0e-6) {
                push = new Vector(1.0, 0.0, 0.0);
            }
            push.normalize().multiply(ability.knockback());
            push.setY(Math.max(push.getY(), 0.0) + 0.3 + ability.knockback() * 0.15);
            target.setVelocity(target.getVelocity().add(push));
        }

        for (int i = 0; i < 24; i++) {
            double angle = Math.toRadians(i * 15.0);
            Location point = center.clone().add(Math.cos(angle) * radius * 0.85, 0.0, Math.sin(angle) * radius * 0.85);
            world.spawnParticle(Particle.SWEEP_ATTACK, point, 1, 0.0, 0.0, 0.0, 0.0);
            world.spawnParticle(Particle.CLOUD, point, 1, 0.05, 0.05, 0.05, 0.01);
        }
        world.playSound(player.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.0f, 0.8f);
    }

    private void damageArea(
            Player caster,
            Location center,
            double radius,
            double damage,
            double knockback,
            Location knockbackOrigin
    ) {
        World world = center.getWorld();
        if (world == null) {
            return;
        }
        for (Entity entity : world.getNearbyEntities(center, radius, radius, radius)) {
            if (!isTarget(entity, caster)) {
                continue;
            }
            LivingEntity target = (LivingEntity) entity;
            Location targetCenter = centerOf(target);
            double distance = targetCenter.distance(center);
            if (distance > radius) {
                continue;
            }
            double amount = damage * AbilityMath.falloff(distance, radius);
            if (amount > 0.0) {
                target.damage(amount, caster);
            }
            Vector push = targetCenter.toVector().subtract(knockbackOrigin.toVector());
            if (push.lengthSquared() < 1.0e-6) {
                push = caster.getLocation().getDirection().clone();
            }
            applyKnockback(target, push, knockback, 0.35);
        }
    }

    private static void applyKnockback(LivingEntity target, Vector direction, double strength, double lift) {
        if (strength <= 0.0 || direction.lengthSquared() < 1.0e-9) {
            return;
        }
        Vector push = direction.clone().normalize().multiply(strength);
        push.setY(Math.max(push.getY(), 0.0) + lift);
        target.setVelocity(target.getVelocity().add(push));
    }

    private static boolean isTarget(Entity entity, Player caster) {
        if (!(entity instanceof LivingEntity living)) {
            return false;
        }
        if (entity instanceof ArmorStand || entity.equals(caster) || living.isDead() || !living.isValid()) {
            return false;
        }
        return !(living instanceof Player other && other.getGameMode() == GameMode.SPECTATOR);
    }

    private static Location centerOf(LivingEntity entity) {
        return entity.getLocation().add(0.0, entity.getHeight() * 0.5, 0.0);
    }
}
