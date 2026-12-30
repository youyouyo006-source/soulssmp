package dev.souls.smp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.souls.smp.TestConfigs;
import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings;
import dev.souls.smp.data.CooldownStore;
import dev.souls.smp.data.PlayerProfile;
import dev.souls.smp.data.PlayerStore;
import dev.souls.smp.service.SoulService.GiveResult;
import dev.souls.smp.service.SoulService.KillResult;
import dev.souls.smp.service.SoulService.KillStatus;
import dev.souls.smp.service.SoulService.ReviveResult;
import dev.souls.smp.service.SoulService.SetResult;

class SoulServiceTest {
    private static final Logger LOGGER = Logger.getLogger("souls-test");
    private static final UUID ALICE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID BOB = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CAROL = UUID.fromString("33333333-3333-3333-3333-333333333333");

    static {
        LOGGER.setLevel(Level.OFF);
    }

    @TempDir
    Path tempDir;

    private Path configFile;
    private Path playersFile;
    private Path cooldownsFile;
    private ConfigManager config;
    private PlayerStore players;
    private CooldownStore cooldowns;
    private SoulService service;

    @BeforeEach
    void setUp() throws Exception {
        configFile = tempDir.resolve("config.yml");
        playersFile = tempDir.resolve("data").resolve("players.yml");
        cooldownsFile = tempDir.resolve("data").resolve("anti-farm.yml");
        Files.writeString(configFile, "config-version: 1\n");

        config = new ConfigManager(configFile, TestConfigs::defaultsStream);
        config.load();
        players = new PlayerStore(playersFile, LOGGER);
        cooldowns = new CooldownStore(cooldownsFile, LOGGER);
        Settings settings = config.settings();
        players.load(settings.startingSouls(), settings.minimumSouls(), settings.maximumSouls());
        cooldowns.load();
        service = new SoulService(players, cooldowns, config, LOGGER);
    }

    private void useConfig(String yaml) throws Exception {
        Files.writeString(configFile, yaml);
        config.load();
        service.normalizeAfterReload();
    }

    private PlayerStore reloadPlayers() throws Exception {
        Settings settings = config.settings();
        PlayerStore reloaded = new PlayerStore(playersFile, LOGGER);
        reloaded.load(settings.startingSouls(), settings.minimumSouls(), settings.maximumSouls());
        return reloaded;
    }

    private CooldownStore reloadCooldowns() throws Exception {
        CooldownStore reloaded = new CooldownStore(cooldownsFile, LOGGER);
        reloaded.load();
        return reloaded;
    }

    private static void assertKill(KillResult result, KillStatus status, int transferred, int killerSouls, int victimSouls) {
        assertEquals(status, result.status());
        assertEquals(transferred, result.transferred());
        assertEquals(killerSouls, result.killerSouls());
        assertEquals(victimSouls, result.victimSouls());
    }

    @Test
    void newProfileStartsWithConfiguredSoulsAndDamageBonus() {
        PlayerProfile alice = service.ensureProfile(ALICE, "Alice");

        assertEquals(10, alice.getSouls());
        assertFalse(alice.isEliminated());
        assertEquals(1.0, service.damageBonus(ALICE), 0.0001);
        assertEquals(0.0, service.damageBonus(BOB), 0.0001);
        assertEquals(1, service.rankOf(ALICE));
        assertEquals(1, service.playerCount());
        assertEquals(10, players.findByName("alice").orElseThrow().getSouls());
    }

    @Test
    void ensureProfileUpdatesStoredName() {
        service.ensureProfile(ALICE, "Alice");
        service.ensureProfile(ALICE, "Alicia");

        assertTrue(service.profileByName("alice").isEmpty());
        assertEquals(ALICE, service.profileByName("ALICIA").orElseThrow().getUuid());
        assertEquals("Alicia", service.profile(ALICE).orElseThrow().getName());
        assertEquals(1, service.playerCount());
    }

    @Test
    void killTransfersSoulsSavesBothProfilesAndRecordsCooldown() throws Exception {
        service.ensureProfile(ALICE, "Alice");
        service.ensureProfile(BOB, "Bob");

        KillResult result = service.handleKill(ALICE, "Alice", BOB, "Bob", 1_000_000L);

        assertKill(result, KillStatus.TRANSFERRED, 1, 11, 9);
        assertFalse(result.eliminatedNow());
        assertEquals(0L, result.cooldownRemainingMillis());
        assertEquals(1, service.rankOf(ALICE));
        assertEquals(2, service.rankOf(BOB));

        PlayerStore reloaded = reloadPlayers();
        assertEquals(11, reloaded.find(ALICE).orElseThrow().getSouls());
        assertEquals(9, reloaded.find(BOB).orElseThrow().getSouls());
        assertEquals(1_800_000L, cooldowns.remainingMillis(
                ALICE, BOB, config.settings().pairCooldownMillis(), 1_000_000L));
        assertEquals(1_800_000L, reloadCooldowns().remainingMillis(ALICE, BOB, 1_800_000L, 1_000_000L));
    }

