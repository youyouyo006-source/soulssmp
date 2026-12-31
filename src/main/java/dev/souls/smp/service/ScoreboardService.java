package dev.souls.smp.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings;
import dev.souls.smp.config.Settings.AbilitiesSettings;
import dev.souls.smp.config.Settings.AbilityDefinition;
import dev.souls.smp.data.PlayerProfile;
import dev.souls.smp.util.Numbers;
import dev.souls.smp.util.Text;

/**
 * One sidebar per player. Lines are rendered into team prefixes keyed by
 * invisible entries, which is what lets us use more than 15 characters per
 * line on modern clients.
 */
public final class ScoreboardService {
    private static final String OBJECTIVE_NAME = "souls";
    private static final String TEAM_PREFIX = "souls_line_";
    private static final int MAX_LINES = 15;

    private final Plugin plugin;
    private final SoulService souls;
    private final ConfigManager config;
    private final Map<UUID, Board> boards = new HashMap<>();

    public ScoreboardService(Plugin plugin, SoulService souls, ConfigManager config) {
        this.plugin = plugin;
        this.souls = souls;
        this.config = config;
    }

    public void update(Player player) {
        Settings settings = config.settings();
        if (!settings.scoreboard().enabled()) {
            remove(player);
            return;
        }
        PlayerProfile profile = souls.profile(player.getUniqueId()).orElse(null);
        if (profile == null) {
            return;
        }

        List<String> lines = settings.scoreboard().lines();
        Board board = boards.get(player.getUniqueId());
        if (board == null || board.lineCount != lines.size()) {
            board = createBoard(settings, lines.size());
            if (board == null) {
                return;
            }
            boards.put(player.getUniqueId(), board);
            player.setScoreboard(board.scoreboard);
        }

        board.objective.displayName(Text.component(settings.scoreboard().title()));
        int rank = souls.rankOf(player.getUniqueId());
        AbilitiesSettings abilitySettings = settings.abilities();
        AbilityDefinition ability = abilitySettings.ability(profile.getAbility());
        if (ability == null) {
            ability = abilitySettings.ability(abilitySettings.defaultAbility());
        }
        Object[] placeholders = {
                "souls", profile.getSouls(),
                "max", settings.maximumSouls(),
                "min", settings.minimumSouls(),
                "rank", rank,
                "damage_bonus", Numbers.decimal(settings.damageBonus(profile.getSouls())),
                "player", player.getName(),
                "ability", Text.abilityLabel(abilitySettings, profile.getAbility()),
                "ability_name", Text.abilityName(abilitySettings, profile.getAbility()),
                "ability_id", ability == null ? "" : ability.id(),
                "ability_icon", ability == null ? "" : Text.iconToken(ability.icon())
        };
        for (int i = 0; i < lines.size(); i++) {
            String rendered = Text.apply(lines.get(i), placeholders);
            board.teams[i].prefix(Text.component(rendered));
        }
    }

    public void updateAll() {
        for (Player player : new ArrayList<>(plugin.getServer().getOnlinePlayers())) {
            update(player);
        }
    }

    public void remove(Player player) {
        Board removed = boards.remove(player.getUniqueId());
        if (removed != null) {
            resetToMain(player);
        }
    }

    public void shutdown() {
        for (UUID uuid : new ArrayList<>(boards.keySet())) {
            Player player = plugin.getServer().getPlayer(uuid);
            if (player != null) {
                resetToMain(player);
            }
        }
        boards.clear();
    }

    private Board createBoard(Settings settings, int lineCount) {
        ScoreboardManager manager = plugin.getServer().getScoreboardManager();
        if (manager == null) {
            return null;
        }
        int count = Math.min(lineCount, MAX_LINES);
        Scoreboard scoreboard = manager.getNewScoreboard();
        Objective objective = scoreboard.registerNewObjective(
                OBJECTIVE_NAME,
                Criteria.DUMMY,
                Text.component(settings.scoreboard().title())
        );
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);

        Team[] teams = new Team[count];
        for (int i = 0; i < count; i++) {
            // Section codes are valid scoreboard entries and render as nothing.
            String entry = "\u00A7" + Integer.toHexString(i);
            Team team = scoreboard.registerNewTeam(TEAM_PREFIX + i);
            team.addEntry(entry);
            objective.getScore(entry).setScore(count - i);
            teams[i] = team;
        }
        return new Board(scoreboard, objective, teams, count);
    }

    private void resetToMain(Player player) {
        if (!player.isOnline()) {
            return;
        }
        ScoreboardManager manager = plugin.getServer().getScoreboardManager();
        if (manager != null) {
            player.setScoreboard(manager.getMainScoreboard());
        }
    }

    private static final class Board {
        private final Scoreboard scoreboard;
        private final Objective objective;
        private final Team[] teams;
        private final int lineCount;

        private Board(Scoreboard scoreboard, Objective objective, Team[] teams, int lineCount) {
            this.scoreboard = scoreboard;
            this.objective = objective;
            this.teams = teams;
            this.lineCount = lineCount;
        }
    }
}
