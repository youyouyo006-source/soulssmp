package dev.souls.smp.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;

class ResourcePackServerTest {
    @Test
    void servesPackBytesWithNoStoreAndRejectsOtherPaths() throws Exception {
        byte[] pack = "PK\u0003\u0004 fake pack".getBytes(StandardCharsets.ISO_8859_1);
        ResourcePackServer server = new ResourcePackServer("127.0.0.1", 0, pack);
        server.start();
        try {
            assertTrue(server.port() > 0);
            HttpClient client = HttpClient.newHttpClient();
            URI base = URI.create("http://127.0.0.1:" + server.port());

            HttpResponse<byte[]> get = client.send(
                    HttpRequest.newBuilder(base.resolve("/souls-pack.zip")).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, get.statusCode());
            assertArrayEquals(pack, get.body());
            assertEquals("application/zip", get.headers().firstValue("content-type").orElse(""));
            assertEquals("no-store", get.headers().firstValue("cache-control").orElse(""));
            assertEquals("nosniff", get.headers().firstValue("x-content-type-options").orElse(""));

            HttpResponse<Void> head = client.send(
                    HttpRequest.newBuilder(base.resolve("/souls-pack.zip?x=1"))
                            .method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.discarding());
            assertEquals(200, head.statusCode());
            assertEquals(String.valueOf(pack.length), head.headers().firstValue("content-length").orElse(""));

            HttpResponse<String> missing = client.send(
                    HttpRequest.newBuilder(base.resolve("/other.zip")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, missing.statusCode());

            HttpResponse<String> post = client.send(
                    HttpRequest.newBuilder(base.resolve("/souls-pack.zip"))
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(405, post.statusCode());
            assertEquals("GET, HEAD", post.headers().firstValue("allow").orElse(""));

            byte[] updated = "updated".getBytes(StandardCharsets.UTF_8);
            server.updatePack(updated);
            HttpResponse<byte[]> after = client.send(
                    HttpRequest.newBuilder(base.resolve("/souls-pack.zip")).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, after.statusCode());
            assertArrayEquals(updated, after.body());
        } finally {
            server.stop();
            server.stop();
        }
    }

    @Test
    void packUrlFormatsHostsAndIpv6() {
        assertEquals("http://mc.example.com:8123/souls-pack.zip", ResourcePackService.packUrl("mc.example.com", 8123));
        assertEquals("http://127.0.0.1:8123/souls-pack.zip", ResourcePackService.packUrl("  ", 8123));
        assertEquals("http://[2001:db8::1]:8123/souls-pack.zip", ResourcePackService.packUrl("2001:db8::1", 8123));
        assertEquals("http://[2001:db8::1]:8123/souls-pack.zip", ResourcePackService.packUrl("[2001:db8::1]", 8123));
    }

    @Test
    void sha1MatchesTheKnownTestVector() {
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d",
                ResourcePackService.sha1Hex("abc".getBytes(StandardCharsets.US_ASCII)));
        assertEquals(20, ResourcePackService.sha1Bytes(new byte[0]).length);
    }

    @Test
    void bundledPackContainsTheIconsAndShardAssets() throws Exception {
        try (InputStream in = ResourcePackServerTest.class.getClassLoader()
                .getResourceAsStream(ResourcePackService.RESOURCE_NAME)) {
            assertNotNull(in, "souls-resourcepack.zip should be embedded in the jar resources");
            Set<String> entries = new HashSet<>();
            try (ZipInputStream zip = new ZipInputStream(in)) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    entries.add(entry.getName());
                }
            }
            assertTrue(entries.contains("pack.mcmeta"));
            assertTrue(entries.contains("pack.png"));
            assertTrue(entries.contains("assets/souls/font/icons.json"));
            assertTrue(entries.contains("assets/souls/textures/font/icons.png"));
            assertTrue(entries.contains("assets/souls/items/soul_shard.json"));
            assertTrue(entries.contains("assets/souls/models/item/soul_shard.json"));
            assertTrue(entries.contains("assets/souls/textures/item/soul_shard.png"));
        }
    }
}
