package dev.souls.smp.config;

import java.util.List;
import java.util.Map;

/**
 * Immutable snapshot of config.yml. Bukkit types are kept out of this class so
 * the game logic can be tested without a running server.
 */
public record Settings(
        int startingSouls,
        int minimumSouls,
        int maximumSouls,
        int soulsPerKill,
        int reviveSouls,
        long pairCooldownSeconds,
        double damagePerSoul,
        double maxDamageBonus,
        Elimination elimination,
        ScoreboardSettings scoreboard,
        LeaderboardSettings leaderboard,
        AnnouncementSettings announcements,
        EffectSettings effects
) {
    public double damageBonus(int souls) {
        return Math.min(maxDamageBonus, Math.max(0, souls) * damagePerSoul);
    }

    public long pairCooldownMillis() {
        return pairCooldownSeconds * 1000L;
    }

    public record Elimination(EliminationMode mode, String banReason, String fallbackGameMode) {
    }

    public enum EliminationMode {
        SPECTATOR,
        BAN
    }

    public record ScoreboardSettings(boolean enabled, String title, List<String> lines) {
        public ScoreboardSettings {
            lines = List.copyOf(lines);
        }
    }

    public record LeaderboardSettings(boolean gui, String title, int chatSize) {
    }

    public record AnnouncementSettings(Announcement kill, Announcement elimination, Announcement revive) {
    }

    public record Announcement(
            boolean enabled,
            Audience audience,
            double nearbyRadius,
            int intervalTicks,
            List<String> frames
    ) {
        public Announcement {
            frames = List.copyOf(frames);
        }
    }

    public enum Audience {
        SERVER,
        WORLD,
        NEARBY
    }

    public record EffectSettings(
            ParticleSettings gainParticle,
            ParticleSettings lossParticle,
            Map<SoundKey, SoundSettings> sounds
    ) {
        public EffectSettings {
            sounds = Map.copyOf(sounds);
        }

        public SoundSettings sound(SoundKey key) {
            return sounds.get(key);
        }
    }

    public record ParticleSettings(boolean enabled, String type, int count, double spread, double speed) {
    }

    public record SoundSettings(String key, float volume, float pitch) {
    }

    public enum SoundKey {
        GAIN,
        LOSS,
        ELIMINATION,
        REVIVE,
        CLICK
    }
}
