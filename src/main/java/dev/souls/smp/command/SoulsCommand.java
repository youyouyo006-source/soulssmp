package dev.souls.smp.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import dev.souls.smp.SoulsPlugin;
import dev.souls.smp.config.ConfigException;
import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings;
import dev.souls.smp.config.Settings.AbilityDefinition;
import dev.souls.smp.data.PlayerProfile;
import dev.souls.smp.service.EliminationHandler;
import dev.souls.smp.service.ScoreboardService;
import dev.souls.smp.service.SoulService;
import dev.souls.smp.service.SoulService.RerollResult;
import dev.souls.smp.service.SoulService.WithdrawResult;
import dev.souls.smp.service.SoulShardFactory;
import dev.souls.smp.ui.LeaderboardGui;
import dev.souls.smp.util.Numbers;
import dev.souls.smp.util.Text;

public final class SoulsCommand implements CommandExecutor, TabCompleter {
    private static final List<String> SUBCOMMANDS = List.of(
            "top", "check", "ability", "reroll", "withdraw", "give", "set", "revive", "reload", "help");

    private final SoulsPlugin plugin;
    private final SoulService souls;
    private final ConfigManager config;
    private final EliminationHandler elimination;
    private final ScoreboardService scoreboards;
    private final LeaderboardGui leaderboard;
    private final SoulShardFactory shards;
    private final AbilityCommand abilityCommand;

