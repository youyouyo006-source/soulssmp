package dev.souls.smp.service;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import dev.souls.smp.config.ConfigManager;
import dev.souls.smp.config.Settings.ResourcePackSettings;
import dev.souls.smp.util.Text;
import net.kyori.adventure.text.Component;

/**
 * Serves and sends the resource pack that is embedded in the plugin jar.
 * Either the built-in HTTP server or a configured public URL is used.
 */
public final class ResourcePackService {
    public static final String RESOURCE_NAME = "souls-resourcepack.zip";

    private final Plugin plugin;
    private final ConfigManager config;

    private byte[] pack;
    private byte[] sha1;
    private String sha1Hex = "";
    private ResourcePackServer server;
    private String activeBind;
    private int activePort;

    public ResourcePackService(Plugin plugin, ConfigManager config) {
        this.plugin = plugin;
        this.config = config;
    }

    /**
     * Re-reads the bundled pack, starts or stops the HTTP server as needed and
     * sends the pack to everyone already online.
     */
    public synchronized void reload() {
        loadPack();
        ResourcePackSettings settings = config.settings().resourcePack();
        boolean useBuiltIn = settings.enabled() && pack != null && settings.publicUrl().isEmpty();
        if (!useBuiltIn) {
            stopServer();
        } else if (server != null && activePort == settings.port() && activeBind.equals(settings.bindAddress())) {
            server.updatePack(pack);
        } else {
            stopServer();
            ResourcePackServer started = null;
            try {
                started = new ResourcePackServer(settings.bindAddress(), settings.port(), pack);
                started.start();
                server = started;
                activeBind = settings.bindAddress();
                activePort = settings.port();
                plugin.getLogger().info("Serving the bundled resource pack at http://" + settings.bindAddress()
                        + ":" + started.port() + ResourcePackServer.PACK_PATH + " (SHA-1 " + sha1Hex + ")");
            } catch (IOException | RuntimeException e) {
                if (started != null) {
                    started.stop();
                }
                plugin.getLogger().warning("Could not start the resource pack server on "
                        + settings.bindAddress() + ":" + settings.port() + ": " + e.getMessage());
            }
        }

        if (!settings.enabled()) {
            plugin.getLogger().info("Bundled resource pack is disabled in config.yml.");
            return;
        }
        if (pack == null) {
            plugin.getLogger().warning("Bundled resource pack " + RESOURCE_NAME
                    + " is missing from the jar; resource pack sending is skipped.");
            return;
        }
        if (!settings.publicUrl().isEmpty()) {
            plugin.getLogger().info("Sending resource pack from resource-pack.public-url " + settings.publicUrl()
                    + " (SHA-1 " + sha1Hex + ")");
        }
        for (Player player : new ArrayList<>(plugin.getServer().getOnlinePlayers())) {
            send(player);
        }
    }

    /**
     * Sends the pack on the next tick. Join events fire before the player is
     * fully ready to receive resource pack packets on some server software.
     */
    public void sendLater(Player player) {
        if (!plugin.isEnabled()) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                send(player);
            }
        });
    }

    public void send(Player player) {
        if (player == null) {
            return;
        }
        String url;
        byte[] hash;
        Component prompt;
        boolean force;
        synchronized (this) {
            if (pack == null || sha1 == null) {
                return;
            }
            ResourcePackSettings settings = config.settings().resourcePack();
            if (!settings.enabled()) {
                return;
            }
            url = resolveUrl(player, settings);
            if (url == null) {
                return;
            }
            hash = sha1;
            prompt = Text.component(settings.prompt());
            force = settings.force();
        }
        if (player.isOnline()) {
            player.setResourcePack(url, hash, prompt, force);
        }
    }

    public synchronized void stop() {
        stopServer();
    }

    private String resolveUrl(Player player, ResourcePackSettings settings) {
        if (!settings.publicUrl().isEmpty()) {
            return settings.publicUrl();
        }
        if (server == null) {
            return null;
        }
        String host = settings.publicHost();
        if (host.isBlank()) {
            host = virtualHost(player);
        }
        return packUrl(host, server.port());
    }

    private static String virtualHost(Player player) {
        InetSocketAddress virtual = player.getVirtualHost();
        if (virtual != null && virtual.getHostString() != null && !virtual.getHostString().isBlank()) {
            return virtual.getHostString();
        }
        InetSocketAddress address = player.getAddress();
        if (address != null && address.getHostString() != null && !address.getHostString().isBlank()) {
            return address.getHostString();
        }
        return "127.0.0.1";
    }

    private void loadPack() {
        try (InputStream in = plugin.getResource(RESOURCE_NAME)) {
            if (in == null) {
                pack = null;
                sha1 = null;
                sha1Hex = "";
                return;
            }
            byte[] data = in.readAllBytes();
            if (data.length == 0) {
                pack = null;
                sha1 = null;
                sha1Hex = "";
                return;
            }
            pack = data;
            sha1 = sha1Bytes(data);
            sha1Hex = HexFormat.of().formatHex(sha1);
        } catch (IOException e) {
            pack = null;
            sha1 = null;
            sha1Hex = "";
            plugin.getLogger().warning("Could not read the bundled resource pack: " + e.getMessage());
        }
    }

    private void stopServer() {
        if (server != null) {
            server.stop();
            server = null;
            activeBind = null;
            activePort = 0;
        }
    }

    public static String packUrl(String host, int port) {
        String cleaned = host == null ? "" : host.trim();
        if (cleaned.isEmpty()) {
            cleaned = "127.0.0.1";
        }
        if (cleaned.startsWith("[") && cleaned.endsWith("]")) {
            cleaned = cleaned.substring(1, cleaned.length() - 1);
        }
        String authority = cleaned.contains(":") ? "[" + cleaned + "]" : cleaned;
        return "http://" + authority + ":" + port + ResourcePackServer.PACK_PATH;
    }

    public static byte[] sha1Bytes(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is required by the Java runtime", e);
        }
    }

    public static String sha1Hex(byte[] data) {
        return HexFormat.of().formatHex(sha1Bytes(data));
    }
}
