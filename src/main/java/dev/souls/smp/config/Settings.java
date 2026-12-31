package dev.souls.smp.config;

import java.util.Collections;
import java.util.LinkedHashMap;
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
        EffectSettings effects,
        AbilitiesSettings abilities,
        WithdrawSettings withdraw,
        ResourcePackSettings resourcePack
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

    public record AbilitiesSettings(
            int rerollCost,
            long rerollCooldownSeconds,
            boolean rerollAvoidSame,
            String defaultAbility,
            Map<String, AbilityDefinition> entries
    ) {
        public AbilitiesSettings {
            entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
        }

        public AbilityDefinition ability(String id) {
            return id == null ? null : entries.get(id);
        }

        public List<String> ids() {
            return List.copyOf(entries.keySet());
        }

        public long rerollCooldownMillis() {
            return rerollCooldownSeconds * 1000L;
        }
    }

    public enum AbilityType {
        KABOOM,
        TIDAL_SURGE,
        SOUL_SLASH,
        ARROW_VOLLEY,
        WHIRLWIND
    }

    public enum WeaponType {
        MACE("Mace"),
        TRIDENT("Trident"),
        SWORD("Sword"),
        BOW("Bow"),
        AXE("Axe");

        private final String displayName;

        WeaponType(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }

        /**
         * Matches a Bukkit Material name. Kept as a String so ability rules can
         * be tested without initialising the server material registry.
         */
        public boolean matches(String materialName) {
            if (materialName == null) {
                return false;
            }
            return switch (this) {
                case MACE -> materialName.equals("MACE");
                case TRIDENT -> materialName.equals("TRIDENT");
                case SWORD -> materialName.endsWith("_SWORD");
                case BOW -> materialName.equals("BOW");
                case AXE -> materialName.endsWith("_AXE");
            };
        }
    }

    public record AbilityDefinition(
            String id,
            AbilityType type,
            String name,
            String icon,
            WeaponType weapon,
            long cooldownSeconds,
            double damage,
            double radius,
            double range,
            double power,
            double knockback,
            int count
    ) {
        public long cooldownMillis() {
            return cooldownSeconds * 1000L;
        }
    }

    public record WithdrawSettings(int minimumRemaining, int maxAmount, boolean redeem, ItemSettings item) {
    }

    public record ItemSettings(String material, String name, List<String> lore, String itemModel) {
        public ItemSettings {
            lore = List.copyOf(lore);
        }
    }

    public record ResourcePackSettings(
            boolean enabled,
            String publicUrl,
            String bindAddress,
            int port,
            String publicHost,
            String prompt,
            boolean force
    ) {
    }
}
