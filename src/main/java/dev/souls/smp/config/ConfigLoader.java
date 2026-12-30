package dev.souls.smp.config;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import dev.souls.smp.config.Settings.Announcement;
import dev.souls.smp.config.Settings.AnnouncementSettings;
import dev.souls.smp.config.Settings.Audience;
import dev.souls.smp.config.Settings.EffectSettings;
import dev.souls.smp.config.Settings.Elimination;
import dev.souls.smp.config.Settings.EliminationMode;
import dev.souls.smp.config.Settings.LeaderboardSettings;
import dev.souls.smp.config.Settings.ParticleSettings;
import dev.souls.smp.config.Settings.ScoreboardSettings;
import dev.souls.smp.config.Settings.SoundKey;
import dev.souls.smp.config.Settings.SoundSettings;

public final class ConfigLoader {
    public static final int CURRENT_VERSION = 1;

    private static final Set<String> FALLBACK_GAMEMODES = Set.of("SURVIVAL", "ADVENTURE", "CREATIVE");

    private ConfigLoader() {
    }

    /**
     * Reads the user's config and falls back to the bundled defaults for keys
     * that are missing. Throws instead of guessing when a value is malformed.
     */
    public static LoadedConfig load(Reader userReader, Reader defaultReader) throws ConfigException {
        YamlConfiguration user = new YamlConfiguration();
        YamlConfiguration defaults = new YamlConfiguration();
        try {
            user.load(userReader);
            defaults.load(defaultReader);
        } catch (IOException | InvalidConfigurationException e) {
            throw new ConfigException(shortMessage(e), e);
        }

        Values values = new Values(user, defaults);

        int version = values.integer("config-version", 1, Integer.MAX_VALUE);
        if (version > CURRENT_VERSION) {
            throw new ConfigException("config-version " + version + " is newer than this build supports ("
                    + CURRENT_VERSION + ")");
        }

        int minimum = values.integer("souls.minimum", 0, 1_000_000);
        int maximum = values.integer("souls.maximum", 1, 1_000_000);
        if (maximum < minimum) {
            throw new ConfigException("souls.maximum (" + maximum + ") must be at least souls.minimum (" + minimum + ")");
        }
        int starting = values.integer("souls.starting", minimum, maximum);
        int perKill = values.integer("souls.per-kill", 1, 1_000_000);
        int revive = values.integer("souls.revive", 1, maximum);
        if (revive < minimum) {
            throw new ConfigException("souls.revive (" + revive + ") must be at least souls.minimum (" + minimum + ")");
        }
        long pairCooldown = values.longValue("souls.pair-cooldown-seconds", 0L, 315_360_000L);

        double damagePerSoul = values.number("strength.damage-per-soul", 0.0, 1000.0);
        double maxDamageBonus = values.number("strength.max-damage-bonus", 0.0, 1000.0);

        EliminationMode eliminationMode = values.enumValue("elimination.mode", EliminationMode.class);
        String banReason = values.nonEmpty("elimination.ban-reason");
        String fallbackGameMode = values.string("elimination.fallback-gamemode").trim().toUpperCase(Locale.ROOT);
        if (!FALLBACK_GAMEMODES.contains(fallbackGameMode)) {
            throw new ConfigException("elimination.fallback-gamemode must be one of " + FALLBACK_GAMEMODES);
        }
        Elimination elimination = new Elimination(eliminationMode, banReason, fallbackGameMode);

        boolean scoreboardEnabled = values.bool("scoreboard.enabled");
        String scoreboardTitle = values.nonEmpty("scoreboard.title");
        List<String> scoreboardLines = values.stringList("scoreboard.lines");
        if (scoreboardLines.size() > 15) {
            throw new ConfigException("scoreboard.lines can have at most 15 lines (got " + scoreboardLines.size() + ")");
        }
        for (int i = 0; i < scoreboardLines.size(); i++) {
            if (scoreboardLines.get(i).length() > 64) {
                throw new ConfigException("scoreboard.lines line " + (i + 1)
                        + " is longer than 64 characters; sidebar lines use team prefixes");
            }
        }
        ScoreboardSettings scoreboard = new ScoreboardSettings(scoreboardEnabled, scoreboardTitle, scoreboardLines);

        boolean leaderboardGui = values.bool("leaderboard.gui");
        String leaderboardTitle = values.nonEmpty("leaderboard.title");
        int chatSize = values.integer("leaderboard.chat-size", 1, 50);
        LeaderboardSettings leaderboard = new LeaderboardSettings(leaderboardGui, leaderboardTitle, chatSize);

        AnnouncementSettings announcements = new AnnouncementSettings(
                announcement(values, "announcements.kill"),
                announcement(values, "announcements.elimination"),
                announcement(values, "announcements.revive")
        );

        ParticleSettings gainParticle = particle(values, "effects.particles.gain");
        ParticleSettings lossParticle = particle(values, "effects.particles.loss");
        Map<SoundKey, SoundSettings> sounds = new EnumMap<>(SoundKey.class);
        for (SoundKey key : SoundKey.values()) {
            String path = "effects.sounds." + key.name().toLowerCase(Locale.ROOT);
            String soundKey = values.nonEmpty(path + ".key");
            float volume = (float) values.number(path + ".volume", 0.0, 4.0);
            float pitch = (float) values.number(path + ".pitch", 0.5, 2.0);
            sounds.put(key, new SoundSettings(soundKey, volume, pitch));
        }
        EffectSettings effects = new EffectSettings(gainParticle, lossParticle, sounds);

        Settings settings = new Settings(
                starting,
                minimum,
                maximum,
                perKill,
                revive,
                pairCooldown,
                damagePerSoul,
                maxDamageBonus,
                elimination,
                scoreboard,
                leaderboard,
                announcements,
                effects
        );

        Messages messages = loadMessages(user, defaults);
        return new LoadedConfig(settings, messages, version);
    }

