package dev.souls.smp.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlayerStoreTest {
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
    void newProfileStartsAtConfiguredAmountAndIsSaved() throws Exception {
        Path file = tempDir.resolve("data").resolve("players.yml");
        PlayerStore store = new PlayerStore(file, LOGGER);
        store.load(10, 0, 100);

        PlayerProfile alice = store.getOrCreate(ALICE, "Alice", 10);
        assertEquals(10, alice.getSouls());
        assertFalse(alice.isEliminated());
        assertTrue(Files.exists(file));

        alice.setSouls(14);
        store.saveChanges();

        PlayerStore reloaded = new PlayerStore(file, LOGGER);
        reloaded.load(10, 0, 100);
        PlayerProfile loaded = reloaded.find(ALICE).orElseThrow();
        assertEquals("Alice", loaded.getName());
        assertEquals(14, loaded.getSouls());
        assertFalse(loaded.isEliminated());
    }

    @Test
    void leaderboardSortsBySoulsThenNameAndRanksAreStable() throws Exception {
        PlayerStore store = new PlayerStore(tempDir.resolve("players.yml"), LOGGER);
        store.load(10, 0, 100);
        store.getOrCreate(ALICE, "Charlie", 10);
        store.getOrCreate(BOB, "alpha", 20);
        store.getOrCreate(CAROL, "Bravo", 10);

        List<PlayerProfile> top = store.leaderboard();
        assertEquals(List.of("alpha", "Bravo", "Charlie"), top.stream().map(PlayerProfile::getName).toList());
        assertEquals(1, store.rankOf(BOB));
        assertEquals(2, store.rankOf(CAROL));
        assertEquals(3, store.rankOf(ALICE));
        assertEquals(List.of("alpha", "Bravo", "Charlie"), store.profileNames());
        assertEquals(3, store.size());
    }

    @Test
    void eliminationFieldsRoundTripThroughTheFile() throws Exception {
        Path file = tempDir.resolve("players.yml");
        PlayerStore store = new PlayerStore(file, LOGGER);
        store.load(10, 0, 100);
        PlayerProfile alice = store.getOrCreate(ALICE, "Alice", 10);
        alice.setSouls(0);
        alice.setEliminated(true);
        alice.setPreviousGameMode("ADVENTURE");
        alice.setPendingGameModeRestore(true);
        store.saveChanges();

        PlayerStore reloaded = new PlayerStore(file, LOGGER);
        reloaded.load(10, 0, 100);
        PlayerProfile loaded = reloaded.find(ALICE).orElseThrow();
        assertEquals(0, loaded.getSouls());
        assertTrue(loaded.isEliminated());
        assertEquals("ADVENTURE", loaded.getPreviousGameMode());
        assertTrue(loaded.isPendingGameModeRestore());
    }

    @Test
    void nameChangesUpdateTheLookupIndex() throws Exception {
        PlayerStore store = new PlayerStore(tempDir.resolve("players.yml"), LOGGER);
        store.load(10, 0, 100);
        store.getOrCreate(ALICE, "Alice", 10);
        store.getOrCreate(ALICE, "Alicia", 10);

        assertTrue(store.findByName("alice").isEmpty());
        assertEquals(ALICE, store.findByName("ALICIA").orElseThrow().getUuid());
        assertEquals("Alicia", store.find(ALICE).orElseThrow().getName());
    }

    @Test
    void loadClampsSoulsAndKeepsEliminationFlags() throws Exception {
        Path file = tempDir.resolve("players.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("format", 1);
        yaml.set("players." + ALICE + ".name", "High");
        yaml.set("players." + ALICE + ".souls", 12);
        yaml.set("players." + BOB + ".name", "Zero");
        yaml.set("players." + BOB + ".souls", 0);
        yaml.set("players." + CAROL + ".name", "Flagged");
        yaml.set("players." + CAROL + ".souls", 3);
        yaml.set("players." + CAROL + ".eliminated", true);
        file.toFile().getParentFile().mkdirs();
        yaml.save(file.toFile());

        PlayerStore store = new PlayerStore(file, LOGGER);
        store.load(10, 0, 5);

        assertEquals(5, store.find(ALICE).orElseThrow().getSouls());
        assertFalse(store.find(ALICE).orElseThrow().isEliminated());
        assertEquals(0, store.find(BOB).orElseThrow().getSouls());
        assertTrue(store.find(BOB).orElseThrow().isEliminated());
        assertEquals(3, store.find(CAROL).orElseThrow().getSouls());
        assertTrue(store.find(CAROL).orElseThrow().isEliminated());
    }

    @Test
    void zeroSoulsStaysEliminatedWhenMinimumIsRaised() throws Exception {
        Path file = tempDir.resolve("players.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("format", 1);
        yaml.set("players." + ALICE + ".name", "Alice");
        yaml.set("players." + ALICE + ".souls", 0);
        yaml.set("players." + BOB + ".name", "Bob");
        yaml.set("players." + BOB + ".souls", 4);
        file.toFile().getParentFile().mkdirs();
        yaml.save(file.toFile());

        PlayerStore store = new PlayerStore(file, LOGGER);
        store.load(10, 5, 100);

        PlayerProfile alice = store.find(ALICE).orElseThrow();
        assertEquals(5, alice.getSouls());
        assertTrue(alice.isEliminated());
        PlayerProfile bob = store.find(BOB).orElseThrow();
        assertEquals(5, bob.getSouls());
        assertFalse(bob.isEliminated());
    }

    @Test
    void fractionalSoulsValueFailsLoudly() throws Exception {
        Path file = tempDir.resolve("players.yml");
        Files.writeString(file, "format: 1\nplayers:\n  " + ALICE + ":\n    name: Alice\n    souls: 1.5\n");
        PlayerStore store = new PlayerStore(file, LOGGER);
        assertThrows(IOException.class, () -> store.load(10, 0, 100));
    }

    @Test
    void invalidUuidInFileFailsLoudly() throws Exception {
        Path file = tempDir.resolve("players.yml");
        Files.writeString(file, "format: 1\nplayers:\n  not-a-uuid:\n    name: X\n    souls: 1\n");
        PlayerStore store = new PlayerStore(file, LOGGER);
        IOException error = assertThrows(IOException.class, () -> store.load(10, 0, 100));
        assertTrue(error.getMessage().contains("not-a-uuid"));
    }

    @Test
    void nonNumericSoulsFailsLoudly() throws Exception {
        Path file = tempDir.resolve("players.yml");
        Files.writeString(file, "format: 1\nplayers:\n  " + ALICE + ":\n    name: Alice\n    souls: many\n");
        PlayerStore store = new PlayerStore(file, LOGGER);
        assertThrows(IOException.class, () -> store.load(10, 0, 100));
    }
}
