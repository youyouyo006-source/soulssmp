package dev.souls.smp.hook;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.OfflinePlayer;

import dev.souls.smp.SoulsPlugin;
import dev.souls.smp.config.Settings;
import dev.souls.smp.data.PlayerProfile;
import dev.souls.smp.service.SoulService;
import dev.souls.smp.util.Numbers;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;

public final class PlaceholderApiHook extends PlaceholderExpansion implements PluginHook {
    private static final Pattern TOP = Pattern.compile("top_(\\d+)_(name|souls|uuid)");

    private final SoulsPlugin plugin;
    private boolean registered;

    public PlaceholderApiHook(SoulsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "souls";
    }

    @Override
    public String getAuthor() {
        return "SOULS";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public void enable() {
        if (!super.register()) {
            throw new IllegalStateException("PlaceholderAPI rejected the souls expansion");
        }
        registered = true;
    }

    @Override
    public void disable() {
        if (registered) {
            super.unregister();
            registered = false;
        }
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (params == null || params.isEmpty()) {
            return null;
        }
        String key = params.toLowerCase(Locale.ROOT);
        SoulService souls = plugin.getSoulService();
        Settings settings = plugin.getConfigManager().settings();

        switch (key) {
            case "max":
                return String.valueOf(settings.maximumSouls());
            case "min":
                return String.valueOf(settings.minimumSouls());
            case "souls":
                return String.valueOf(profileOf(player, souls).map(PlayerProfile::getSouls).orElse(0));
            case "rank":
                return String.valueOf(rankOf(player, souls));
            case "eliminated":
                return String.valueOf(profileOf(player, souls).map(PlayerProfile::isEliminated).orElse(false));
            case "damage_bonus":
                return Numbers.decimal(settings.damageBonus(profileOf(player, souls).map(PlayerProfile::getSouls).orElse(0)));
            case "status":
                return profileOf(player, souls)
                        .map(profile -> plugin.getConfigManager().messages().raw(
                                profile.isEliminated() ? "gui.status-eliminated" : "gui.status-active"))
                        .orElse("Unknown");
            default:
                break;
        }

        Matcher matcher = TOP.matcher(key);
        if (!matcher.matches()) {
            return null;
        }
        int position;
        try {
            position = Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return "";
        }
        List<PlayerProfile> top = souls.leaderboard();
        if (position < 1 || position > top.size()) {
            return "";
        }
        PlayerProfile entry = top.get(position - 1);
        return switch (matcher.group(2)) {
            case "name" -> entry.getName();
            case "souls" -> String.valueOf(entry.getSouls());
            case "uuid" -> entry.getUuid().toString();
            default -> "";
        };
    }

    private static java.util.Optional<PlayerProfile> profileOf(OfflinePlayer player, SoulService souls) {
        if (player == null) {
            return java.util.Optional.empty();
        }
        UUID uuid = player.getUniqueId();
        return souls.profile(uuid);
    }

    private static int rankOf(OfflinePlayer player, SoulService souls) {
        if (player == null) {
            return 0;
        }
        return profileOf(player, souls).map(profile -> souls.rankOf(profile.getUuid())).orElse(0);
    }
}
