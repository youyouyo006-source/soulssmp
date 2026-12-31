package dev.souls.smp.service;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Tiny HTTP server for the resource pack embedded in the jar. It only answers
 * GET and HEAD on the pack path and returns 404 for everything else.
 */
public final class ResourcePackServer {
    public static final String PACK_PATH = "/souls-pack.zip";

    private final HttpServer server;
    private final ExecutorService executor;
    private final int port;
    private volatile byte[] pack;
    private volatile boolean stopped;

    public ResourcePackServer(String bindAddress, int port, byte[] pack) throws IOException {
        this.pack = pack.clone();
        InetSocketAddress address = bindAddress == null || bindAddress.isBlank()
                ? new InetSocketAddress(port)
                : new InetSocketAddress(bindAddress.trim(), port);
        this.server = HttpServer.create(address, 0);
        this.port = server.getAddress().getPort();
        AtomicInteger threadNumber = new AtomicInteger(1);
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "SOULS-ResourcePack-" + threadNumber.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/", this::handle);
    }

    public void start() {
        server.start();
    }

    public int port() {
        return port;
    }

    public void updatePack(byte[] pack) {
        this.pack = pack.clone();
    }

    public void stop() {
        if (stopped) {
            return;
        }
        stopped = true;
        server.stop(0);
        executor.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            if (!PACK_PATH.equals(path)) {
                respondText(exchange, 404, "Not found");
                return;
            }
            String method = exchange.getRequestMethod();
            if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
                exchange.getResponseHeaders().set("Allow", "GET, HEAD");
                respondText(exchange, 405, "Method not allowed");
                return;
            }

            byte[] body = pack;
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            if ("HEAD".equalsIgnoreCase(method)) {
                exchange.getResponseHeaders().set("Content-Length", String.valueOf(body.length));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        } finally {
            exchange.close();
        }
    }

    private static void respondText(HttpExchange exchange, int status, String message) throws IOException {
        byte[] body = message.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
