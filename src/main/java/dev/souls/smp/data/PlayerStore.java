package dev.souls.smp.data;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * UUID-keyed profiles backed by data/players.yml. The file is rewritten
 * atomically whenever a profile changes.
 */
public final class PlayerStore {
    private static final int FORMAT = 1;

    private final Path file;
    private final Logger logger;
    private final Map<UUID, PlayerProfile> profiles = new LinkedHashMap<>();
    private final Map<String, UUID> byName = new HashMap<>();

    private List<PlayerProfile> sorted;
    private Map<UUID, Integer> ranks;

    public PlayerStore(Path file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    public synchronized void load(int startingSouls, int minimumSouls, int maximumSouls) throws IOException {
        profiles.clear();
        byName.clear();
        invalidate();
        if (!Files.exists(file)) {
            return;
        }

        YamlConfiguration yaml = new YamlConfiguration();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            yaml.load(reader);
        } catch (InvalidConfigurationException e) {
            throw new IOException("players.yml is not valid YAML: " + e.getMessage(), e);
        }

        ConfigurationSection root = yaml.getConfigurationSection("players");
        if (root == null) {
            return;
        }

        for (String rawUuid : root.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(rawUuid);
            } catch (IllegalArgumentException e) {
                throw new IOException("players.yml contains an invalid UUID: " + rawUuid, e);
            }
            ConfigurationSection section = root.getConfigurationSection(rawUuid);
            if (section == null) {
                throw new IOException("players.yml entry " + rawUuid + " is not a section");
            }

            String name = section.getString("name", "Unknown");
            if (name == null || name.isBlank()) {
                name = "Unknown";
            }
            int rawSouls = readSouls(section, startingSouls, rawUuid);
            int souls = Math.max(minimumSouls, Math.min(maximumSouls, rawSouls));

            PlayerProfile profile = new PlayerProfile(uuid, name, souls);
            profile.setEliminated(rawSouls <= 0 || section.getBoolean("eliminated", false));
            String previous = section.getString("previous-gamemode");
            if (previous != null && !previous.isBlank()) {
                profile.setPreviousGameMode(previous);
            }
            profile.setPendingGameModeRestore(section.getBoolean("pending-gamemode-restore", false));
            String ability = section.getString("ability");
            if (ability != null && !ability.isBlank()) {
                profile.setAbility(ability);
            }

            profiles.put(uuid, profile);
            byName.put(name.toLowerCase(Locale.ROOT), uuid);
        }
        invalidate();
    }

    private int readSouls(ConfigurationSection section, int fallback, String rawUuid) throws IOException {
        Object raw = section.get("souls");
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof Byte || raw instanceof Short || raw instanceof Integer || raw instanceof Long)) {
            throw new IOException("players.yml entry " + rawUuid + " has a non-integer souls value");
        }
        long value = ((Number) raw).longValue();
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IOException("players.yml entry " + rawUuid + " has an out-of-range souls value");
        }
        return (int) value;
    }

    public synchronized PlayerProfile getOrCreate(UUID uuid, String name, int startingSouls) {
        PlayerProfile existing = profiles.get(uuid);
        if (existing == null) {
            PlayerProfile profile = new PlayerProfile(uuid, name, startingSouls);
            profiles.put(uuid, profile);
            byName.put(name.toLowerCase(Locale.ROOT), uuid);
            invalidate();
            saveLocked();
            return profile;
        }
        if (!existing.getName().equals(name)) {
            removeNameIndex(existing);
            existing.setName(name);
            byName.put(name.toLowerCase(Locale.ROOT), uuid);
            invalidate();
            saveLocked();
        }
        return existing;
    }

    public synchronized Optional<PlayerProfile> find(UUID uuid) {
        return Optional.ofNullable(profiles.get(uuid));
    }

    public synchronized Optional<PlayerProfile> findByName(String name) {
        if (name == null) {
            return Optional.empty();
        }
        UUID uuid = byName.get(name.toLowerCase(Locale.ROOT));
        return Optional.ofNullable(uuid == null ? null : profiles.get(uuid));
    }

    public synchronized List<PlayerProfile> all() {
        return List.copyOf(profiles.values());
    }

    public synchronized List<String> profileNames() {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (PlayerProfile profile : profiles.values()) {
            names.add(profile.getName());
        }
        return List.copyOf(names);
    }

    public synchronized int size() {
        return profiles.size();
    }

    /**
     * Highest Souls first. Ties are sorted by name, then UUID, so ranks are stable.
     */
    public synchronized List<PlayerProfile> leaderboard() {
        if (sorted == null) {
            List<PlayerProfile> list = new ArrayList<>(profiles.values());
            list.sort(Comparator.comparingInt(PlayerProfile::getSouls).reversed()
                    .thenComparing(p -> p.getName().toLowerCase(Locale.ROOT))
                    .thenComparing(p -> p.getUuid().toString()));
            sorted = Collections.unmodifiableList(list);
        }
        return sorted;
    }

    public synchronized int rankOf(UUID uuid) {
        if (ranks == null) {
            List<PlayerProfile> list = leaderboard();
            Map<UUID, Integer> map = new HashMap<>(list.size());
            for (int i = 0; i < list.size(); i++) {
                map.put(list.get(i).getUuid(), i + 1);
            }
            ranks = map;
        }
        return ranks.getOrDefault(uuid, 0);
    }

    /**
     * Call after mutating a profile, then persist once for the whole transaction.
     */
    public synchronized void saveChanges() {
        invalidate();
        saveLocked();
    }

    private void invalidate() {
        sorted = null;
        ranks = null;
    }

    private void removeNameIndex(PlayerProfile profile) {
        String key = profile.getName().toLowerCase(Locale.ROOT);
        if (profile.getUuid().equals(byName.get(key))) {
            byName.remove(key);
        }
    }

    private void saveLocked() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("format", FORMAT);
        for (PlayerProfile profile : profiles.values()) {
            String path = "players." + profile.getUuid();
            yaml.set(path + ".name", profile.getName());
            yaml.set(path + ".souls", profile.getSouls());
            yaml.set(path + ".eliminated", profile.isEliminated());
            if (profile.getPreviousGameMode() != null) {
                yaml.set(path + ".previous-gamemode", profile.getPreviousGameMode());
            }
            if (profile.isPendingGameModeRestore()) {
                yaml.set(path + ".pending-gamemode-restore", true);
            }
            if (profile.getAbility() != null) {
                yaml.set(path + ".ability", profile.getAbility());
            }
        }
        try {
            YamlFiles.save(yaml, file);
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not save " + file + ". Recent Soul changes may be lost on restart.", e);
        }
    }
}
