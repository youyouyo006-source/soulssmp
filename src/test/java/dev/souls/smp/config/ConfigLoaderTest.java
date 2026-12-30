package dev.souls.smp.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Reader;
import java.io.StringReader;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.souls.smp.TestConfigs;
import dev.souls.smp.config.Settings.EliminationMode;

class ConfigLoaderTest {
    private static LoadedConfig load(String userYaml) throws ConfigException {
        try (Reader user = new StringReader(userYaml); Reader defaults = TestConfigs.defaults()) {
            return ConfigLoader.load(user, defaults);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void bundledDefaultsAreValid() throws Exception {
        LoadedConfig loaded = load("");
        Settings settings = loaded.settings();

        assertEquals(10, settings.startingSouls());
        assertEquals(0, settings.minimumSouls());
        assertEquals(100, settings.maximumSouls());
        assertEquals(1, settings.soulsPerKill());
        assertEquals(1, settings.reviveSouls());
        assertEquals(1800L, settings.pairCooldownSeconds());
        assertEquals(1800_000L, settings.pairCooldownMillis());
        assertEquals(1.0, settings.damageBonus(10), 0.0001);
        assertEquals(10.0, settings.damageBonus(500), 0.0001);
        assertEquals(0.0, settings.damageBonus(-5), 0.0001);
        assertEquals(EliminationMode.SPECTATOR, settings.elimination().mode());
        assertTrue(settings.scoreboard().enabled());
        assertEquals(5, settings.scoreboard().lines().size());
        assertTrue(settings.leaderboard().gui());
        assertTrue(settings.announcements().kill().enabled());
        assertEquals(3, settings.announcements().kill().frames().size());
        assertEquals(1, loaded.version());
    }

    @Test
    void userValuesOverrideDefaultsAndMissingKeysFallBack() throws Exception {
        LoadedConfig loaded = load("""
                souls:
                  starting: 7
                  minimum: 2
                  maximum: 20
                  per-kill: 3
                  revive: 2
                  pair-cooldown-seconds: 45
                strength:
                  damage-per-soul: 0.25
                  max-damage-bonus: 2.0
                elimination:
                  mode: ban
                """);
        Settings settings = loaded.settings();

        assertEquals(7, settings.startingSouls());
        assertEquals(2, settings.minimumSouls());
        assertEquals(20, settings.maximumSouls());
        assertEquals(3, settings.soulsPerKill());
        assertEquals(2, settings.reviveSouls());
        assertEquals(45, settings.pairCooldownSeconds());
        assertEquals(1.25, settings.damageBonus(5), 0.0001);
        assertEquals(2.0, settings.damageBonus(10), 0.0001);
        assertEquals(EliminationMode.BAN, settings.elimination().mode());
        // Untouched sections still come from the bundled defaults.
        assertEquals("SCULK_SOUL", settings.effects().gainParticle().type());
        assertTrue(loaded.messages().raw("no-permission").contains("permission"));
    }

    @Test
    void messagesMergePerKeyAndList() throws Exception {
        LoadedConfig loaded = load("""
                messages:
                  prefix: "&7[&5S&7]"
                  kill:
                    attacker: "&a%killer% took %amount%"
                  gui:
                    entry-lore:
                      - "&7line %souls%"
                """);
        Messages messages = loaded.messages();

        assertEquals("&7[&5S&7]", messages.raw("prefix"));
        assertEquals("&7[&5S&7] &aAlex took 2", messages.prefixed("kill.attacker", "killer", "Alex", "amount", 2));
        assertEquals(List.of("&7line 9"), messages.rawList("gui.entry-lore", "souls", 9));
        // A key not present in the user's kill section still falls back.
        assertTrue(messages.raw("kill.victim").contains("%killer%"));
    }

    @Test
    void missingMessageKeyIsReportedNotSilentlyBlank() throws Exception {
        Messages messages = load("").messages();
        assertTrue(messages.raw("does.not.exist").contains("does.not.exist"));
    }

    @Test
    void invalidYamlIsRejected() {
        assertThrows(ConfigException.class, () -> load("souls: [unclosed"));
    }

    @Test
    void maximumBelowMinimumIsRejected() {
        ConfigException error = assertThrows(ConfigException.class, () -> load("""
                souls:
                  minimum: 10
                  maximum: 5
                """));
        assertTrue(error.getMessage().contains("souls.maximum"));
    }

    @Test
    void startingOutsideLimitsIsRejected() {
        assertThrows(ConfigException.class, () -> load("""
                souls:
                  minimum: 5
                  maximum: 20
                  starting: 25
                """));
        assertThrows(ConfigException.class, () -> load("""
                souls:
                  minimum: 5
                  starting: 1
                """));
    }

    @Test
    void nonNumericIntegerIsRejected() {
        assertThrows(ConfigException.class, () -> load("""
                souls:
                  per-kill: lots
                """));
    }

    @Test
    void unknownEliminationModeIsRejected() {
        assertThrows(ConfigException.class, () -> load("""
                elimination:
                  mode: explode
                """));
    }

    @Test
    void invalidFallbackGameModeIsRejected() {
        assertThrows(ConfigException.class, () -> load("""
                elimination:
                  fallback-gamemode: SPECTATOR
                """));
    }

    @Test
    void tooManyScoreboardLinesAreRejected() {
        StringBuilder yaml = new StringBuilder("scoreboard:\n  lines:\n");
        for (int i = 0; i < 16; i++) {
            yaml.append("    - \"line ").append(i).append("\"\n");
        }
        ConfigException error = assertThrows(ConfigException.class, () -> load(yaml.toString()));
        assertTrue(error.getMessage().contains("15"));
    }

    @Test
    void longScoreboardLineIsRejected() {
        String tooLong = "x".repeat(65);
        ConfigException error = assertThrows(ConfigException.class, () -> load("""
                scoreboard:
                  lines:
                    - "%s"
                """.formatted(tooLong)));
        assertTrue(error.getMessage().contains("64"));
    }

    @Test
    void newerConfigVersionIsRejected() {
        ConfigException error = assertThrows(ConfigException.class, () -> load("config-version: 9\n"));
        assertTrue(error.getMessage().contains("config-version"));
    }

    @Test
    void enabledAnnouncementWithoutFramesIsRejected() {
        assertThrows(ConfigException.class, () -> load("""
                announcements:
                  revive:
                    enabled: true
                    frames: []
                """));
    }

    @Test
    void disabledAnnouncementMayHaveNoFrames() throws Exception {
        LoadedConfig loaded = load("""
                announcements:
                  revive:
                    enabled: false
                    frames: []
                """);
        assertFalse(loaded.settings().announcements().revive().enabled());
        assertTrue(loaded.settings().announcements().revive().frames().isEmpty());
    }
}
