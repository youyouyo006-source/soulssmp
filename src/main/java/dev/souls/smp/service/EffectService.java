package dev.souls.smp.service;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings;
import dev.souls.smp.config.Settings.EffectSettings;
import dev.souls.smp.config.Settings.ParticleSettings;
import dev.souls.smp.config.Settings.SoundKey;
import dev.souls.smp.config.Settings.SoundSettings;

/**
 * Resolves configured particle and sound names once per reload instead of on
 * every kill. Names that do not exist on the running server are logged and
 * skipped, they never stop Souls from working.
 */
public final class EffectService {
    private final Plugin plugin;
    private final ConfigManager config;
    private final Logger logger;

    private volatile Particle gainParticle;
    private volatile Particle lossParticle;
    private volatile Map<SoundKey, ResolvedSound> sounds = Map.of();

    public EffectService(Plugin plugin, ConfigManager config) {
        this.plugin = plugin;
        this.config = config;
        this.logger = plugin.getLogger();
        refresh();
    }

    public void refresh() {
        EffectSettings settings = config.settings().effects();

        this.gainParticle = resolveParticle(settings.gainParticle(), "effects.particles.gain.type");
        this.lossParticle = resolveParticle(settings.lossParticle(), "effects.particles.loss.type");

        Map<SoundKey, ResolvedSound> resolved = new EnumMap<>(SoundKey.class);
        for (SoundKey key : SoundKey.values()) {
            SoundSettings sound = settings.sound(key);
            if (sound == null) {
                continue;
            }
            Sound bukkitSound = resolveSound(sound.key(), "effects.sounds." + key.name().toLowerCase(Locale.ROOT) + ".key");
            if (bukkitSound != null) {
                resolved.put(key, new ResolvedSound(bukkitSound, sound.volume(), sound.pitch()));
            }
        }
        this.sounds = Map.copyOf(resolved);
    }

    public void gain(Player player) {
        ParticleSettings settings = config.settings().effects().gainParticle();
        Location center = player.getLocation().add(0.0, 1.0, 0.0);
        playParticle(settings, gainParticle, center);
        playSound(SoundKey.GAIN, center);
    }

    public void loss(Player player) {
        ParticleSettings settings = config.settings().effects().lossParticle();
        Location center = player.getLocation().add(0.0, 1.0, 0.0);
        playParticle(settings, lossParticle, center);
        playSound(SoundKey.LOSS, center);
    }

    public void elimination(Location location) {
        if (location == null || location.getWorld() == null) {
            return;
        }
        playSound(SoundKey.ELIMINATION, location);
    }

    public void revive(Player player) {
        if (player == null) {
            return;
        }
        Location center = player.getLocation().add(0.0, 1.0, 0.0);
        playSound(SoundKey.REVIVE, center);
    }

    public void click(Player player) {
        ResolvedSound sound = sounds.get(SoundKey.CLICK);
        if (player == null || sound == null) {
            return;
        }
        player.playSound(player.getLocation(), sound.sound(), SoundCategory.MASTER, sound.volume(), sound.pitch());
    }

    private void playParticle(ParticleSettings settings, Particle particle, Location center) {
        if (!settings.enabled() || particle == null || center.getWorld() == null) {
            return;
        }
        center.getWorld().spawnParticle(
                particle,
                center,
                settings.count(),
                settings.spread(),
                settings.spread(),
                settings.spread(),
                settings.speed()
        );
    }

    private void playSound(SoundKey key, Location location) {
        ResolvedSound sound = sounds.get(key);
        if (sound == null || location.getWorld() == null) {
            return;
        }
        location.getWorld().playSound(location, sound.sound(), SoundCategory.PLAYERS, sound.volume(), sound.pitch());
    }

    private Particle resolveParticle(ParticleSettings settings, String path) {
        if (settings == null || !settings.enabled()) {
            return null;
        }
        NamespacedKey key = toKey(settings.type());
        Particle particle = key == null ? null : Registry.PARTICLE_TYPE.get(key);
        if (particle == null) {
            logger.warning(path + ": unknown particle '" + settings.type() + "'; particle effects are skipped");
            return null;
        }
        if (!particle.getDataType().equals(Void.class)) {
            logger.warning(path + ": particle '" + settings.type() + "' needs extra data and cannot be used here; skipped");
            return null;
        }
        return particle;
    }

    private Sound resolveSound(String name, String path) {
        NamespacedKey key = toKey(name);
        Sound sound = key == null ? null : Registry.SOUND_EVENT.get(key);
        if (sound == null) {
            logger.warning(path + ": unknown sound '" + name + "'; that sound is skipped");
        }
        return sound;
    }

    private static NamespacedKey toKey(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return null;
        }
        if (!value.contains(":")) {
            value = "minecraft:" + value;
        }
        try {
            return NamespacedKey.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private record ResolvedSound(Sound sound, float volume, float pitch) {
    }
}
