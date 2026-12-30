package dev.souls.smp.listener;

import java.util.Optional;
import java.util.UUID;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings.EliminationMode;
import dev.souls.smp.data.PlayerProfile;
import dev.souls.smp.service.EliminationHandler;
import dev.souls.smp.service.ScoreboardService;
import dev.souls.smp.service.SoulService;
import dev.souls.smp.util.Text;

public final class PlayerConnectionListener implements Listener {
    private final SoulService souls;
    private final ConfigManager config;
    private final ScoreboardService scoreboards;
    private final EliminationHandler elimination;

    public PlayerConnectionListener(
            SoulService souls,
            ConfigManager config,
            ScoreboardService scoreboards,
            EliminationHandler elimination
    ) {
        this.souls = souls;
        this.config = config;
        this.scoreboards = scoreboards;
        this.elimination = elimination;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (config.settings().elimination().mode() != EliminationMode.BAN) {
            return;
        }
        UUID uuid = event.getUniqueId();
        if (uuid == null) {
            return;
        }
        Optional<PlayerProfile> profile = souls.profile(uuid);
        if (profile.isPresent() && profile.get().isEliminated()) {
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_BANNED,
                    Text.component(config.settings().elimination().banReason())
            );
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        souls.ensureProfile(player.getUniqueId(), player.getName());
        // A new profile can push everyone below it down a rank.
        scoreboards.updateAll();
        elimination.handleJoin(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        scoreboards.remove(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        elimination.enforceSpectator(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        if (event.getNewGameMode() == GameMode.SPECTATOR) {
            return;
        }
        Player player = event.getPlayer();
        PlayerProfile profile = souls.profile(player.getUniqueId()).orElse(null);
        if (profile == null || !profile.isEliminated()) {
            return;
        }
        if (config.settings().elimination().mode() != EliminationMode.SPECTATOR) {
            return;
        }
        event.setCancelled(true);
        player.sendMessage(Text.component(config.messages().prefixed("elimination.spectator")));
    }
}
