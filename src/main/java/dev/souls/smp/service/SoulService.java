package dev.souls.smp.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Logger;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings;
import dev.souls.smp.config.Settings.AbilitiesSettings;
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
    private final Random random;
    private final Map<UUID, Long> rerollReadyAt = new HashMap<>();

    public SoulService(PlayerStore players, CooldownStore cooldowns, ConfigManager config, Logger logger) {
        this(players, cooldowns, config, logger, new Random());
    }

    SoulService(PlayerStore players, CooldownStore cooldowns, ConfigManager config, Logger logger, Random random) {
        this.players = players;
        this.cooldowns = cooldowns;
        this.config = config;
        this.logger = logger;
        this.random = random;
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

    public enum RerollStatus {
        SUCCESS,
        ELIMINATED,
        INSUFFICIENT_SOULS,
        COOLDOWN,
        NO_ALTERNATIVE
    }

    public record RerollResult(
            RerollStatus status,
            String previousAbility,
            String newAbility,
            int cost,
            int soulsBefore,
            int soulsAfter,
            long cooldownRemainingMillis
    ) {
    }

    public enum WithdrawStatus {
        SUCCESS,
        ELIMINATED,
        ABOVE_MAXIMUM,
        INSUFFICIENT_SOULS
    }

    public record WithdrawResult(
            WithdrawStatus status,
            int requested,
            int withdrawn,
            int soulsBefore,
            int soulsAfter,
            int requiredRemaining
    ) {
    }

    public enum RedeemStatus {
        SUCCESS,
        PARTIAL,
        ELIMINATED,
        DISABLED,
        AT_MAXIMUM
    }

    public record RedeemResult(
            RedeemStatus status,
            int requested,
            int redeemed,
            int soulsBefore,
            int soulsAfter,
            int maximum
    ) {
    }

    public Settings settings() {
        return config.settings();
    }

    /**
     * Loads or creates a profile and makes sure it has a configured ability.
     */
    public synchronized PlayerProfile ensureProfile(UUID uuid, String name) {
        PlayerProfile profile = players.getOrCreate(uuid, name, config.settings().startingSouls());
        if (config.settings().abilities().ability(profile.getAbility()) == null) {
            profile.setAbility(config.settings().abilities().defaultAbility());
            players.saveChanges();
        }
        return profile;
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
     * Rolls a new weapon ability for the configured Soul cost and cooldown.
     * The player always keeps at least one Soul, so a reroll can never trigger
     * elimination.
     */
    public synchronized RerollResult reroll(UUID target, long now) {
        Settings settings = config.settings();
        AbilitiesSettings abilities = settings.abilities();
        PlayerProfile profile = requireProfile(target);
        int soulsBefore = profile.getSouls();
        String previous = profile.getAbility();

        if (profile.isEliminated()) {
            return new RerollResult(RerollStatus.ELIMINATED, previous, null, 0, soulsBefore, soulsBefore, 0L);
        }
        long remaining = remainingMillis(rerollReadyAt, target, now);
        if (remaining > 0L) {
            return new RerollResult(RerollStatus.COOLDOWN, previous, null, 0, soulsBefore, soulsBefore, remaining);
        }

        List<String> ids = abilities.ids();
        if (ids.size() < 2) {
            return new RerollResult(RerollStatus.NO_ALTERNATIVE, previous, null, 0, soulsBefore, soulsBefore, 0L);
        }

        int cost = abilities.rerollCost();
        int floor = Math.max(settings.minimumSouls(), 1);
        if (soulsBefore - cost < floor) {
            return new RerollResult(RerollStatus.INSUFFICIENT_SOULS, previous, null, cost, soulsBefore, soulsBefore, 0L);
        }

        List<String> candidates = new ArrayList<>(ids.size());
        for (String id : ids) {
            if (abilities.rerollAvoidSame() && id.equals(previous)) {
                continue;
            }
            candidates.add(id);
        }
        if (candidates.isEmpty()) {
            return new RerollResult(RerollStatus.NO_ALTERNATIVE, previous, null, 0, soulsBefore, soulsBefore, 0L);
        }

        String chosen = candidates.get(random.nextInt(candidates.size()));
        int soulsAfter = soulsBefore - cost;
        profile.setAbility(chosen);
        if (cost > 0) {
            profile.setSouls(soulsAfter);
        }
        if (cost > 0 || !chosen.equals(previous)) {
            players.saveChanges();
        }
        long cooldownMillis = abilities.rerollCooldownMillis();
        if (cooldownMillis > 0L) {
            rerollReadyAt.put(target, now + cooldownMillis);
        } else {
            rerollReadyAt.remove(target);
        }
        return new RerollResult(RerollStatus.SUCCESS, previous, chosen, cost, soulsBefore, soulsAfter, 0L);
    }

    /**
     * Converts Souls into withdrawable Shards. The player keeps the configured
     * minimum, so a withdrawal can never empty the balance or eliminate them.
     */
    public synchronized WithdrawResult withdraw(UUID target, int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        Settings settings = config.settings();
        PlayerProfile profile = requireProfile(target);
        int before = profile.getSouls();
        int requiredRemaining = Math.max(settings.minimumSouls(), settings.withdraw().minimumRemaining());

        if (profile.isEliminated()) {
            return new WithdrawResult(WithdrawStatus.ELIMINATED, amount, 0, before, before, requiredRemaining);
        }
        if (amount > settings.withdraw().maxAmount()) {
            return new WithdrawResult(WithdrawStatus.ABOVE_MAXIMUM, amount, 0, before, before, requiredRemaining);
        }
        if (before - amount < requiredRemaining) {
            return new WithdrawResult(WithdrawStatus.INSUFFICIENT_SOULS, amount, 0, before, before, requiredRemaining);
        }

        int after = before - amount;
        profile.setSouls(after);
        players.saveChanges();
        return new WithdrawResult(WithdrawStatus.SUCCESS, amount, amount, before, after, requiredRemaining);
    }

    /**
     * Redeems Shards back into Souls. Excess Shards stay in the player's hand
     * when the Soul cap would be exceeded.
     */
    public synchronized RedeemResult redeem(UUID target, int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        Settings settings = config.settings();
        PlayerProfile profile = requireProfile(target);
        int before = profile.getSouls();
        int maximum = settings.maximumSouls();

        if (profile.isEliminated()) {
            return new RedeemResult(RedeemStatus.ELIMINATED, amount, 0, before, before, maximum);
        }
        if (!settings.withdraw().redeem()) {
            return new RedeemResult(RedeemStatus.DISABLED, amount, 0, before, before, maximum);
        }
        if (before >= maximum) {
            return new RedeemResult(RedeemStatus.AT_MAXIMUM, amount, 0, before, before, maximum);
        }

        int redeemed = Math.min(amount, maximum - before);
        int after = before + redeemed;
        profile.setSouls(after);
        players.saveChanges();
        RedeemStatus status = redeemed == amount ? RedeemStatus.SUCCESS : RedeemStatus.PARTIAL;
        return new RedeemResult(status, amount, redeemed, before, after, maximum);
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
     * Drops expired in-memory reroll cooldowns so they do not accumulate on
     * long-running servers.
     */
    public synchronized void pruneTransient(long now) {
        rerollReadyAt.entrySet().removeIf(entry -> entry.getValue() <= now);
    }

    /**
     * Re-applies current limits after config.yml changes. Existing balances are
     * clamped, never reset. Also drops expired farm cooldowns and moves removed
     * abilities back to the configured default.
     */
    public synchronized void normalizeAfterReload() {
        Settings settings = config.settings();
        String defaultAbility = settings.abilities().defaultAbility();
        boolean soulsChanged = false;
        boolean abilitiesChanged = false;
        for (PlayerProfile profile : players.all()) {
            int clamped = Math.max(settings.minimumSouls(), Math.min(settings.maximumSouls(), profile.getSouls()));
            if (clamped != profile.getSouls()) {
                profile.setSouls(clamped);
                soulsChanged = true;
            }
            if (profile.getSouls() == 0 && !profile.isEliminated()) {
                profile.setEliminated(true);
                soulsChanged = true;
            }
            if (settings.abilities().ability(profile.getAbility()) == null) {
                profile.setAbility(defaultAbility);
                abilitiesChanged = true;
            }
        }
        if (soulsChanged) {
            logger.info("Adjusted stored Souls to match the current configuration limits.");
        }
        if (soulsChanged || abilitiesChanged) {
            players.saveChanges();
        }
        cooldowns.pruneAndSave(settings.pairCooldownMillis(), System.currentTimeMillis());
    }

    private static long remainingMillis(Map<UUID, Long> ready, UUID target, long now) {
        Long until = ready.get(target);
        if (until == null) {
            return 0L;
        }
        long remaining = until - now;
        if (remaining <= 0L) {
            ready.remove(target);
            return 0L;
        }
        return remaining;
    }

    private PlayerProfile requireProfile(UUID uuid) {
        return players.find(uuid).orElseThrow(() -> new IllegalArgumentException("No profile for " + uuid));
    }
}
