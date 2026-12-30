package dev.souls.smp.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings;
import dev.souls.smp.config.Settings.Announcement;
import dev.souls.smp.config.Settings.Audience;
import dev.souls.smp.util.Text;
import net.kyori.adventure.text.Component;

/**
 * Sends multi-frame action bar announcements. Broadcasts are queued so two
 * announcements triggered by the same kill do not overwrite each other's
 * frames, and each one keeps the recipients it started with.
 */
public final class AnnouncementService {
    private final Plugin plugin;
    private final ConfigManager config;
    private final Deque<Broadcast> queue = new ArrayDeque<>();
    private Broadcast current;

    public AnnouncementService(Plugin plugin, ConfigManager config) {
        this.plugin = plugin;
        this.config = config;
    }

    public void kill(Location origin, String killer, String victim, int amount, int killerSouls, int victimSouls) {
        Map<String, Object> placeholders = new HashMap<>();
        placeholders.put("killer", killer);
        placeholders.put("victim", victim);
        placeholders.put("amount", amount);
        placeholders.put("killer_souls", killerSouls);
        placeholders.put("victim_souls", victimSouls);
        announce(config.settings().announcements().kill(), origin, placeholders);
    }

    public void elimination(Location origin, String victim, String killer) {
        Map<String, Object> placeholders = new HashMap<>();
        placeholders.put("victim", victim);
        if (killer != null) {
            placeholders.put("killer", killer);
        }
        announce(config.settings().announcements().elimination(), origin, placeholders);
    }

    public void revive(Location origin, String player, int souls) {
        Map<String, Object> placeholders = new HashMap<>();
        placeholders.put("player", player);
        placeholders.put("souls", souls);
        announce(config.settings().announcements().revive(), origin, placeholders);
    }

    public void announce(Announcement announcement, Location origin, Map<String, ?> placeholders) {
        if (!announcement.enabled() || announcement.frames().isEmpty()) {
            return;
        }
        List<Player> recipients = recipients(announcement, origin);
        if (recipients.isEmpty()) {
            return;
        }
        List<String> frames = new ArrayList<>(announcement.frames().size());
        for (String frame : announcement.frames()) {
            frames.add(Text.apply(frame, placeholders));
        }
        queue.addLast(new Broadcast(frames, recipients, announcement.intervalTicks()));
        startNext();
    }

    public void shutdown() {
        queue.clear();
        Broadcast running = current;
        current = null;
        if (running != null) {
            running.cancel();
        }
    }

    private void startNext() {
        if (current != null) {
            return;
        }
        Broadcast next = queue.pollFirst();
        if (next == null) {
            return;
        }
        current = next;
        try {
            next.start();
        } catch (RuntimeException e) {
            current = null;
            plugin.getLogger().warning("Could not schedule an announcement: " + e.getMessage());
            startNext();
        }
    }

    private void finished(Broadcast broadcast) {
        if (current == broadcast) {
            current = null;
        }
        startNext();
    }

    private List<Player> recipients(Announcement announcement, Location origin) {
        List<Player> online = new ArrayList<>(plugin.getServer().getOnlinePlayers());
        Audience audience = announcement.audience();
        if (audience == Audience.SERVER || origin == null || origin.getWorld() == null) {
            return online;
        }

        World world = origin.getWorld();
        if (audience == Audience.WORLD) {
            online.removeIf(player -> !player.getWorld().equals(world));
            return online;
        }

        double radiusSquared = announcement.nearbyRadius() * announcement.nearbyRadius();
        online.removeIf(player -> !player.getWorld().equals(world)
                || player.getLocation().distanceSquared(origin) > radiusSquared);
        return online;
    }

    private final class Broadcast implements Runnable {
        private final List<String> frames;
        private final List<Player> recipients;
        private final int intervalTicks;
        private int nextFrame;
        private BukkitTask task;

        private Broadcast(List<String> frames, List<Player> recipients, int intervalTicks) {
            this.frames = frames;
            this.recipients = List.copyOf(recipients);
            this.intervalTicks = intervalTicks;
        }

        private void start() {
            task = plugin.getServer().getScheduler().runTaskTimer(plugin, this, 0L, intervalTicks);
        }

        @Override
        public void run() {
            if (nextFrame >= frames.size()) {
                finish();
                return;
            }
            Component line = Text.component(frames.get(nextFrame++));
            for (Player player : recipients) {
                if (player.isOnline()) {
                    player.sendActionBar(line);
                }
            }
            if (nextFrame >= frames.size()) {
                finish();
            }
        }

        private void finish() {
            if (task != null) {
                task.cancel();
            }
            AnnouncementService.this.finished(this);
        }

        private void cancel() {
            if (task != null) {
                task.cancel();
            }
        }
    }
}
