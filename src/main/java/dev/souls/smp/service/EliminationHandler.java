package dev.souls.smp.service;

import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;

import org.bukkit.BanEntry;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings;
import dev.souls.smp.config.Settings.EliminationMode;
import dev.souls.smp.data.PlayerProfile;
import dev.souls.smp.util.Text;
import io.papermc.paper.ban.BanListType;

/**
 * Applies the configured elimination state and undoes it on revive. Game mode
 * changes and bans are scheduled for the next tick because the triggering
 * event is often a death or a command that is still being processed.
 */
public final class EliminationHandler {
    public static final String BAN_SOURCE = "SOULS";

    private final Plugin plugin;
    private final SoulService souls;
    private final ConfigManager config;
    private final EffectService effects;
    private final AnnouncementService announcements;

    public EliminationHandler(
            Plugin plugin,
            SoulService souls,
            ConfigManager config,
            EffectService effects,
            AnnouncementService announcements
    ) {
        this.plugin = plugin;
        this.souls = souls;
        this.config = config;
        this.effects = effects;
        this.announcements = announcements;
    }

    public void handleJoin(Player player) {
        PlayerProfile profile = souls.profile(player.getUniqueId()).orElse(null);
        if (profile == null) {
            return;
        }
        if (profile.isEliminated()) {
            if (config.settings().elimination().mode() == EliminationMode.BAN) {
                scheduleBan(player);
            } else {
                prepareSpectator(player, profile);
                player.sendMessage(Text.component(config.messages().prefixed("elimination.spectator")));
                scheduleSpectator(player);
            }
        } else if (profile.isPendingGameModeRestore()) {
            scheduleRestore(player);
        }
    }

    /**
     * Called when a player has just been marked eliminated. The profile flag
     * is already saved, so a disconnect from here on still sticks.
     */
    public void eliminate(Player victim, Player killer, boolean announce) {
        PlayerProfile profile = souls.profile(victim.getUniqueId()).orElse(null);
        if (profile == null || !profile.isEliminated()) {
            return;
        }

        if (config.settings().elimination().mode() == EliminationMode.BAN) {
            scheduleBan(victim);
        } else {
            prepareSpectator(victim, profile);
            victim.sendMessage(Text.component(config.messages().prefixed("elimination.spectator")));
            scheduleSpectator(victim);
        }

        effects.elimination(victim.getLocation());
        if (announce) {
            announcements.elimination(
                    victim.getLocation(),
                    victim.getName(),
                    killer == null ? null : killer.getName()
            );
        }
    }

    /**
     * Used when an admin sets an offline player to zero Souls. There is no
     * player to move, but the server should still hear about it.
     */
    public void announceOfflineElimination(PlayerProfile profile, String killerName) {
        announcements.elimination(null, profile.getName(), killerName);
    }

    /**
     * Removes SOULS-issued profile bans that should no longer apply. Called on
     * startup and reload so switching to spectator mode offline, or a crash
     * between saving a revive and pardoning, does not leave a stale ban behind.
     * Bans from other sources are never touched.
     */
    public void reconcileBans() {
        boolean banMode = config.settings().elimination().mode() == EliminationMode.BAN;
        for (PlayerProfile profile : souls.leaderboard()) {
            if (!banMode || !profile.isEliminated()) {
                pardonSoulsBan(profile.getUuid(), profile.getName());
            }
        }
    }

    /**
     * Called after a player respawns. A death can finish before the scheduled
     * spectator switch runs, so check once more on the next tick.
     */
    public void enforceSpectator(Player player) {
        if (config.settings().elimination().mode() != EliminationMode.SPECTATOR) {
            return;
        }
        PlayerProfile profile = souls.profile(player.getUniqueId()).orElse(null);
        if (profile != null && profile.isEliminated()) {
            scheduleSpectator(player);
        }
    }

    /**
     * Re-applies elimination rules after a config reload.
     */
    public void onReload() {
        EliminationMode mode = config.settings().elimination().mode();
        reconcileBans();
        for (Player player : new ArrayList<>(plugin.getServer().getOnlinePlayers())) {
            PlayerProfile profile = souls.profile(player.getUniqueId()).orElse(null);
            if (profile == null) {
                continue;
            }
            if (profile.isEliminated()) {
                if (mode == EliminationMode.BAN) {
                    scheduleBan(player);
                } else if (player.getGameMode() != GameMode.SPECTATOR) {
                    prepareSpectator(player, profile);
                    scheduleSpectator(player);
                }
            } else if (profile.isPendingGameModeRestore()) {
                scheduleRestore(player);
            }
        }
    }

