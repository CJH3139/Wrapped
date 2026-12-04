package com.wrapped.server.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class PackServer {
    private final int requestedPort;
    private final Pack pack;
    private final String path;
    private HttpServer server;
    private ExecutorService executor;

    public PackServer(int port, Pack pack) {
        this.requestedPort = port;
        this.pack = pack;
        this.path = "/wrapped-" + pack.sha1Hex() + ".zip";
    }

    public void start() throws IOException {
        if (server != null) {
            throw new IllegalStateException("already started");
        }
        setPropertyIfUnset("sun.net.httpserver.maxReqTime", "30");
        setPropertyIfUnset("sun.net.httpserver.maxRspTime", "30");
        server = HttpServer.create(new InetSocketAddress("0.0.0.0", requestedPort), 0);
        executor = new ThreadPoolExecutor(4, 4, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(32),
                new ThreadPoolExecutor.DiscardPolicy());
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            executor.shutdown();
            server = null;
        }
    }

    private static void setPropertyIfUnset(String key, String value) {
        if (System.getProperty(key) == null) {
            System.setProperty(key, value);
        }
    }

    public int port() {
        if (server == null) {
            throw new IllegalStateException("not running");
        }
        return server.getAddress().getPort();
    }

    public String url(String host) {
        return "http://" + host + ":" + port() + path;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!exchange.getRequestURI().getPath().equals(path)) {
                exchange.sendResponseHeaders(404, -1);
            } else if (!exchange.getRequestMethod().equals("GET")) {
                exchange.sendResponseHeaders(405, -1);
            } else {
                exchange.getResponseHeaders().set("Content-Type", "application/zip");
                exchange.sendResponseHeaders(200, pack.zip().length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(pack.zip());
                }
            }
        }
    }
}
