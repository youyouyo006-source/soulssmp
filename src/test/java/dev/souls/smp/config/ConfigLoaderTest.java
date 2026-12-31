package dev.souls.smp.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Reader;
import java.io.StringReader;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.souls.smp.TestConfigs;
import dev.souls.smp.config.Settings.AbilitiesSettings;
import dev.souls.smp.config.Settings.AbilityDefinition;
import dev.souls.smp.config.Settings.AbilityType;
import dev.souls.smp.config.Settings.EliminationMode;
import dev.souls.smp.config.Settings.ResourcePackSettings;
import dev.souls.smp.config.Settings.WeaponType;
import dev.souls.smp.config.Settings.WithdrawSettings;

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
        assertEquals(2, loaded.version());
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

    private static ConfigException configError(String yaml) {
        return assertThrows(ConfigException.class, () -> load(yaml));
    }

    @Test
    void bundledDefaultsIncludeAbilitiesWithdrawAndResourcePack() throws Exception {
        Settings settings = load("").settings();

        AbilitiesSettings abilities = settings.abilities();
        assertEquals("kaboom", abilities.defaultAbility());
        assertEquals(List.of("kaboom", "tidal-surge", "soul-slash", "arrow-volley", "whirlwind"), abilities.ids());
        assertEquals(2, abilities.rerollCost());
        assertEquals(15L, abilities.rerollCooldownSeconds());
        assertEquals(15_000L, abilities.rerollCooldownMillis());
        assertTrue(abilities.rerollAvoidSame());

        AbilityDefinition kaboom = abilities.ability("kaboom");
        assertEquals(AbilityType.KABOOM, kaboom.type());
        assertEquals(WeaponType.MACE, kaboom.weapon());
        assertEquals("kaboom", kaboom.icon());
        assertEquals("&dKaboom", kaboom.name());
        assertEquals(15_000L, kaboom.cooldownMillis());
        assertEquals(8.0, kaboom.damage(), 0.0001);
        assertEquals(5.0, kaboom.radius(), 0.0001);
        assertEquals(24.0, kaboom.range(), 0.0001);
        assertEquals(1.2, kaboom.knockback(), 0.0001);

        AbilityDefinition volley = abilities.ability("arrow-volley");
        assertEquals(AbilityType.ARROW_VOLLEY, volley.type());
        assertEquals(WeaponType.BOW, volley.weapon());
        assertEquals("bow", volley.icon());
        assertEquals(5, volley.count());
        assertEquals(4.0, volley.damage(), 0.0001);
        assertEquals(1.4, volley.power(), 0.0001);

        WithdrawSettings withdraw = settings.withdraw();
        assertEquals(1, withdraw.minimumRemaining());
        assertEquals(64, withdraw.maxAmount());
        assertTrue(withdraw.redeem());
        assertEquals("ECHO_SHARD", withdraw.item().material());
        assertEquals("souls:soul_shard", withdraw.item().itemModel());
        assertEquals("&d&l:shard: Soul Shard", withdraw.item().name());
        assertFalse(withdraw.item().lore().isEmpty());

        ResourcePackSettings pack = settings.resourcePack();
        assertTrue(pack.enabled());
        assertTrue(pack.publicUrl().isEmpty());
        assertEquals("0.0.0.0", pack.bindAddress());
        assertEquals(8123, pack.port());
        assertTrue(pack.publicHost().isEmpty());
        assertFalse(pack.force());
        assertTrue(pack.prompt().contains("SOULS"));
    }

    @Test
    void userAbilityEntriesReplaceTheListAndUseTypeDefaults() throws Exception {
        LoadedConfig loaded = load("""
                abilities:
                  default: zap
                  reroll:
                    cost: 0
                    cooldown-seconds: 5
                    avoid-same: false
                  entries:
                    zap:
                      type: KABOOM
                      name: "&eZap"
                      icon: kaboom
                      weapon: MACE
                      cooldown-seconds: 7
                      damage: 12.5
                    wave:
                      type: TIDAL_SURGE
                      name: "&bWave"
                      icon: trident
                      weapon: TRIDENT
                      cooldown-seconds: 3
                      power: 2.0
                """);
        AbilitiesSettings abilities = loaded.settings().abilities();

        assertEquals(List.of("zap", "wave"), abilities.ids());
        assertEquals("zap", abilities.defaultAbility());
        assertEquals(0, abilities.rerollCost());
        assertEquals(5L, abilities.rerollCooldownSeconds());
        assertFalse(abilities.rerollAvoidSame());
        assertNull(abilities.ability("kaboom"));

        AbilityDefinition zap = abilities.ability("zap");
        assertEquals(12.5, zap.damage(), 0.0001);
        assertEquals(5.0, zap.radius(), 0.0001);
        assertEquals(24.0, zap.range(), 0.0001);
        assertEquals(1.2, zap.knockback(), 0.0001);
        assertEquals(7L, zap.cooldownSeconds());
        assertEquals(0, zap.count());

        AbilityDefinition wave = abilities.ability("wave");
        assertEquals(AbilityType.TIDAL_SURGE, wave.type());
        assertEquals(2.0, wave.power(), 0.0001);
    }

    @Test
    void partialKnownAbilityEntryFallsBackToBundledValues() throws Exception {
        AbilitiesSettings abilities = load("""
                abilities:
                  entries:
                    kaboom:
                      damage: 11.5
                      cooldown-seconds: 20
                """).settings().abilities();

        assertEquals(List.of("kaboom"), abilities.ids());
        AbilityDefinition kaboom = abilities.ability("kaboom");
        assertEquals(11.5, kaboom.damage(), 0.0001);
        assertEquals(20L, kaboom.cooldownSeconds());
        assertEquals("&dKaboom", kaboom.name());
        assertEquals("kaboom", kaboom.icon());
        assertEquals(WeaponType.MACE, kaboom.weapon());
        assertEquals(5.0, kaboom.radius(), 0.0001);
        assertEquals(24.0, kaboom.range(), 0.0001);
    }

    @Test
    void invalidAbilityConfigsAreRejected() {
        assertTrue(configError("""
                abilities:
                  default: missing
                """).getMessage().contains("abilities.default"));

        assertTrue(configError("""
                abilities:
                  entries:
                    kaboom:
                      icon: skull
                """).getMessage().contains("icon"));

        assertTrue(configError("""
                abilities:
                  entries:
                    kaboom:
                      type: EXPLODE
                """).getMessage().contains("type"));

        assertTrue(configError("""
                abilities:
                  entries:
                    kaboom:
                      weapon: WAND
                """).getMessage().contains("weapon"));

        assertTrue(configError("""
                abilities:
                  entries:
                    kaboom:
                      cooldown-seconds: -1
                """).getMessage().contains("cooldown-seconds"));

        assertTrue(configError("""
                abilities:
                  entries:
                    kaboom:
                      damage: 500
                """).getMessage().contains("damage"));

        assertTrue(configError("""
                abilities:
                  entries:
                    Kaboom:
                      type: KABOOM
                      name: Kaboom
                      icon: kaboom
                      weapon: MACE
                      cooldown-seconds: 1
                """).getMessage().contains("lowercase"));

        assertTrue(configError("""
                abilities:
                  entries: {}
                """).getMessage().contains("at least one ability"));

        assertTrue(configError("""
                abilities:
                  entries: none
                """).getMessage().contains("section"));

        assertTrue(configError("""
                abilities:
                  entries:
                    zap:
                      type: KABOOM
                      name: Zap
                      icon: kaboom
                      weapon: MACE
                """).getMessage().contains("cooldown-seconds"));

        assertTrue(configError("""
                abilities:
                  entries:
                    wave:
                      type: TIDAL_SURGE
                      name: Wave
                      icon: trident
                      weapon: TRIDENT
                      cooldown-seconds: 3
                """).getMessage().contains("abilities.default"));
    }

    @Test
    void withdrawValuesOverrideDefaultsAndValidate() throws Exception {
        WithdrawSettings withdraw = load("""
                withdraw:
                  minimum-remaining: 2
                  max-amount: 32
                  redeem: false
                  item:
                    material: DIAMOND
                    name: "&bGem"
                    lore:
                      - "&7line"
                    item-model: ""
                """).settings().withdraw();

        assertEquals(2, withdraw.minimumRemaining());
        assertEquals(32, withdraw.maxAmount());
        assertFalse(withdraw.redeem());
        assertEquals("DIAMOND", withdraw.item().material());
        assertEquals("&bGem", withdraw.item().name());
        assertEquals(List.of("&7line"), withdraw.item().lore());
        assertEquals("", withdraw.item().itemModel());

        assertTrue(configError("withdraw:\n  minimum-remaining: 101\n").getMessage().contains("minimum-remaining"));
        assertTrue(configError("withdraw:\n  max-amount: 0\n").getMessage().contains("max-amount"));
        assertTrue(configError("withdraw:\n  max-amount: 2305\n").getMessage().contains("max-amount"));
        assertTrue(configError("withdraw:\n  item:\n    material: NOT_AN_ITEM\n").getMessage().contains("material"));
        assertTrue(configError("withdraw:\n  item:\n    material: AIR\n").getMessage().contains("material"));
        assertTrue(configError("withdraw:\n  item:\n    material: CAVE_AIR\n").getMessage().contains("material"));
        assertTrue(configError("withdraw:\n  item:\n    item-model: \"not a model\"\n").getMessage().contains("item-model"));
    }

    @Test
    void resourcePackValuesOverrideDefaultsAndValidate() throws Exception {
        ResourcePackSettings pack = load("""
                resource-pack:
                  enabled: false
                  public-url: "https://pack.example.com/souls.zip"
                  bind-address: "127.0.0.1"
                  port: 9000
                  public-host: "mc.example.com"
                  prompt: "&dPack"
                  force: true
                """).settings().resourcePack();

        assertFalse(pack.enabled());
        assertEquals("https://pack.example.com/souls.zip", pack.publicUrl());
        assertEquals("127.0.0.1", pack.bindAddress());
        assertEquals(9000, pack.port());
        assertEquals("mc.example.com", pack.publicHost());
        assertEquals("&dPack", pack.prompt());
        assertTrue(pack.force());

        assertTrue(configError("""
                resource-pack:
                  public-url: "ftp://example.com/pack.zip"
                """).getMessage().contains("public-url"));
        assertTrue(configError("""
                resource-pack:
                  public-url: "not a url"
                """).getMessage().contains("public-url"));
        assertTrue(configError("resource-pack:\n  port: 0\n").getMessage().contains("port"));
        assertTrue(configError("resource-pack:\n  port: 70000\n").getMessage().contains("port"));
        assertTrue(configError("resource-pack:\n  bind-address: \"\"\n").getMessage().contains("bind-address"));
        assertTrue(configError("resource-pack:\n  public-host: \"http://example.com\"\n").getMessage().contains("public-host"));
    }

    @Test
    void versionOneConfigStillLoadsWithNewDefaults() throws Exception {
        LoadedConfig loaded = load("""
                config-version: 1
                souls:
                  starting: 4
                """);

        assertEquals(1, loaded.version());
        assertEquals(4, loaded.settings().startingSouls());
        assertEquals("kaboom", loaded.settings().abilities().defaultAbility());
        assertTrue(loaded.settings().withdraw().redeem());
        assertTrue(loaded.settings().resourcePack().enabled());
    }
}