    /**
     * Restores a player after their eliminated flag has been cleared.
     */
    public void revive(PlayerProfile profile) {
        pardonSoulsBan(profile.getUuid(), profile.getName());

        Player online = Bukkit.getPlayer(profile.getUuid());
        Settings settings = config.settings();
        if (online != null) {
            if (profile.isPendingGameModeRestore()) {
                restoreGameModeNow(online, profile);
            } else if (online.getGameMode() == GameMode.SPECTATOR) {
                online.setGameMode(parseGameMode(settings.elimination().fallbackGameMode()));
            }
            online.sendMessage(Text.component(config.messages().prefixed(
                    "revive.target", "souls", profile.getSouls())));
            effects.revive(online);
            announcements.revive(online.getLocation(), online.getName(), profile.getSouls());
        } else {
            announcements.revive(null, profile.getName(), profile.getSouls());
        }
    }

    private void prepareSpectator(Player player, PlayerProfile profile) {
        souls.rememberEliminationGameMode(
                player.getUniqueId(),
                player.getGameMode().name(),
                config.settings().elimination().fallbackGameMode()
        );
    }

    private void scheduleSpectator(Player player) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            PlayerProfile profile = souls.profile(player.getUniqueId()).orElse(null);
            if (profile == null || !profile.isEliminated()) {
                return;
            }
            if (config.settings().elimination().mode() != EliminationMode.SPECTATOR) {
                return;
            }
            if (player.getGameMode() != GameMode.SPECTATOR) {
                player.setGameMode(GameMode.SPECTATOR);
            }
        });
    }

    private void scheduleBan(Player player) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            PlayerProfile profile = souls.profile(player.getUniqueId()).orElse(null);
            if (profile == null || !profile.isEliminated()) {
                return;
            }
            if (config.settings().elimination().mode() != EliminationMode.BAN) {
                return;
            }
            banNow(player);
        });
    }

    private void scheduleRestore(Player player) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            PlayerProfile profile = souls.profile(player.getUniqueId()).orElse(null);
            if (profile == null || profile.isEliminated() || !profile.isPendingGameModeRestore()) {
                return;
            }
            restoreGameModeNow(player, profile);
        });
    }

    private void restoreGameModeNow(Player player, PlayerProfile profile) {
        GameMode target = parseGameMode(profile.getPreviousGameMode());
        if (player.getGameMode() != target) {
            player.setGameMode(target);
        }
        souls.clearPendingGameModeRestore(profile.getUuid());
    }

    private GameMode parseGameMode(String raw) {
        GameMode fallback = parseFallback();
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            GameMode mode = GameMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            return mode == GameMode.SPECTATOR ? fallback : mode;
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private GameMode parseFallback() {
        String raw = config.settings().elimination().fallbackGameMode();
        try {
            GameMode mode = GameMode.valueOf(raw);
            return mode == GameMode.SPECTATOR ? GameMode.SURVIVAL : mode;
        } catch (IllegalArgumentException e) {
            return GameMode.SURVIVAL;
        }
    }

    private void banNow(Player player) {
        String configuredReason = config.settings().elimination().banReason();
        try {
            player.ban(Text.section(configuredReason), (Date) null, BAN_SOURCE, true);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not ban " + player.getName() + " through the profile ban list", e);
            player.kick(Text.component(configuredReason));
        }
    }

    /**
     * Only removes a ban that Souls itself created. A ban issued by an admin
     * for something else stays in place after a revive.
     */
    private void pardonSoulsBan(UUID uuid, String name) {
        try {
            org.bukkit.ban.ProfileBanList bans = Bukkit.getBanList(BanListType.PROFILE);
            com.destroystokyo.paper.profile.PlayerProfile banProfile = Bukkit.createProfile(uuid, name);
            BanEntry<?> entry = bans.getBanEntry(banProfile);
            if (entry != null && BAN_SOURCE.equals(entry.getSource())) {
                bans.pardon(banProfile);
            }
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not check the profile ban list for " + name, e);
        }
    }

}
