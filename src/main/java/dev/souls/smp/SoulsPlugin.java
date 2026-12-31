package dev.souls.smp;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

import org.bukkit.Material;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import dev.souls.smp.command.AbilityCommand;
import dev.souls.smp.command.SoulsCommand;
import dev.souls.smp.config.ConfigException;
import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings;
import dev.souls.smp.data.CooldownStore;
import dev.souls.smp.data.PlayerStore;
import dev.souls.smp.hook.PluginHook;
import dev.souls.smp.listener.CombatListener;
import dev.souls.smp.listener.GuiListener;
import dev.souls.smp.listener.PlayerConnectionListener;
import dev.souls.smp.listener.ShardListener;
import dev.souls.smp.service.AbilityService;
import dev.souls.smp.service.AnnouncementService;
import dev.souls.smp.service.EffectService;
import dev.souls.smp.service.EliminationHandler;
import dev.souls.smp.service.ResourcePackService;
import dev.souls.smp.service.ScoreboardService;
import dev.souls.smp.service.SoulService;
import dev.souls.smp.service.SoulShardFactory;
import dev.souls.smp.ui.LeaderboardGui;

public final class SoulsPlugin extends JavaPlugin {
    private static final long COOLDOWN_PRUNE_TICKS = 20L * 60L * 5L;

