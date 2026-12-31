package dev.souls.smp.command;

import java.util.List;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings.AbilityDefinition;
import dev.souls.smp.service.AbilityService;
import dev.souls.smp.service.AbilityService.ActivationResult;
import dev.souls.smp.util.Numbers;
import dev.souls.smp.util.Text;

public final class AbilityCommand implements CommandExecutor, TabCompleter {
    private final ConfigManager config;
    private final AbilityService abilities;

    public AbilityCommand(ConfigManager config, AbilityService abilities) {
        this.config = config;
        this.abilities = abilities;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            send(sender, "players-only");
            return true;
        }
        if (args.length != 0) {
            send(sender, "usage.ability");
            return true;
        }
        use(player);
        return true;
    }

    /**
     * Shared by /ability and /souls ability.
     */
    public void use(Player player) {
        if (!player.hasPermission("souls.ability")) {
            send(player, "no-permission");
            return;
        }
        ActivationResult result = abilities.activate(player);
        AbilityDefinition ability = result.ability();
        Object[] placeholders = {
                "ability", ability == null ? "&7None" : ability.name(),
                "icon", ability == null ? "" : Text.iconToken(ability.icon()),
                "weapon", ability == null ? "weapon" : ability.weapon().displayName(),
                "time", Numbers.duration(result.remainingMillis())
        };
        switch (result.status()) {
            case SUCCESS -> send(player, "ability.success", placeholders);
            case ELIMINATED -> send(player, "ability.eliminated", placeholders);
            case NO_ABILITY -> send(player, "ability.no-ability", placeholders);
            case WRONG_WEAPON -> send(player, "ability.wrong-weapon", placeholders);
            case COOLDOWN -> send(player, "ability.cooldown", placeholders);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }

    private void send(CommandSender sender, String key, Object... placeholders) {
        sender.sendMessage(Text.component(config.messages().prefixed(key, placeholders)));
    }
}
