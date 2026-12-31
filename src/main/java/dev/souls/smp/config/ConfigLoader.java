package dev.souls.smp.config;

import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import dev.souls.smp.config.Settings.AbilitiesSettings;
import dev.souls.smp.config.Settings.AbilityDefinition;
import dev.souls.smp.config.Settings.AbilityType;
import dev.souls.smp.config.Settings.Announcement;
import dev.souls.smp.config.Settings.AnnouncementSettings;
import dev.souls.smp.config.Settings.Audience;
import dev.souls.smp.config.Settings.EffectSettings;
import dev.souls.smp.config.Settings.Elimination;
import dev.souls.smp.config.Settings.EliminationMode;
import dev.souls.smp.config.Settings.ItemSettings;
import dev.souls.smp.config.Settings.LeaderboardSettings;
import dev.souls.smp.config.Settings.ParticleSettings;
import dev.souls.smp.config.Settings.ResourcePackSettings;
import dev.souls.smp.config.Settings.ScoreboardSettings;
import dev.souls.smp.config.Settings.SoundKey;
import dev.souls.smp.config.Settings.SoundSettings;
import dev.souls.smp.config.Settings.WeaponType;
import dev.souls.smp.config.Settings.WithdrawSettings;
import dev.souls.smp.util.Text;

public final class ConfigLoader {
    public static final int CURRENT_VERSION = 2;

