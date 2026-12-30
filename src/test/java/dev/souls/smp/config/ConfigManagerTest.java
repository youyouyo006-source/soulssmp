package dev.souls.smp.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.souls.smp.TestConfigs;

class ConfigManagerTest {
    @TempDir
    Path tempDir;

    @Test
    void failedReloadKeepsThePreviousSettingsAndMessages() throws Exception {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, """
                souls:
                  starting: 12
                  maximum: 40
                messages:
                  no-permission: "&cnope"
                """);
        ConfigManager manager = new ConfigManager(file, TestConfigs::defaultsStream);
        manager.load();
        Settings before = manager.settings();
        Messages messagesBefore = manager.messages();
        assertEquals(12, before.startingSouls());
        assertEquals("&cnope", messagesBefore.raw("no-permission"));

        Files.writeString(file, """
                souls:
                  minimum: 30
                  maximum: 10
                messages:
                  no-permission: "&cchanged"
                """);
        assertThrows(ConfigException.class, manager::load);
        assertSame(before, manager.settings());
        assertSame(messagesBefore, manager.messages());
        assertEquals(12, manager.settings().startingSouls());
        assertEquals("&cnope", manager.messages().raw("no-permission"));
    }

    @Test
    void malformedYamlKeepsThePreviousSettings() throws Exception {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, "souls:\n  starting: 15\n");
        ConfigManager manager = new ConfigManager(file, TestConfigs::defaultsStream);
        manager.load();
        Settings before = manager.settings();

        Files.writeString(file, "souls: [not closed");
        assertThrows(ConfigException.class, manager::load);
        assertSame(before, manager.settings());
        assertEquals(15, manager.settings().startingSouls());
    }

    @Test
    void successfulReloadReplacesSettings() throws Exception {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, "souls:\n  starting: 15\n");
        ConfigManager manager = new ConfigManager(file, TestConfigs::defaultsStream);
        manager.load();

        Files.writeString(file, "souls:\n  starting: 25\n  maximum: 50\n");
        manager.load();
        assertEquals(25, manager.settings().startingSouls());
        assertEquals(50, manager.settings().maximumSouls());
    }

    @Test
    void missingFileIsReportedAsConfigError() {
        Path file = tempDir.resolve("missing.yml");
        ConfigManager manager = new ConfigManager(file, TestConfigs::defaultsStream);
        ConfigException error = assertThrows(ConfigException.class, manager::load);
        assertTrue(error.getMessage().contains("missing.yml"));
    }
}