    private static Announcement announcement(Values values, String path) throws ConfigException {
        boolean enabled = values.bool(path + ".enabled");
        Audience audience = values.enumValue(path + ".audience", Audience.class);
        double radius = values.number(path + ".nearby-radius", 1.0, 10_000.0);
        int interval = values.integer(path + ".interval-ticks", 1, 200);
        List<String> frames = values.stringList(path + ".frames");
        if (enabled && frames.isEmpty()) {
            throw new ConfigException(path + ".frames cannot be empty while the announcement is enabled");
        }
        return new Announcement(enabled, audience, radius, interval, frames);
    }

    private static ParticleSettings particle(Values values, String path) throws ConfigException {
        boolean enabled = values.bool(path + ".enabled");
        String type = values.nonEmpty(path + ".type");
        int count = values.integer(path + ".count", 1, 500);
        double spread = values.number(path + ".spread", 0.0, 10.0);
        double speed = values.number(path + ".speed", 0.0, 10.0);
        return new ParticleSettings(enabled, type, count, spread, speed);
    }

    private static Messages loadMessages(YamlConfiguration user, YamlConfiguration defaults) {
        Map<String, String> strings = new HashMap<>();
        Map<String, List<String>> lists = new HashMap<>();

        ConfigurationSection defaultMessages = defaults.getConfigurationSection("messages");
        if (defaultMessages != null) {
            flatten(defaultMessages, "", strings, lists);
        }
        ConfigurationSection userMessages = user.getConfigurationSection("messages");
        if (userMessages != null) {
            flatten(userMessages, "", strings, lists);
        }

        String prefix = strings.getOrDefault("prefix", "&8[&5SOULS&8]");
        return new Messages(prefix, strings, lists);
    }

    private static void flatten(
            ConfigurationSection section,
            String prefix,
            Map<String, String> strings,
            Map<String, List<String>> lists
    ) {
        for (String key : section.getKeys(false)) {
            String path = prefix.isEmpty() ? key : prefix + "." + key;
            Object value = section.get(key);
            if (value instanceof ConfigurationSection child) {
                flatten(child, path, strings, lists);
            } else if (value instanceof List<?> list) {
                List<String> items = new ArrayList<>(list.size());
                for (Object item : list) {
                    if (item != null) {
                        items.add(String.valueOf(item));
                    }
                }
                lists.put(path, List.copyOf(items));
                strings.remove(path);
            } else if (value != null) {
                strings.put(path, String.valueOf(value));
                lists.remove(path);
            }
        }
    }

