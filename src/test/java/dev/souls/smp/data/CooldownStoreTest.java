package dev.souls.smp.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CooldownStoreTest {
    private static final Logger LOGGER = Logger.getLogger("souls-test");
    private static final UUID ALICE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID BOB = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CAROL = UUID.fromString("33333333-3333-3333-3333-333333333333");

    static {
        LOGGER.setLevel(Level.OFF);
    }

    @TempDir
    Path tempDir;

    @Test
    void remainingTimeCountsDownAndExpires() throws Exception {
        CooldownStore store = new CooldownStore(tempDir.resolve("anti-farm.yml"), LOGGER);
        store.load();
        long now = 1_000_000L;

        assertEquals(0L, store.remainingMillis(ALICE, BOB, 5000L, now));
        store.record(ALICE, BOB, 5000L, now);

        assertEquals(5000L, store.remainingMillis(ALICE, BOB, 5000L, now));
        assertEquals(2000L, store.remainingMillis(ALICE, BOB, 5000L, now + 3000L));
        assertEquals(1L, store.remainingMillis(ALICE, BOB, 5000L, now + 4999L));
        assertEquals(0L, store.remainingMillis(ALICE, BOB, 5000L, now + 5000L));
        assertEquals(0L, store.remainingMillis(ALICE, CAROL, 5000L, now));
        assertEquals(0L, store.remainingMillis(BOB, ALICE, 5000L, now));
    }

    @Test
    void pairsArePersistedAcrossReload() throws Exception {
        Path file = tempDir.resolve("anti-farm.yml");
        CooldownStore store = new CooldownStore(file, LOGGER);
        store.load();
        store.record(ALICE, BOB, 5000L, 1_000_000L);

        CooldownStore reloaded = new CooldownStore(file, LOGGER);
        reloaded.load();
        assertEquals(4000L, reloaded.remainingMillis(ALICE, BOB, 5000L, 1_001_000L));
    }

    @Test
    void disablingCooldownIgnoresAndClearsStoredPairs() throws Exception {
        Path file = tempDir.resolve("anti-farm.yml");
        CooldownStore store = new CooldownStore(file, LOGGER);
        store.load();

        store.record(ALICE, BOB, 0L, 1_000_000L);
        assertFalse(Files.exists(file));
        assertEquals(0L, store.remainingMillis(ALICE, BOB, 0L, 1_000_000L));

        store.record(ALICE, BOB, 5000L, 1_000_000L);
        assertEquals(5000L, store.remainingMillis(ALICE, BOB, 5000L, 1_000_000L));
        store.record(CAROL, BOB, 0L, 1_000_000L);
        // Zero-length cooldowns never count as active, even if a pair is stored.
        assertEquals(0L, store.remainingMillis(CAROL, BOB, 0L, 1_000_000L));

        store.pruneAndSave(0L, 1_000_000L);
        CooldownStore reloaded = new CooldownStore(file, LOGGER);
        reloaded.load();
        assertEquals(0L, reloaded.remainingMillis(ALICE, BOB, 5000L, 1_000_000L));
    }

    @Test
    void pruneRemovesOnlyExpiredPairsAndSaves() throws Exception {
        Path file = tempDir.resolve("anti-farm.yml");
        CooldownStore store = new CooldownStore(file, LOGGER);
        store.load();
        store.record(ALICE, BOB, 5000L, 1_000_000L);
        store.record(CAROL, BOB, 5000L, 1_004_000L);

        store.pruneAndSave(5000L, 1_005_000L);
        assertEquals(0L, store.remainingMillis(ALICE, BOB, 5000L, 1_005_000L));
        assertEquals(4000L, store.remainingMillis(CAROL, BOB, 5000L, 1_005_000L));

        CooldownStore reloaded = new CooldownStore(file, LOGGER);
        reloaded.load();
        assertEquals(0L, reloaded.remainingMillis(ALICE, BOB, 5000L, 1_005_000L));
        assertEquals(4000L, reloaded.remainingMillis(CAROL, BOB, 5000L, 1_005_000L));
    }

    @Test
    void clockMovingBackwardsDoesNotDeleteOrShortenCooldowns() throws Exception {
        Path file = tempDir.resolve("anti-farm.yml");
        CooldownStore store = new CooldownStore(file, LOGGER);
        store.load();
        store.record(ALICE, BOB, 5000L, 2_000_000L);

        store.pruneAndSave(5000L, 1_000_000L);
        assertEquals(5000L, store.remainingMillis(ALICE, BOB, 5000L, 1_000_000L));

        CooldownStore reloaded = new CooldownStore(file, LOGGER);
        reloaded.load();
        assertEquals(5000L, reloaded.remainingMillis(ALICE, BOB, 5000L, 1_000_000L));
    }
}