    private static final Set<String> FALLBACK_GAMEMODES = Set.of("SURVIVAL", "ADVENTURE", "CREATIVE");
    private static final Pattern ABILITY_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");
    private static final Pattern ITEM_MODEL = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9._:\\[\\]-]+");

    private ConfigLoader() {
    }

    /**
     * Reads the user's config and falls back to the bundled defaults for keys
     * that are missing. Throws instead of guessing when a value is malformed.
     */
    public static LoadedConfig load(Reader userReader, Reader defaultReader) throws ConfigException {
        return load(userReader, defaultReader, ConfigLoader::isLikelyItem);
    }

    /**
     * @param itemValidator checks that a resolved material can be held as an
     *                      item. Production passes {@code Material::isItem};
     *                      the name-only fallback keeps tests free of registry
     *                      access.
     */
    public static LoadedConfig load(
            Reader userReader,
            Reader defaultReader,
            Predicate<Material> itemValidator
    ) throws ConfigException {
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

        AbilitiesSettings abilities = abilities(values, user, defaults);
        WithdrawSettings withdraw = withdraw(values, maximum, itemValidator);
        ResourcePackSettings resourcePack = resourcePack(values);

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
                effects,
                abilities,
                withdraw,
                resourcePack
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

    /**
     * Ability entries are replaced as a list when the user's config defines
     * abilities.entries, so entries can be removed and added. Missing fields of
     * a known entry still fall back to the bundled defaults.
     */
    private static AbilitiesSettings abilities(Values values, YamlConfiguration user, YamlConfiguration defaults)
            throws ConfigException {
        String entriesPath = "abilities.entries";
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        ConfigurationSection userEntries = user.getConfigurationSection(entriesPath);
        if (userEntries != null) {
            ids.addAll(userEntries.getKeys(false));
        } else if (user.get(entriesPath) != null) {
            throw new ConfigException(entriesPath + " must be a section of abilities");
        } else {
            ConfigurationSection defaultEntries = defaults.getConfigurationSection(entriesPath);
            if (defaultEntries != null) {
                ids.addAll(defaultEntries.getKeys(false));
            }
        }
        if (ids.isEmpty()) {
            throw new ConfigException(entriesPath + " must define at least one ability");
        }

        Map<String, AbilityDefinition> entries = new LinkedHashMap<>();
        for (String id : ids) {
            if (!ABILITY_ID.matcher(id).matches()) {
                throw new ConfigException(entriesPath + "." + id
                        + " must be a lowercase id using a-z, 0-9, _ or -");
            }
            entries.put(id, ability(values, id));
        }

        String defaultAbility = values.nonEmpty("abilities.default").trim().toLowerCase(Locale.ROOT);
        if (!entries.containsKey(defaultAbility)) {
            throw new ConfigException("abilities.default (" + defaultAbility
                    + ") is not defined in abilities.entries");
        }
        int rerollCost = values.integer("abilities.reroll.cost", 0, 1_000_000);
        long rerollCooldown = values.longValue("abilities.reroll.cooldown-seconds", 0L, 31_536_000L);
        boolean avoidSame = values.bool("abilities.reroll.avoid-same");
        return new AbilitiesSettings(rerollCost, rerollCooldown, avoidSame, defaultAbility, entries);
    }

    private static AbilityDefinition ability(Values values, String id) throws ConfigException {
        String base = "abilities.entries." + id + ".";
        AbilityType type = values.enumValue(base + "type", AbilityType.class);
        String name = values.nonEmpty(base + "name");
        String icon = values.nonEmpty(base + "icon").trim().toLowerCase(Locale.ROOT);
        if (!Text.isIcon(icon)) {
            throw new ConfigException(base + "icon must be one of " + Text.ICON_NAMES + " (got " + icon + ")");
        }
        WeaponType weapon = values.enumValue(base + "weapon", WeaponType.class);
        long cooldown = values.longValue(base + "cooldown-seconds", 0L, 31_536_000L);

        double damage = 0.0;
        double radius = 0.0;
        double range = 0.0;
        double power = 0.0;
        double knockback = 0.0;
        int count = 0;
        switch (type) {
            case KABOOM -> {
                damage = values.optionalNumber(base + "damage", 8.0, 0.0, 200.0);
                radius = values.optionalNumber(base + "radius", 5.0, 0.5, 32.0);
                range = values.optionalNumber(base + "range", 24.0, 1.0, 128.0);
                knockback = values.optionalNumber(base + "knockback", 1.2, 0.0, 10.0);
            }
            case TIDAL_SURGE -> power = values.optionalNumber(base + "power", 1.3, 0.1, 10.0);
            case SOUL_SLASH -> {
                damage = values.optionalNumber(base + "damage", 6.0, 0.0, 200.0);
                range = values.optionalNumber(base + "range", 4.5, 0.5, 16.0);
                knockback = values.optionalNumber(base + "knockback", 0.4, 0.0, 10.0);
            }
            case ARROW_VOLLEY -> {
                count = values.optionalInteger(base + "count", 5, 1, 32);
                power = values.optionalNumber(base + "power", 1.4, 0.1, 10.0);
                damage = values.optionalNumber(base + "damage", 4.0, 0.1, 100.0);
            }
            case WHIRLWIND -> {
                damage = values.optionalNumber(base + "damage", 5.0, 0.0, 200.0);
                radius = values.optionalNumber(base + "radius", 4.5, 0.5, 16.0);
                knockback = values.optionalNumber(base + "knockback", 0.8, 0.0, 10.0);
            }
            default -> throw new ConfigException(base + "type is not supported");
        }
        return new AbilityDefinition(id, type, name, icon, weapon, cooldown, damage, radius, range, power, knockback, count);
    }

    private static WithdrawSettings withdraw(
            Values values,
            int maximumSouls,
            Predicate<Material> itemValidator
    ) throws ConfigException {
        int minimumRemaining = values.integer("withdraw.minimum-remaining", 1, 1_000_000);
        if (minimumRemaining > maximumSouls) {
            throw new ConfigException("withdraw.minimum-remaining (" + minimumRemaining
                    + ") cannot be greater than souls.maximum (" + maximumSouls + ")");
        }
        int maxAmount = values.integer("withdraw.max-amount", 1, 2304);
        boolean redeem = values.bool("withdraw.redeem");
        String materialName = values.nonEmpty("withdraw.item.material").trim();
        Material material = Material.matchMaterial(materialName);
        if (material == null || !itemValidator.test(material)) {
            throw new ConfigException("withdraw.item.material must be a valid item material (got " + materialName + ")");
        }
        String name = values.nonEmpty("withdraw.item.name");
        List<String> lore = values.stringList("withdraw.item.lore");
        String itemModel = values.string("withdraw.item.item-model").trim();
        if (!itemModel.isEmpty() && !ITEM_MODEL.matcher(itemModel).matches()) {
            throw new ConfigException("withdraw.item.item-model must look like namespace:path or be empty (got "
                    + itemModel + ")");
        }
        return new WithdrawSettings(minimumRemaining, maxAmount, redeem,
                new ItemSettings(material.name(), name, lore, itemModel));
    }

    private static ResourcePackSettings resourcePack(Values values) throws ConfigException {
        boolean enabled = values.bool("resource-pack.enabled");
        String publicUrl = values.string("resource-pack.public-url").trim();
        if (!publicUrl.isEmpty()) {
            validateHttpUrl(publicUrl, "resource-pack.public-url");
        }
        String bindAddress = values.nonEmpty("resource-pack.bind-address").trim();
        int port = values.integer("resource-pack.port", 1, 65535);
        String publicHost = values.string("resource-pack.public-host").trim();
        if (!publicHost.isEmpty() && !HOST.matcher(publicHost).matches()) {
            throw new ConfigException("resource-pack.public-host must be a hostname or IP address without a scheme or path (got "
                    + publicHost + ")");
        }
        String prompt = values.string("resource-pack.prompt");
        boolean force = values.bool("resource-pack.force");
        return new ResourcePackSettings(enabled, publicUrl, bindAddress, port, publicHost, prompt, force);
    }

    private static boolean isLikelyItem(Material material) {
        return material != Material.AIR && !material.name().endsWith("_AIR");
    }

    private static void validateHttpUrl(String raw, String path) throws ConfigException {
        try {
            URI uri = new URI(raw);
            String scheme = uri.getScheme();
            boolean http = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
            if (!http || uri.getHost() == null) {
                throw new ConfigException(path + " must be a valid http:// or https:// URL");
            }
        } catch (URISyntaxException e) {
            throw new ConfigException(path + " must be a valid http:// or https:// URL");
        }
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

        private double optionalNumber(String path, double fallback, double min, double max) throws ConfigException {
            if (raw(path) == null) {
                return fallback;
            }
            return number(path, min, max);
        }

        private int optionalInteger(String path, int fallback, int min, int max) throws ConfigException {
            if (raw(path) == null) {
                return fallback;
            }
            return integer(path, min, max);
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
