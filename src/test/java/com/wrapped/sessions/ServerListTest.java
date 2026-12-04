package com.wrapped.sessions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerListTest {
    @TempDir
    Path dir;

    private static Optional<ServerList.Entry> entry(String host, int port) {
        return Optional.of(new ServerList.Entry(host, port));
    }

    @Test
    void parsesAddressesLikeTheClient() {
        assertEquals(entry("play.example.com", 25565), ServerList.parse("Play.Example.com"));
        assertEquals(entry("play.example.com", 25570), ServerList.parse(" play.example.com:25570 "));
        assertEquals(entry("play.example.com", 25565), ServerList.parse("play.example.com."));
        assertEquals(entry("::1", 25566), ServerList.parse("[::1]:25566"));
        assertEquals(entry("2001:db8::1", 25565), ServerList.parse("2001:db8::1"));
        assertEquals(entry("xn--mnchen-3ya.de", 25565), ServerList.parse("münchen.de"));
        assertEquals(entry("a.net", 25565), ServerList.parse("a.net:notaport"));
        assertEquals(Optional.empty(), ServerList.parse("  "));
        assertEquals(Optional.empty(), ServerList.parse("[::1"));
    }

    private static byte[] serversDat(String... ips) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(10);
        out.writeUTF("");
        out.writeByte(3);
        out.writeUTF("DataVersion");
        out.writeInt(4000);
        out.writeByte(9);
        out.writeUTF("servers");
        out.writeByte(10);
        out.writeInt(ips.length);
        for (String ip : ips) {
            out.writeByte(8);
            out.writeUTF("name");
            out.writeUTF("Minecraft Server");
            out.writeByte(7);
            out.writeUTF("icon");
            out.writeInt(3);
            out.write(new byte[] {1, 2, 3});
            out.writeByte(10);
            out.writeUTF("nested");
            out.writeByte(12);
            out.writeUTF("longs");
            out.writeInt(2);
            out.writeLong(1);
            out.writeLong(2);
            out.writeByte(0);
            out.writeByte(8);
            out.writeUTF("ip");
            out.writeUTF(ip);
            out.writeByte(1);
            out.writeUTF("hidden");
            out.writeByte(0);
            out.writeByte(0);
        }
        out.writeByte(0);
        return bytes.toByteArray();
    }

    @Test
    void readsIpsFromServersDat() throws IOException {
        assertEquals(List.of("semisurvivalcraft.com", "1.2.3.4:25570"),
                ServerList.addresses(new ByteArrayInputStream(serversDat("semisurvivalcraft.com", "1.2.3.4:25570"))));
    }

    @Test
    void readMergesServerListBackupAndLastDirectConnect() throws IOException {
        Files.write(dir.resolve("servers.dat"), serversDat("a.net", "b.net:25570"));
        Files.write(dir.resolve("servers.dat_old"), serversDat("a.net", "old.net"));
        Files.writeString(dir.resolve("options.txt"), "version:3465\nlastServer:direct.net\n", StandardCharsets.UTF_8);
        assertEquals(List.of(new ServerList.Entry("a.net", 25565), new ServerList.Entry("b.net", 25570),
                new ServerList.Entry("old.net", 25565), new ServerList.Entry("direct.net", 25565)), ServerList.read(dir));
    }

    @Test
    void missingOrBrokenFilesGiveNothing() throws IOException {
        assertTrue(ServerList.read(dir).isEmpty());
        Files.write(dir.resolve("servers.dat"), new byte[] {10, 0, 0, 9, 0});
        Files.writeString(dir.resolve("options.txt"), "lastServer:\n", StandardCharsets.UTF_8);
        assertTrue(ServerList.read(dir).isEmpty());
    }
}