    private ConfigManager configManager;
    private PlayerStore playerStore;
    private CooldownStore cooldownStore;
    private SoulService soulService;
    private EffectService effectService;
    private AnnouncementService announcementService;
    private ScoreboardService scoreboardService;
    private EliminationHandler eliminationHandler;
    private LeaderboardGui leaderboardGui;
    private AbilityService abilityService;
    private SoulShardFactory shardFactory;
    private ResourcePackService resourcePackService;
    private final List<PluginHook> hooks = new ArrayList<>();
    private BukkitTask cooldownPruneTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        configManager = new ConfigManager(
                getDataFolder().toPath().resolve("config.yml"),
                () -> getResource("config.yml"),
                Material::isItem
        );
        try {
            configManager.load();
        } catch (ConfigException e) {
            getLogger().severe("config.yml is invalid: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        Path dataDirectory = getDataFolder().toPath().resolve("data");
        playerStore = new PlayerStore(dataDirectory.resolve("players.yml"), getLogger());
        cooldownStore = new CooldownStore(dataDirectory.resolve("anti-farm.yml"), getLogger());
        Settings settings = configManager.settings();
        try {
            playerStore.load(settings.startingSouls(), settings.minimumSouls(), settings.maximumSouls());
            cooldownStore.load();
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Could not load SOULS data: " + e.getMessage(), e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        soulService = new SoulService(playerStore, cooldownStore, configManager, getLogger());
        effectService = new EffectService(this, configManager);
        announcementService = new AnnouncementService(this, configManager);
        scoreboardService = new ScoreboardService(this, soulService, configManager);
        eliminationHandler = new EliminationHandler(
                this, soulService, configManager, effectService, announcementService);
        leaderboardGui = new LeaderboardGui(this, soulService, configManager, effectService);
        abilityService = new AbilityService(soulService, configManager);
        shardFactory = new SoulShardFactory(this, configManager);
        resourcePackService = new ResourcePackService(this, configManager);

        getServer().getPluginManager().registerEvents(
                new PlayerConnectionListener(soulService, configManager, scoreboardService, eliminationHandler,
                        abilityService, resourcePackService), this);
        getServer().getPluginManager().registerEvents(
                new CombatListener(soulService, configManager, effectService, announcementService,
                        eliminationHandler, scoreboardService), this);
        getServer().getPluginManager().registerEvents(new GuiListener(leaderboardGui), this);
        getServer().getPluginManager().registerEvents(
                new ShardListener(soulService, configManager, shardFactory, scoreboardService), this);

        PluginCommand command = getCommand("souls");
        PluginCommand abilityCommand = getCommand("ability");
        if (command == null || abilityCommand == null) {
            getLogger().severe("The souls or ability command is missing from plugin.yml");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        AbilityCommand abilityExecutor = new AbilityCommand(configManager, abilityService);
        abilityCommand.setExecutor(abilityExecutor);
        abilityCommand.setTabCompleter(abilityExecutor);
        SoulsCommand executor = new SoulsCommand(
                this, soulService, configManager, eliminationHandler, scoreboardService, leaderboardGui,
                shardFactory, abilityExecutor);
        command.setExecutor(executor);
        command.setTabCompleter(executor);

        eliminationHandler.reconcileBans();

        // Players already online when the plugin is enabled (for example via a
        // plugin manager) still need profiles, scoreboards and elimination.
        for (Player player : getServer().getOnlinePlayers()) {
            soulService.ensureProfile(player.getUniqueId(), player.getName());
        }
        for (Player player : getServer().getOnlinePlayers()) {
            eliminationHandler.handleJoin(player);
        }
        scoreboardService.updateAll();
        resourcePackService.reload();

        enableHook("PlaceholderAPI", "dev.souls.smp.hook.PlaceholderApiHook");
        enableHook("Skript", "dev.souls.smp.hook.SkriptHook");

        cooldownPruneTask = getServer().getScheduler().runTaskTimer(this, () -> {
            try {
                cooldownStore.pruneAndSave(
                        configManager.settings().pairCooldownMillis(),
                        System.currentTimeMillis()
                );
            } catch (RuntimeException e) {
                getLogger().log(Level.WARNING, "Could not prune pair cooldowns", e);
            }
        }, COOLDOWN_PRUNE_TICKS, COOLDOWN_PRUNE_TICKS);

        getLogger().info("SOULS enabled with " + soulService.playerCount() + " stored profiles.");
    }

    @Override
    public void onDisable() {
        if (cooldownPruneTask != null) {
            cooldownPruneTask.cancel();
            cooldownPruneTask = null;
        }
        for (int i = hooks.size() - 1; i >= 0; i--) {
            try {
                hooks.get(i).disable();
            } catch (RuntimeException | LinkageError e) {
                getLogger().log(Level.WARNING, "Could not cleanly disable an optional integration", e);
            }
        }
        hooks.clear();
        if (resourcePackService != null) {
            resourcePackService.stop();
        }
        if (abilityService != null) {
            abilityService.clearAll();
        }
        if (announcementService != null) {
            announcementService.shutdown();
        }
        if (leaderboardGui != null) {
            leaderboardGui.closeMenus();
        }
        if (scoreboardService != null) {
            scoreboardService.shutdown();
        }
    }

    /**
     * Reloads config.yml. A malformed file throws before anything live is
     * touched, so the previous configuration stays active.
     */
    public void reloadSettings() throws ConfigException {
        configManager.load();
        soulService.normalizeAfterReload();
        abilityService.clearAll();
        effectService.refresh();
        eliminationHandler.onReload();
        resourcePackService.reload();
        scoreboardService.updateAll();
    }

    private void enableHook(String pluginName, String hookClass) {
        if (getServer().getPluginManager().getPlugin(pluginName) == null) {
            return;
        }
        PluginHook hook = null;
        try {
            Class<?> type = Class.forName(hookClass, true, getClass().getClassLoader());
            hook = (PluginHook) type.getConstructor(SoulsPlugin.class).newInstance(this);
            hook.enable();
            hooks.add(hook);
            getLogger().info("Hooked into " + pluginName + ".");
        } catch (Throwable t) {
            if (hook != null) {
                try {
                    hook.disable();
                } catch (RuntimeException | LinkageError ignored) {
                    // The integration did not finish registering anyway.
                }
            }
            getLogger().log(Level.WARNING, "Could not hook into " + pluginName + ".", t);
        }
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public PlayerStore getPlayerStore() {
        return playerStore;
    }

    public CooldownStore getCooldownStore() {
        return cooldownStore;
    }

    public SoulService getSoulService() {
        return soulService;
    }

    public EffectService getEffectService() {
        return effectService;
    }

    public AnnouncementService getAnnouncementService() {
        return announcementService;
    }

    public ScoreboardService getScoreboardService() {
        return scoreboardService;
    }

    public EliminationHandler getEliminationHandler() {
        return eliminationHandler;
    }

    public LeaderboardGui getLeaderboardGui() {
        return leaderboardGui;
    }

    public AbilityService getAbilityService() {
        return abilityService;
    }

    public ResourcePackService getResourcePackService() {
        return resourcePackService;
    }
}
