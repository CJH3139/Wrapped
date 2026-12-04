package com.wrapped.server.pack;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class PackServerTest {
    @Test
    void serverServesZipAnd404() throws Exception {
        Pack pack = PackBuilder.build(Optional.empty());
        PackServer server = new PackServer(0, pack);
        server.start();
        try {
            HttpClient client = HttpClient.newHttpClient();
            String url = server.url("127.0.0.1");
            assertEquals("http://127.0.0.1:" + server.port() + "/wrapped-" + pack.sha1Hex() + ".zip", url);
            HttpResponse<byte[]> ok = client.send(HttpRequest.newBuilder(URI.create(url)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, ok.statusCode());
            assertEquals("application/zip", ok.headers().firstValue("Content-Type").orElseThrow());
            assertArrayEquals(pack.zip(), ok.body());

            HttpResponse<byte[]> missing = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/other.zip")).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(404, missing.statusCode());

            HttpResponse<byte[]> post = client.send(HttpRequest.newBuilder(URI.create(url))
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(405, post.statusCode());
        } finally {
            server.stop();
        }
    }

    @Test
    void stalledClientDoesNotBlockOthers() throws Exception {
        Pack pack = PackBuilder.build(Optional.empty());
        PackServer server = new PackServer(0, pack);
        server.start();
        try (Socket stalled = new Socket(InetAddress.getLoopbackAddress(), server.port())) {
            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<byte[]> ok = client.send(
                    HttpRequest.newBuilder(URI.create(server.url("127.0.0.1")))
                            .timeout(java.time.Duration.ofSeconds(2)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertArrayEquals(pack.zip(), ok.body());
        } finally {
            server.stop();
        }
    }

    @Test
    void notRunningThrowsAndDoubleStartRejected() throws Exception {
        PackServer server = new PackServer(0, PackBuilder.build(Optional.empty()));
        assertThrows(IllegalStateException.class, server::port);
        assertThrows(IllegalStateException.class, () -> server.url("h"));
        server.start();
        try {
            assertThrows(IllegalStateException.class, server::start);
        } finally {
            server.stop();
        }
        assertThrows(IllegalStateException.class, server::port);
    }
}