    public SoulsCommand(
            SoulsPlugin plugin,
            SoulService souls,
            ConfigManager config,
            EliminationHandler elimination,
            ScoreboardService scoreboards,
            LeaderboardGui leaderboard,
            SoulShardFactory shards,
            AbilityCommand abilityCommand
    ) {
        this.plugin = plugin;
        this.souls = souls;
        this.config = config;
        this.elimination = elimination;
        this.scoreboards = scoreboards;
        this.leaderboard = leaderboard;
        this.shards = shards;
        this.abilityCommand = abilityCommand;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            showSelf(sender);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "top" -> showTop(sender, args);
            case "check" -> checkPlayer(sender, args);
            case "ability" -> useAbility(sender);
            case "reroll" -> reroll(sender, args);
            case "withdraw" -> withdraw(sender, args);
            case "give" -> giveSouls(sender, args);
            case "set" -> setSouls(sender, args);
            case "revive" -> revive(sender, args);
            case "reload" -> reload(sender);
            case "help" -> showHelp(sender);
            default -> {
                if (require(sender, "souls.use")) {
                    send(sender, "unknown-subcommand");
                }
            }
        }
        return true;
    }

    private void showSelf(CommandSender sender) {
        if (!require(sender, "souls.use")) {
            return;
        }
        if (!(sender instanceof Player player)) {
            send(sender, "players-only");
            return;
        }
        PlayerProfile profile = souls.ensureProfile(player.getUniqueId(), player.getName());
        Object[] placeholders = {
                "souls", profile.getSouls(),
                "rank", souls.rankOf(player.getUniqueId()),
                "ability", Text.abilityLabel(config.settings().abilities(), profile.getAbility())
        };
        send(sender, profile.isEliminated() ? "player.self-eliminated" : "player.self", placeholders);
    }

    private void showHelp(CommandSender sender) {
        if (!require(sender, "souls.use")) {
            return;
        }
        sendRaw(sender, "help.header");
        sendRaw(sender, "help.self");
        if (sender.hasPermission("souls.top")) {
            sendRaw(sender, "help.top");
        }
        if (sender.hasPermission("souls.check")) {
            sendRaw(sender, "help.check");
        }
        if (sender.hasPermission("souls.ability")) {
            sendRaw(sender, "help.ability");
        }
        if (sender.hasPermission("souls.reroll")) {
            sendRaw(sender, "help.reroll");
        }
        if (sender.hasPermission("souls.withdraw")) {
            sendRaw(sender, "help.withdraw");
        }
        if (sender.hasPermission("souls.give") || sender.hasPermission("souls.set")
                || sender.hasPermission("souls.revive") || sender.hasPermission("souls.reload")) {
            sendRaw(sender, "help.admin");
        }
    }

    private void showTop(CommandSender sender, String[] args) {
        if (!require(sender, "souls.top")) {
            return;
        }
        boolean forceChat = false;
        int pageArg = 1;
        boolean hasPage = false;

        if (args.length >= 2 && args[1].equalsIgnoreCase("chat")) {
            forceChat = true;
            pageArg = 2;
            if (args.length >= 3) {
                hasPage = true;
            }
        } else if (args.length >= 2) {
            hasPage = true;
        }

        if (args.length > (forceChat && hasPage ? 3 : 2)) {
            send(sender, "usage.top");
            return;
        }

        int page = 1;
        if (hasPage) {
            Integer parsed = parseWholeNumber(args[pageArg]);
            if (parsed == null || parsed < 1) {
                send(sender, "usage.top");
                return;
            }
            page = parsed;
        }

        boolean chat = forceChat
                || !(sender instanceof Player)
                || !config.settings().leaderboard().gui();
        if (chat) {
            sendChatTop(sender, page);
        } else {
            leaderboard.open((Player) sender, page);
        }
    }

    private void sendChatTop(CommandSender sender, int requestedPage) {
        List<PlayerProfile> entries = souls.leaderboard();
        int size = Math.max(1, config.settings().leaderboard().chatSize());
        int pages = Math.max(1, (entries.size() + size - 1) / size);
        int page = Math.max(1, Math.min(pages, requestedPage));

        sendRaw(sender, "top.header");
        if (entries.isEmpty()) {
            sendRaw(sender, "top.empty");
        } else {
            int start = (page - 1) * size;
            int end = Math.min(entries.size(), start + size);
            for (int i = start; i < end; i++) {
                PlayerProfile profile = entries.get(i);
                sendRaw(sender, "top.entry",
                        "rank", i + 1,
                        "player", profile.getName(),
                        "souls", profile.getSouls());
            }
        }

        if (sender instanceof Player player) {
            PlayerProfile self = souls.profile(player.getUniqueId()).orElse(null);
            if (self != null) {
                sendRaw(sender, "top.you",
                        "rank", souls.rankOf(player.getUniqueId()),
                        "souls", self.getSouls());
            }
        }
    }

    private void checkPlayer(CommandSender sender, String[] args) {
        if (!require(sender, "souls.check")) {
            return;
        }
        if (args.length != 2) {
            send(sender, "usage.check");
            return;
        }
        PlayerProfile profile = souls.profileByName(args[1]).orElse(null);
        if (profile == null) {
            send(sender, "unknown-player", "input", args[1]);
            return;
        }
        Object[] placeholders = {
                "player", profile.getName(),
                "souls", profile.getSouls(),
                "rank", souls.rankOf(profile.getUuid()),
                "ability", Text.abilityLabel(config.settings().abilities(), profile.getAbility())
        };
        send(sender, profile.isEliminated() ? "player.check-eliminated" : "player.check", placeholders);
    }

    private void useAbility(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            send(sender, "players-only");
            return;
        }
        abilityCommand.use(player);
    }

    private void reroll(CommandSender sender, String[] args) {
        if (!require(sender, "souls.reroll")) {
            return;
        }
        if (!(sender instanceof Player player)) {
            send(sender, "players-only");
            return;
        }
        if (args.length != 1) {
            send(sender, "usage.reroll");
            return;
        }

        souls.ensureProfile(player.getUniqueId(), player.getName());
        RerollResult result = souls.reroll(player.getUniqueId(), System.currentTimeMillis());
        Settings settings = config.settings();
        AbilityDefinition ability = settings.abilities().ability(result.newAbility());
        if (ability == null) {
            ability = settings.abilities().ability(settings.abilities().defaultAbility());
        }
        Object[] placeholders = {
                "ability", ability == null ? "&7None" : ability.name(),
                "icon", ability == null ? "" : Text.iconToken(ability.icon()),
                "cost", result.cost(),
                "souls", result.soulsAfter(),
                "souls_before", result.soulsBefore(),
                "required", Math.max(settings.minimumSouls(), 1) + result.cost(),
                "time", Numbers.duration(result.cooldownRemainingMillis())
        };
        switch (result.status()) {
            case SUCCESS -> {
                send(sender, "reroll.success", placeholders);
                scoreboards.updateAll();
            }
            case ELIMINATED -> send(sender, "reroll.eliminated", placeholders);
            case INSUFFICIENT_SOULS -> send(sender, "reroll.insufficient", placeholders);
            case COOLDOWN -> send(sender, "reroll.cooldown", placeholders);
            case NO_ALTERNATIVE -> send(sender, "reroll.no-alternative", placeholders);
        }
    }

    private void withdraw(CommandSender sender, String[] args) {
        if (!require(sender, "souls.withdraw")) {
            return;
        }
        if (!(sender instanceof Player player)) {
            send(sender, "players-only");
            return;
        }
        if (args.length != 2) {
            send(sender, "usage.withdraw");
            return;
        }
        Integer amount = parseWholeNumber(args[1]);
        if (amount == null) {
            send(sender, "invalid-number", "input", args[1]);
            return;
        }
        if (amount <= 0) {
            send(sender, "withdraw.positive");
            return;
        }

        souls.ensureProfile(player.getUniqueId(), player.getName());
        WithdrawResult result = souls.withdraw(player.getUniqueId(), amount);
        Settings settings = config.settings();
        Object[] placeholders = {
                "amount", result.withdrawn(),
                "requested", result.requested(),
                "souls", result.soulsAfter(),
                "souls_before", result.soulsBefore(),
                "required", result.requiredRemaining(),
                "max", settings.withdraw().maxAmount(),
                "icon", Text.iconToken("shard")
        };
        switch (result.status()) {
            case SUCCESS -> {
                int dropped = shards.give(player, result.withdrawn());
                send(sender, "withdraw.success", placeholders);
                if (dropped > 0) {
                    send(sender, "withdraw.dropped", "amount", dropped);
                }
                scoreboards.updateAll();
            }
            case ELIMINATED -> send(sender, "withdraw.eliminated", placeholders);
            case ABOVE_MAXIMUM -> send(sender, "withdraw.above-max", placeholders);
            case INSUFFICIENT_SOULS -> send(sender, "withdraw.insufficient", placeholders);
        }
    }

    private void giveSouls(CommandSender sender, String[] args) {
        if (!require(sender, "souls.give")) {
            return;
        }
        if (args.length != 3) {
            send(sender, "usage.give");
            return;
        }
        PlayerProfile profile = souls.profileByName(args[1]).orElse(null);
        if (profile == null) {
            send(sender, "unknown-player", "input", args[1]);
            return;
        }
        Integer amount = parseWholeNumber(args[2]);
        if (amount == null) {
            send(sender, "invalid-number", "input", args[2]);
            return;
        }
        if (amount <= 0) {
            send(sender, "give.positive");
            return;
        }

        SoulService.GiveResult result = souls.give(profile.getUuid(), amount);
        Settings settings = config.settings();
        if (result.added() <= 0) {
            send(sender, "give.none", "player", profile.getName(), "max", settings.maximumSouls());
            return;
        }

        Object[] placeholders = {
                "player", profile.getName(),
                "amount", result.added(),
                "souls", result.soulsAfter(),
                "max", settings.maximumSouls()
        };
        boolean capped = result.added() < result.requested();
        send(sender, capped ? "give.capped" : "give.success", placeholders);

        Player online = plugin.getServer().getPlayer(profile.getUuid());
        if (online != null) {
            send(online, "give.target", placeholders);
        }
        if (profile.isEliminated()) {
            send(sender, "set.eliminated-note", "player", profile.getName());
        }
        scoreboards.updateAll();
    }

    private void setSouls(CommandSender sender, String[] args) {
        if (!require(sender, "souls.set")) {
            return;
        }
        if (args.length != 3) {
            send(sender, "usage.set");
            return;
        }
        PlayerProfile profile = souls.profileByName(args[1]).orElse(null);
        if (profile == null) {
            send(sender, "unknown-player", "input", args[1]);
            return;
        }
        Integer amount = parseWholeNumber(args[2]);
        if (amount == null) {
            send(sender, "invalid-number", "input", args[2]);
            return;
        }
        Settings settings = config.settings();
        if (amount < settings.minimumSouls() || amount > settings.maximumSouls()) {
            send(sender, "set.out-of-range", "min", settings.minimumSouls(), "max", settings.maximumSouls());
            return;
        }

        SoulService.SetResult result = souls.set(profile.getUuid(), amount);
        Object[] placeholders = {
                "player", profile.getName(),
                "souls", result.soulsAfter()
        };
        send(sender, "set.success", placeholders);

        Player online = plugin.getServer().getPlayer(profile.getUuid());
        if (online != null) {
            send(online, "set.target", placeholders);
        }

        if (result.becameEliminated()) {
            if (online != null) {
                elimination.eliminate(online, null, true);
            } else {
                elimination.announceOfflineElimination(profile, null);
            }
        } else if (result.stillEliminated()) {
            send(sender, "set.eliminated-note", "player", profile.getName());
        }
        scoreboards.updateAll();
    }

    private void revive(CommandSender sender, String[] args) {
        if (!require(sender, "souls.revive")) {
            return;
        }
        if (args.length != 2) {
            send(sender, "usage.revive");
            return;
        }
        PlayerProfile profile = souls.profileByName(args[1]).orElse(null);
        if (profile == null) {
            send(sender, "unknown-player", "input", args[1]);
            return;
        }
        if (!profile.isEliminated()) {
            send(sender, "revive.not-eliminated", "player", profile.getName());
            return;
        }

        SoulService.ReviveResult result = souls.revive(profile.getUuid());
        if (!result.success()) {
            send(sender, "revive.not-eliminated", "player", profile.getName());
            return;
        }

        send(sender, "revive.success", "player", profile.getName(), "souls", profile.getSouls());
        elimination.revive(profile);
        scoreboards.updateAll();
    }

    private void reload(CommandSender sender) {
        if (!require(sender, "souls.reload")) {
            return;
        }
        try {
            plugin.reloadSettings();
        } catch (ConfigException e) {
            send(sender, "reload.failure", "reason", e.getMessage());
            return;
        }
        Settings settings = config.settings();
        String cooldown = settings.pairCooldownSeconds() <= 0
                ? "disabled"
                : settings.pairCooldownSeconds() + "s";
        send(sender, "reload.success",
                "players", souls.playerCount(),
                "cooldown", cooldown);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            for (String sub : SUBCOMMANDS) {
                if (sub.startsWith(prefix) && canUse(sender, sub)) {
                    completions.add(sub);
                }
            }
            return completions;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("top")) {
            completeTop(sender, args, completions);
            return completions;
        }
        if (sub.equals("withdraw")) {
            completeWithdraw(sender, args, completions);
            return completions;
        }

        if (args.length == 2) {
            String permission = switch (sub) {
                case "check" -> "souls.check";
                case "give" -> "souls.give";
                case "set" -> "souls.set";
                case "revive" -> "souls.revive";
                default -> null;
            };
            if (permission != null && sender.hasPermission(permission)) {
                addMatching(completions, souls.profileNames(), args[1]);
            }
        }
        return completions;
    }

    private void completeWithdraw(CommandSender sender, String[] args, List<String> completions) {
        if (!sender.hasPermission("souls.withdraw") || !(sender instanceof Player player) || args.length != 2) {
            return;
        }
        Settings settings = config.settings();
        PlayerProfile profile = souls.profile(player.getUniqueId()).orElse(null);
        if (profile == null) {
            return;
        }
        int remaining = Math.max(settings.minimumSouls(), settings.withdraw().minimumRemaining());
        int available = Math.min(settings.withdraw().maxAmount(), profile.getSouls() - remaining);
        if (available <= 0) {
            return;
        }
        for (String option : List.of("1", "16", String.valueOf(available))) {
            if (option.startsWith(args[1]) && !completions.contains(option)) {
                completions.add(option);
            }
        }
    }

    private void completeTop(CommandSender sender, String[] args, List<String> completions) {
        if (!sender.hasPermission("souls.top")) {
            return;
        }
        if (args.length == 2) {
            addMatching(completions, List.of("chat"), args[1]);
            int guiPages = Math.max(1, (souls.leaderboard().size() + LeaderboardGui.PAGE_SIZE - 1) / LeaderboardGui.PAGE_SIZE);
            for (int page = 1; page <= guiPages; page++) {
                addMatching(completions, List.of(String.valueOf(page)), args[1]);
            }
        } else if (args.length == 3 && args[1].equalsIgnoreCase("chat")) {
            int size = Math.max(1, config.settings().leaderboard().chatSize());
            int chatPages = Math.max(1, (souls.leaderboard().size() + size - 1) / size);
            for (int page = 1; page <= chatPages; page++) {
                addMatching(completions, List.of(String.valueOf(page)), args[2]);
            }
        }
    }

    private boolean canUse(CommandSender sender, String sub) {
        return switch (sub) {
            case "top" -> sender.hasPermission("souls.top");
            case "check" -> sender.hasPermission("souls.check");
            case "ability" -> sender.hasPermission("souls.ability");
            case "reroll" -> sender.hasPermission("souls.reroll");
            case "withdraw" -> sender.hasPermission("souls.withdraw");
            case "give" -> sender.hasPermission("souls.give");
            case "set" -> sender.hasPermission("souls.set");
            case "revive" -> sender.hasPermission("souls.revive");
            case "reload" -> sender.hasPermission("souls.reload");
            case "help" -> sender.hasPermission("souls.use");
            default -> false;
        };
    }

    private static void addMatching(List<String> completions, List<String> options, String typed) {
        String prefix = typed.toLowerCase(Locale.ROOT);
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                completions.add(option);
            }
        }
    }

    private boolean require(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }
        send(sender, "no-permission");
        return false;
    }

    private static Integer parseWholeNumber(String raw) {
        try {
            return Integer.valueOf(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void send(CommandSender sender, String key, Object... placeholders) {
        sender.sendMessage(Text.component(config.messages().prefixed(key, placeholders)));
    }

    private void sendRaw(CommandSender sender, String key, Object... placeholders) {
        sender.sendMessage(Text.component(config.messages().raw(key, placeholders)));
    }
}
