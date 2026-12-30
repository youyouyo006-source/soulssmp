package dev.souls.smp.data;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Remembers the last time a killer took Souls from a victim. Stored separately
 * from profiles so pruning old pairs never touches player data.
 */
public final class CooldownStore {
    private static final int FORMAT = 1;

    private final Path file;
    private final Logger logger;
    private final Map<String, Long> lastKills = new HashMap<>();

    public CooldownStore(Path file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    public synchronized void load() throws IOException {
        lastKills.clear();
        if (!Files.exists(file)) {
            return;
        }

        YamlConfiguration yaml = new YamlConfiguration();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            yaml.load(reader);
        } catch (InvalidConfigurationException e) {
            throw new IOException("anti-farm.yml is not valid YAML: " + e.getMessage(), e);
        }

        ConfigurationSection root = yaml.getConfigurationSection("pairs");
        if (root == null) {
            return;
        }
        for (String pair : root.getKeys(false)) {
            long timestamp = root.getLong(pair, 0L);
            if (timestamp > 0L) {
                lastKills.put(pair, timestamp);
            }
        }
    }

    public synchronized long remainingMillis(UUID killer, UUID victim, long cooldownMillis, long now) {
        if (cooldownMillis <= 0L) {
            return 0L;
        }
        Long last = lastKills.get(key(killer, victim));
        if (last == null) {
            return 0L;
        }
        long elapsed = Math.max(0L, now - last);
        return elapsed >= cooldownMillis ? 0L : cooldownMillis - elapsed;
    }

    public synchronized void record(UUID killer, UUID victim, long cooldownMillis, long now) {
        if (cooldownMillis <= 0L) {
            return;
        }
        prune(now, cooldownMillis);
        lastKills.put(key(killer, victim), now);
        persist();
    }

    /**
     * Drops expired pairs and writes the file if anything changed.
     */
    public synchronized void pruneAndSave(long cooldownMillis, long now) {
        int removed = prune(now, cooldownMillis);
        if (removed > 0) {
            persist();
        }
    }

    private int prune(long now, long cooldownMillis) {
        if (lastKills.isEmpty()) {
            return 0;
        }
        int before = lastKills.size();
        if (cooldownMillis <= 0L) {
            lastKills.clear();
            return before;
        }
        Iterator<Map.Entry<String, Long>> iterator = lastKills.entrySet().iterator();
        while (iterator.hasNext()) {
            long elapsed = now - iterator.next().getValue();
            if (elapsed >= cooldownMillis) {
                iterator.remove();
            }
        }
        return before - lastKills.size();
    }

    private String key(UUID killer, UUID victim) {
        return killer + ":" + victim;
    }

    private void persist() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("format", FORMAT);
        for (Map.Entry<String, Long> entry : lastKills.entrySet()) {
            yaml.set("pairs." + entry.getKey(), entry.getValue());
        }
        try {
            YamlFiles.save(yaml, file);
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not save " + file + ". Pair cooldowns may reset on restart.", e);
        }
    }
}
