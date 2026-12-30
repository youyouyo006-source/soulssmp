package dev.souls.smp.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings;
import dev.souls.smp.data.CooldownStore;
import dev.souls.smp.data.PlayerProfile;
import dev.souls.smp.data.PlayerStore;

/**
 * All Soul reads and writes go through here. Mutating methods are synchronized
 * and save once per transaction, which keeps the two halves of a kill transfer
 * together and makes cooldown checks and updates atomic.
 */
public final class SoulService {
    private final PlayerStore players;
    private final CooldownStore cooldowns;
    private final ConfigManager config;
    private final Logger logger;

    public SoulService(PlayerStore players, CooldownStore cooldowns, ConfigManager config, Logger logger) {
        this.players = players;
        this.cooldowns = cooldowns;
        this.config = config;
        this.logger = logger;
    }

    public enum KillStatus {
        TRANSFERRED,
        COOLDOWN,
        VICTIM_AT_MINIMUM,
        KILLER_AT_MAXIMUM,
        IGNORED
    }

    public record KillResult(
            KillStatus status,
            int transferred,
            int killerSouls,
            int victimSouls,
            boolean eliminatedNow,
            long cooldownRemainingMillis
    ) {
    }

    public record GiveResult(UUID target, int requested, int added, int soulsBefore, int soulsAfter) {
    }

    public record SetResult(UUID target, int soulsBefore, int soulsAfter, boolean becameEliminated, boolean stillEliminated) {
    }

    public record ReviveResult(boolean success, PlayerProfile profile) {
    }

    public Settings settings() {
        return config.settings();
    }

    public synchronized PlayerProfile ensureProfile(UUID uuid, String name) {
        return players.getOrCreate(uuid, name, config.settings().startingSouls());
    }

    public synchronized Optional<PlayerProfile> profile(UUID uuid) {
        return players.find(uuid);
    }

    public synchronized Optional<PlayerProfile> profileByName(String name) {
        return players.findByName(name);
    }

    public synchronized List<PlayerProfile> leaderboard() {
        return players.leaderboard();
    }

    public synchronized int rankOf(UUID uuid) {
        return players.rankOf(uuid);
    }

    public synchronized int getSouls(UUID uuid) {
        return players.find(uuid).map(PlayerProfile::getSouls).orElse(0);
    }

    public synchronized int playerCount() {
        return players.size();
    }

    public synchronized List<String> profileNames() {
        return players.profileNames();
    }

    public synchronized double damageBonus(UUID uuid) {
        return config.settings().damageBonus(getSouls(uuid));
    }

    public synchronized KillResult handleKill(
            UUID killerId,
            String killerName,
            UUID victimId,
            String victimName,
            long now
    ) {
        if (killerId.equals(victimId)) {
            return new KillResult(KillStatus.IGNORED, 0, getSouls(killerId), getSouls(victimId), false, 0L);
        }

        Settings settings = config.settings();
        PlayerProfile killer = players.getOrCreate(killerId, killerName, settings.startingSouls());
        PlayerProfile victim = players.getOrCreate(victimId, victimName, settings.startingSouls());

        int killerBefore = killer.getSouls();
        int victimBefore = victim.getSouls();

        long remaining = cooldowns.remainingMillis(killerId, victimId, settings.pairCooldownMillis(), now);
        if (remaining > 0L) {
            return new KillResult(KillStatus.COOLDOWN, 0, killerBefore, victimBefore, false, remaining);
        }
        if (victimBefore <= settings.minimumSouls()) {
            return new KillResult(KillStatus.VICTIM_AT_MINIMUM, 0, killerBefore, victimBefore, false, 0L);
        }
        if (killerBefore >= settings.maximumSouls()) {
            return new KillResult(KillStatus.KILLER_AT_MAXIMUM, 0, killerBefore, victimBefore, false, 0L);
        }

        int transfer = Math.min(settings.soulsPerKill(),
                Math.min(victimBefore - settings.minimumSouls(), settings.maximumSouls() - killerBefore));
        if (transfer <= 0) {
            return new KillResult(KillStatus.VICTIM_AT_MINIMUM, 0, killerBefore, victimBefore, false, 0L);
        }

        int killerAfter = killerBefore + transfer;
        int victimAfter = victimBefore - transfer;

        killer.setSouls(killerAfter);
        victim.setSouls(victimAfter);

        boolean eliminatedNow = false;
        if (victimAfter == 0 && !victim.isEliminated()) {
            victim.setEliminated(true);
            eliminatedNow = true;
        }

        // One save covers both profiles, so a crash cannot persist only half of the trade.
        players.saveChanges();
        if (settings.pairCooldownMillis() > 0L) {
            cooldowns.record(killerId, victimId, settings.pairCooldownMillis(), now);
        }

        return new KillResult(KillStatus.TRANSFERRED, transfer, killerAfter, victimAfter, eliminatedNow, 0L);
    }