    @Test
    void transferIsClampedByBothMaximumAndRemainingVictimSouls() throws Exception {
        useConfig("""
                souls:
                  starting: 10
                  minimum: 0
                  maximum: 12
                  per-kill: 5
                  pair-cooldown-seconds: 0
                """);
        service.ensureProfile(ALICE, "Alice");
        service.ensureProfile(BOB, "Bob");
        service.set(BOB, 8);

        KillResult result = service.handleKill(ALICE, "Alice", BOB, "Bob", 1_000_000L);

        assertKill(result, KillStatus.TRANSFERRED, 2, 12, 6);
        assertEquals(0L, cooldowns.remainingMillis(ALICE, BOB, 0L, 1_000_000L));
        assertKill(service.handleKill(ALICE, "Alice", BOB, "Bob", 1_000_001L),
                KillStatus.KILLER_AT_MAXIMUM, 0, 12, 6);

        service.set(ALICE, 5);
        service.set(BOB, 0);
        assertKill(service.handleKill(ALICE, "Alice", BOB, "Bob", 1_000_002L),
                KillStatus.VICTIM_AT_MINIMUM, 0, 5, 0);
    }

    @Test
    void killingTheLastSoulsEliminatesVictimOnce() throws Exception {
        useConfig("""
                souls:
                  starting: 2
                  minimum: 0
                  maximum: 100
                  per-kill: 5
                  pair-cooldown-seconds: 0
                """);
        service.ensureProfile(ALICE, "Alice");
        service.ensureProfile(BOB, "Bob");

        KillResult result = service.handleKill(ALICE, "Alice", BOB, "Bob", 2_000_000L);

        assertKill(result, KillStatus.TRANSFERRED, 2, 4, 0);
        assertTrue(result.eliminatedNow());
        PlayerProfile bob = service.profile(BOB).orElseThrow();
        assertEquals(0, bob.getSouls());
        assertTrue(bob.isEliminated());

        PlayerStore reloaded = reloadPlayers();
        assertTrue(reloaded.find(BOB).orElseThrow().isEliminated());

        KillResult after = service.handleKill(ALICE, "Alice", BOB, "Bob", 2_000_001L);
        assertKill(after, KillStatus.VICTIM_AT_MINIMUM, 0, 4, 0);
        assertFalse(after.eliminatedNow());
        assertEquals(0, service.profile(BOB).orElseThrow().getSouls());
    }

    @Test
    void pairCooldownBlocksRepeatedKillsUntilItExpires() throws Exception {
        useConfig("""
                souls:
                  pair-cooldown-seconds: 60
                """);
        service.ensureProfile(ALICE, "Alice");
        service.ensureProfile(BOB, "Bob");
        long start = 5_000_000L;

        assertKill(service.handleKill(ALICE, "Alice", BOB, "Bob", start),
                KillStatus.TRANSFERRED, 1, 11, 9);

        KillResult blocked = service.handleKill(ALICE, "Alice", BOB, "Bob", start + 1_000L);
        assertKill(blocked, KillStatus.COOLDOWN, 0, 11, 9);
        assertEquals(59_000L, blocked.cooldownRemainingMillis());
        assertEquals(9, reloadPlayers().find(BOB).orElseThrow().getSouls());

        KillResult almost = service.handleKill(ALICE, "Alice", BOB, "Bob", start + 59_999L);
        assertKill(almost, KillStatus.COOLDOWN, 0, 11, 9);
        assertEquals(1L, almost.cooldownRemainingMillis());

        assertKill(service.handleKill(ALICE, "Alice", BOB, "Bob", start + 60_000L),
                KillStatus.TRANSFERRED, 1, 12, 8);
        assertEquals(59_000L, service.handleKill(ALICE, "Alice", BOB, "Bob", start + 61_000L)
                .cooldownRemainingMillis());
    }

    @Test
    void failedKillsDoNotStartACooldown() throws Exception {
        useConfig("""
                souls:
                  starting: 10
                  minimum: 0
                  maximum: 10
                  pair-cooldown-seconds: 60
                """);
        service.ensureProfile(ALICE, "Alice");
        service.ensureProfile(BOB, "Bob");
        long now = 7_000_000L;

        assertKill(service.handleKill(ALICE, "Alice", BOB, "Bob", now),
                KillStatus.KILLER_AT_MAXIMUM, 0, 10, 10);
        assertEquals(0L, cooldowns.remainingMillis(ALICE, BOB, 60_000L, now));

        service.set(ALICE, 9);
        assertKill(service.handleKill(ALICE, "Alice", BOB, "Bob", now + 1_000L),
                KillStatus.TRANSFERRED, 1, 10, 9);

        service.set(ALICE, 9);
        KillResult blocked = service.handleKill(ALICE, "Alice", BOB, "Bob", now + 2_000L);
        assertKill(blocked, KillStatus.COOLDOWN, 0, 9, 9);
        assertEquals(59_000L, blocked.cooldownRemainingMillis());
    }

