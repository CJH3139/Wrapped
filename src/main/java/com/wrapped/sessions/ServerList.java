package com.wrapped.sessions;

import com.wrapped.store.Nbt;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.IDN;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class ServerList {
    public static final int DEFAULT_PORT = 25565;
    static final long MAX_FILE = Nbt.MAX_FILE;
    private static final String LAST_SERVER = "lastServer:";

    public record Entry(String host, int port) {
    }

    private ServerList() {
    }

    public static List<Entry> read(Path gameDir) {
        Set<Entry> out = new LinkedHashSet<>();
        for (String name : List.of("servers.dat", "servers.dat_old")) {
            for (String address : addresses(gameDir.resolve(name))) {
                parse(address).ifPresent(out::add);
            }
        }
        lastServer(gameDir.resolve("options.txt")).flatMap(ServerList::parse).ifPresent(out::add);
        return List.copyOf(out);
    }

    public static Optional<Entry> parse(String address) {
        String a = address == null ? "" : address.trim();
        String host = a;
        String port = null;
        if (a.startsWith("[")) {
            int close = a.indexOf(']');
            if (close < 0) {
                return Optional.empty();
            }
            host = a.substring(1, close);
            String rest = a.substring(close + 1);
            if (rest.startsWith(":")) {
                port = rest.substring(1);
            }
        } else if (a.indexOf(':') >= 0 && a.indexOf(':') == a.lastIndexOf(':')) {
            host = a.substring(0, a.indexOf(':'));
            port = a.substring(a.indexOf(':') + 1);
        }
        String normalized = HostNormalizer.normalize(ascii(host));
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Entry(normalized, port(port)));
    }

    private static String ascii(String host) {
        try {
            return IDN.toASCII(host.trim());
        } catch (IllegalArgumentException e) {
            return host;
        }
    }

    private static int port(String s) {
        if (s == null) {
            return DEFAULT_PORT;
        }
        try {
            int p = Integer.parseInt(s.trim());
            return p > 0 && p <= 65535 ? p : DEFAULT_PORT;
        } catch (NumberFormatException e) {
            return DEFAULT_PORT;
        }
    }

    private static Optional<String> lastServer(Path options) {
        try {
            if (!Files.isRegularFile(options) || Files.size(options) > MAX_FILE) {
                return Optional.empty();
            }
            for (String line : Files.readAllLines(options, StandardCharsets.UTF_8)) {
                if (line.startsWith(LAST_SERVER)) {
                    return Optional.of(line.substring(LAST_SERVER.length())).filter(s -> !s.isBlank());
                }
            }
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    static List<String> addresses(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_FILE) {
                return List.of();
            }
            try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
                return addresses(in);
            }
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    static List<String> addresses(InputStream stream) throws IOException {
        DataInputStream in = new DataInputStream(stream);
        List<String> out = new ArrayList<>();
        if (in.readByte() != 10) {
            return out;
        }
        in.readUTF();
        while (true) {
            byte type = in.readByte();
            if (type == 0) {
                return out;
            }
            String name = in.readUTF();
            if (type == 9 && name.equals("servers")) {
                byte element = in.readByte();
                int size = in.readInt();
                for (int i = 0; i < size; i++) {
                    if (element == 10) {
                        server(in, out);
                    } else {
                        Nbt.skip(in, element, 1);
                    }
                }
            } else {
                Nbt.skip(in, type, 1);
            }
        }
    }

    private static void server(DataInputStream in, List<String> out) throws IOException {
        while (true) {
            byte type = in.readByte();
            if (type == 0) {
                return;
            }
            String name = in.readUTF();
            if (type == 8 && name.equals("ip")) {
                out.add(in.readUTF());
            } else {
                Nbt.skip(in, type, 2);
            }
        }
    }
}