    public synchronized GiveResult give(UUID target, int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        Settings settings = config.settings();
        PlayerProfile profile = requireProfile(target);
        int before = profile.getSouls();
        int after = (int) Math.min((long) settings.maximumSouls(), (long) before + amount);
        int added = after - before;
        if (added > 0) {
            profile.setSouls(after);
            players.saveChanges();
        }
        return new GiveResult(target, amount, added, before, after);
    }

    public synchronized SetResult set(UUID target, int amount) {
        Settings settings = config.settings();
        if (amount < settings.minimumSouls() || amount > settings.maximumSouls()) {
            throw new IllegalArgumentException("amount is outside the configured Soul limits");
        }
        PlayerProfile profile = requireProfile(target);
        int before = profile.getSouls();
        boolean changed = false;
        if (before != amount) {
            profile.setSouls(amount);
            changed = true;
        }

        boolean becameEliminated = false;
        if (amount == 0 && !profile.isEliminated()) {
            profile.setEliminated(true);
            becameEliminated = true;
            changed = true;
        }

        if (changed) {
            players.saveChanges();
        }
        return new SetResult(target, before, amount, becameEliminated, profile.isEliminated());
    }

    /**
     * Clears the eliminated flag and restores the configured revive amount.
     * A positive Soul balance alone never revives a player.
     */
    public synchronized ReviveResult revive(UUID target) {
        PlayerProfile profile = requireProfile(target);
        if (!profile.isEliminated()) {
            return new ReviveResult(false, profile);
        }
        profile.setEliminated(false);
        profile.setSouls(config.settings().reviveSouls());
        players.saveChanges();
        return new ReviveResult(true, profile);
    }

    /**
     * Called before spectator elimination. Keeps the mode the player had, or
     * falls back when they were already a spectator.
     */
    public synchronized void rememberEliminationGameMode(UUID target, String currentMode, String fallbackMode) {
        PlayerProfile profile = requireProfile(target);
        String previous;
        if (profile.isPendingGameModeRestore() && profile.getPreviousGameMode() != null) {
            // Already eliminated once and still waiting to be restored. A join
            // puts the player back in the server's default mode, so keep the
            // mode they actually had before elimination.
            previous = profile.getPreviousGameMode();
        } else if ("SPECTATOR".equals(currentMode)) {
            previous = fallbackMode;
        } else {
            previous = currentMode;
        }

        boolean changed = false;
        if (!previous.equals(profile.getPreviousGameMode())) {
            profile.setPreviousGameMode(previous);
            changed = true;
        }
        if (!profile.isPendingGameModeRestore()) {
            profile.setPendingGameModeRestore(true);
            changed = true;
        }
        if (changed) {
            players.saveChanges();
        }
    }

    public synchronized void clearPendingGameModeRestore(UUID target) {
        PlayerProfile profile = players.find(target).orElse(null);
        if (profile != null && (profile.isPendingGameModeRestore() || profile.getPreviousGameMode() != null)) {
            profile.setPendingGameModeRestore(false);
            profile.setPreviousGameMode(null);
            players.saveChanges();
        }
    }

    /**
     * Re-applies current limits after config.yml changes. Existing balances are
     * clamped, never reset. Also drops expired farm cooldowns.
     */
    public synchronized void normalizeAfterReload() {
        Settings settings = config.settings();
        boolean changed = false;
        for (PlayerProfile profile : players.all()) {
            int clamped = Math.max(settings.minimumSouls(), Math.min(settings.maximumSouls(), profile.getSouls()));
            if (clamped != profile.getSouls()) {
                profile.setSouls(clamped);
                changed = true;
            }
            if (profile.getSouls() == 0 && !profile.isEliminated()) {
                profile.setEliminated(true);
                changed = true;
            }
        }
        if (changed) {
            logger.info("Adjusted stored Souls to match the current configuration limits.");
            players.saveChanges();
        }
        cooldowns.pruneAndSave(settings.pairCooldownMillis(), System.currentTimeMillis());
    }

    private PlayerProfile requireProfile(UUID uuid) {
        return players.find(uuid).orElseThrow(() -> new IllegalArgumentException("No profile for " + uuid));
    }
}
