package dev.souls.smp.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.bukkit.Material;

/**
 * Holds the active configuration. A failed reload leaves the previous
 * Settings and Messages in place.
 */
public final class ConfigManager {
    private final Path file;
    private final Supplier<InputStream> defaults;
    private final Predicate<Material> itemValidator;
    private volatile Settings settings;
    private volatile Messages messages;
    private volatile int version;

    public ConfigManager(Path file, Supplier<InputStream> defaults) {
        this(file, defaults, null);
    }

    public ConfigManager(Path file, Supplier<InputStream> defaults, Predicate<Material> itemValidator) {
        this.file = file;
        this.defaults = defaults;
        this.itemValidator = itemValidator;
    }

    public synchronized void load() throws ConfigException {
        try (Reader userReader = Files.newBufferedReader(file, StandardCharsets.UTF_8);
             InputStream stream = Objects.requireNonNull(defaults.get(), "bundled config.yml is missing");
             Reader defaultReader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            LoadedConfig loaded = itemValidator == null
                    ? ConfigLoader.load(userReader, defaultReader)
                    : ConfigLoader.load(userReader, defaultReader, itemValidator);
            this.settings = loaded.settings();
            this.messages = loaded.messages();
            this.version = loaded.version();
        } catch (IOException e) {
            throw new ConfigException("Could not read " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }

    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    public int version() {
        return version;
    }
}