    private static String shortMessage(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return message.replace('\n', ' ').replace('\r', ' ').trim();
    }

    private static final class Values {
        private final YamlConfiguration user;
        private final YamlConfiguration defaults;

        private Values(YamlConfiguration user, YamlConfiguration defaults) {
            this.user = user;
            this.defaults = defaults;
        }

        private Object raw(String path) {
            Object value = user.get(path);
            return value != null ? value : defaults.get(path);
        }

        private String string(String path) throws ConfigException {
            Object value = raw(path);
            if (value == null) {
                throw new ConfigException("Missing config value: " + path);
            }
            if (!(value instanceof String text)) {
                throw new ConfigException(path + " must be text, got " + value);
            }
            return text;
        }

        private String nonEmpty(String path) throws ConfigException {
            String value = string(path);
            if (value.isBlank()) {
                throw new ConfigException(path + " cannot be empty");
            }
            return value;
        }

        private boolean bool(String path) throws ConfigException {
            Object value = raw(path);
            if (value instanceof Boolean flag) {
                return flag;
            }
            if (value == null) {
                throw new ConfigException("Missing config value: " + path);
            }
            throw new ConfigException(path + " must be true or false, got " + value);
        }

        private int integer(String path, int min, int max) throws ConfigException {
            Object value = raw(path);
            if (value == null) {
                throw new ConfigException("Missing config value: " + path);
            }
            if (!(value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)) {
                throw new ConfigException(path + " must be a whole number, got " + value);
            }
            long number = ((Number) value).longValue();
            if (number < min || number > max) {
                throw new ConfigException(path + " must be between " + min + " and " + max + " (got " + number + ")");
            }
            return (int) number;
        }

        private long longValue(String path, long min, long max) throws ConfigException {
            Object value = raw(path);
            if (value == null) {
                throw new ConfigException("Missing config value: " + path);
            }
            if (!(value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)) {
                throw new ConfigException(path + " must be a whole number, got " + value);
            }
            long number = ((Number) value).longValue();
            if (number < min || number > max) {
                throw new ConfigException(path + " must be between " + min + " and " + max + " (got " + number + ")");
            }
            return number;
        }

        private double number(String path, double min, double max) throws ConfigException {
            Object value = raw(path);
            if (value == null) {
                throw new ConfigException("Missing config value: " + path);
            }
            if (!(value instanceof Number numberValue)) {
                throw new ConfigException(path + " must be a number, got " + value);
            }
            double number = numberValue.doubleValue();
            if (!Double.isFinite(number) || number < min || number > max) {
                throw new ConfigException(path + " must be between " + min + " and " + max + " (got " + number + ")");
            }
            return number;
        }

        private List<String> stringList(String path) throws ConfigException {
            Object value = raw(path);
            if (value == null) {
                throw new ConfigException("Missing config value: " + path);
            }
            if (!(value instanceof List<?> list)) {
                throw new ConfigException(path + " must be a list");
            }
            List<String> result = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item == null || item instanceof ConfigurationSection || item instanceof Map<?, ?>) {
                    throw new ConfigException(path + " must only contain text values");
                }
                result.add(String.valueOf(item));
            }
            return List.copyOf(result);
        }

        private <E extends Enum<E>> E enumValue(String path, Class<E> type) throws ConfigException {
            String raw = string(path).trim().toUpperCase(Locale.ROOT).replace('-', '_');
            for (E constant : type.getEnumConstants()) {
                if (constant.name().equals(raw)) {
                    return constant;
                }
            }
            throw new ConfigException(path + " must be one of " + List.of(type.getEnumConstants()) + " (got " + raw + ")");
        }
    }
}