    @Test
    void minimumVictimKillDoesNotStartACooldown() throws Exception {
        useConfig("""
                souls:
                  starting: 1
                  minimum: 0
                  maximum: 10
                  per-kill: 1
                  pair-cooldown-seconds: 60
                """);
        service.ensureProfile(ALICE, "Alice");
        PlayerProfile bob = service.ensureProfile(BOB, "Bob");
        // Simulate a profile that sits at the floor without being eliminated.
        bob.setSouls(0);
        bob.setEliminated(false);
        players.saveChanges();
        long now = 8_000_000L;

        assertKill(service.handleKill(ALICE, "Alice", BOB, "Bob", now),
                KillStatus.VICTIM_AT_MINIMUM, 0, 1, 0);
        assertEquals(0L, cooldowns.remainingMillis(ALICE, BOB, 60_000L, now));

        service.give(BOB, 1);
        KillResult result = service.handleKill(ALICE, "Alice", BOB, "Bob", now + 1_000L);
        assertKill(result, KillStatus.TRANSFERRED, 1, 2, 0);
        assertTrue(result.eliminatedNow());
    }

    @Test
    void selfKillsAreIgnored() {
        service.ensureProfile(ALICE, "Alice");
        KillResult result = service.handleKill(ALICE, "Alice", ALICE, "Alice", 1_000_000L);

        assertKill(result, KillStatus.IGNORED, 0, 10, 10);
        assertFalse(result.eliminatedNow());
        assertEquals(0L, result.cooldownRemainingMillis());
    }

    @Test
    void adminGiveCapsAtMaximumAndNeverRevives() throws Exception {
        service.ensureProfile(ALICE, "Alice");
        service.ensureProfile(BOB, "Bob");

        GiveResult capped = service.give(ALICE, 95);
        assertEquals(95, capped.requested());
        assertEquals(90, capped.added());
        assertEquals(10, capped.soulsBefore());
        assertEquals(100, capped.soulsAfter());

        GiveResult none = service.give(ALICE, 1);
        assertEquals(0, none.added());
        assertEquals(100, none.soulsAfter());

        assertThrows(IllegalArgumentException.class, () -> service.give(ALICE, 0));
        assertThrows(IllegalArgumentException.class, () -> service.give(ALICE, -3));

        service.set(BOB, 0);
        assertTrue(service.profile(BOB).orElseThrow().isEliminated());
        GiveResult toEliminated = service.give(BOB, 5);
        assertEquals(5, toEliminated.added());
        assertEquals(5, toEliminated.soulsAfter());
        assertTrue(service.profile(BOB).orElseThrow().isEliminated());
    }

    @Test
    void adminSetMarksZeroAsEliminatedAndPositiveDoesNotUndoIt() throws Exception {
        service.ensureProfile(ALICE, "Alice");

        SetResult first = service.set(ALICE, 0);
        assertEquals(10, first.soulsBefore());
        assertEquals(0, first.soulsAfter());
        assertTrue(first.becameEliminated());
        assertTrue(first.stillEliminated());

        assertThrows(IllegalArgumentException.class, () -> service.set(ALICE, -1));
        assertThrows(IllegalArgumentException.class, () -> service.set(ALICE, 101));

        SetResult positive = service.set(ALICE, 8);
        assertFalse(positive.becameEliminated());
        assertTrue(positive.stillEliminated());
        assertEquals(8, positive.soulsAfter());
        assertTrue(reloadPlayers().find(ALICE).orElseThrow().isEliminated());

        SetResult still = service.set(ALICE, 0);
        assertFalse(still.becameEliminated());
        assertTrue(still.stillEliminated());
        SetResult again = service.set(ALICE, 0);
        assertFalse(again.becameEliminated());
        assertTrue(again.stillEliminated());
    }

    @Test
    void reviveRestoresConfiguredSoulsAndClearsElimination() throws Exception {
        service.ensureProfile(ALICE, "Alice");
        service.set(ALICE, 0);

        ReviveResult result = service.revive(ALICE);
        assertTrue(result.success());
        PlayerProfile alice = service.profile(ALICE).orElseThrow();
        assertFalse(alice.isEliminated());
        assertEquals(1, alice.getSouls());

        PlayerProfile reloaded = reloadPlayers().find(ALICE).orElseThrow();
        assertFalse(reloaded.isEliminated());
        assertEquals(1, reloaded.getSouls());

        ReviveResult second = service.revive(ALICE);
        assertFalse(second.success());
        assertEquals(1, service.profile(ALICE).orElseThrow().getSouls());
    }

    @Test
    void eliminationGameModeIsRememberedUntilCleared() throws Exception {
        service.ensureProfile(ALICE, "Alice");

        service.rememberEliminationGameMode(ALICE, "ADVENTURE", "SURVIVAL");
        PlayerProfile profile = service.profile(ALICE).orElseThrow();
        assertEquals("ADVENTURE", profile.getPreviousGameMode());
        assertTrue(profile.isPendingGameModeRestore());

        // A second call while already a spectator must not overwrite the saved mode.
        service.rememberEliminationGameMode(ALICE, "SPECTATOR", "SURVIVAL");
        assertEquals("ADVENTURE", profile.getPreviousGameMode());
        assertTrue(profile.isPendingGameModeRestore());

        // Rejoining puts the player in the server's default mode for a moment.
        // That must not replace the mode saved before elimination either.
        service.rememberEliminationGameMode(ALICE, "SURVIVAL", "SURVIVAL");
        assertEquals("ADVENTURE", profile.getPreviousGameMode());
        assertTrue(profile.isPendingGameModeRestore());

        PlayerStore reloaded = reloadPlayers();
        assertEquals("ADVENTURE", reloaded.find(ALICE).orElseThrow().getPreviousGameMode());
        assertTrue(reloaded.find(ALICE).orElseThrow().isPendingGameModeRestore());

        service.clearPendingGameModeRestore(ALICE);
        assertNull(profile.getPreviousGameMode());
        assertFalse(profile.isPendingGameModeRestore());
        reloaded = reloadPlayers();
        assertNull(reloaded.find(ALICE).orElseThrow().getPreviousGameMode());
        assertFalse(reloaded.find(ALICE).orElseThrow().isPendingGameModeRestore());

        // Once cleared, a fresh elimination records the current mode again.
        service.rememberEliminationGameMode(ALICE, "SURVIVAL", "SURVIVAL");
        assertEquals("SURVIVAL", profile.getPreviousGameMode());
        assertTrue(profile.isPendingGameModeRestore());
    }

    @Test
    void reloadClampsStoredSoulsAndPrunesExpiredPairCooldowns() throws Exception {
        service.ensureProfile(ALICE, "Alice");
        service.ensureProfile(BOB, "Bob");
        service.ensureProfile(CAROL, "Carol");
        service.set(ALICE, 80);
        service.set(BOB, 0);
        service.set(CAROL, 3);
        long oldKill = System.currentTimeMillis() - 20_000L;
        cooldowns.record(ALICE, CAROL, 1_800_000L, oldKill);

        useConfig("""
                souls:
                  starting: 10
                  minimum: 5
                  maximum: 50
                  revive: 5
                  pair-cooldown-seconds: 10
                """);

        assertEquals(50, service.getSouls(ALICE));
        assertEquals(5, service.getSouls(BOB));
        assertEquals(5, service.getSouls(CAROL));
        assertTrue(service.profile(BOB).orElseThrow().isEliminated());
        assertFalse(service.profile(CAROL).orElseThrow().isEliminated());
        assertEquals(0L, cooldowns.remainingMillis(ALICE, CAROL, 10_000L, System.currentTimeMillis()));

        PlayerStore reloadedPlayers = reloadPlayers();
        assertEquals(50, reloadedPlayers.find(ALICE).orElseThrow().getSouls());
        assertEquals(5, reloadedPlayers.find(BOB).orElseThrow().getSouls());
        assertEquals(5, reloadedPlayers.find(CAROL).orElseThrow().getSouls());
        assertTrue(reloadedPlayers.find(BOB).orElseThrow().isEliminated());
        assertEquals(0L, reloadCooldowns().remainingMillis(ALICE, CAROL, 10_000L, System.currentTimeMillis()));
    }

    @Test
    void reloadKeepsUnexpiredPairCooldownsWhenDurationStillCoversThem() throws Exception {
        service.ensureProfile(ALICE, "Alice");
        service.ensureProfile(BOB, "Bob");
        long now = System.currentTimeMillis();
        cooldowns.record(ALICE, BOB, 60_000L, now - 5_000L);

        useConfig("""
                souls:
                  pair-cooldown-seconds: 30
                """);

        long remaining = cooldowns.remainingMillis(ALICE, BOB, 30_000L, now);
        assertEquals(25_000L, remaining);
        assertEquals(25_000L, reloadCooldowns().remainingMillis(ALICE, BOB, 30_000L, now));
    }
}
