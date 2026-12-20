package com.wrapped.logs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.wrapped.sessions.Session;
import com.wrapped.stats.FileRecord;
import com.wrapped.stats.FileRecords;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class ForgeLogsTest {
    private static final List<String> NEOFORGE_1211_MIXED = List.of(
            "[20:18:45] [main/INFO]: ModLauncher running: args [--username, C3PO251, --version, neoforge-21.1.227, --gameDir, C:\\User...",
            "[20Apr2026 20:18:53.550] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Setting user: C3PO251",
            "[20Apr2026 20:19:14.206] [Server thread/INFO] [net.minecraft.server.players.PlayerList/]: C3PO251[local:E:bcf93b3b] logged in with entity id 27 at (-5.5, 81.0, -3.5)",
            "[20Apr2026 20:19:37.051] [Server thread/INFO] [net.minecraft.server.network.ServerGamePacketListenerImpl/]: C3PO251 lost connection: Disconnected",
            "[20Apr2026 20:19:37.058] [Server thread/INFO] [net.minecraft.server.network.ServerCommonPacketListenerImpl/]: Stopping singleplayer server as player logged out",
            "[20Apr2026 20:19:40.386] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!");

    @Test
    void neoForge1211FileMixingVanillaThenDatedLinesGivesOneEventList() {
        assertEquals(List.of(
                new LogEvent.UserSet(LocalTime.of(20, 18, 53), "C3PO251"),
                new LogEvent.WorldJoin(LocalTime.of(20, 19, 14), "C3PO251"),
                new LogEvent.Leave(LocalTime.of(20, 19, 37), false, "C3PO251"),
                new LogEvent.Leave(LocalTime.of(20, 19, 37)),
                new LogEvent.GameStop(LocalTime.of(20, 19, 40))),
                LogParser.parse(NEOFORGE_1211_MIXED));
        assertEquals(LocalTime.of(20, 19, 40), LogParser.lastTime(NEOFORGE_1211_MIXED).orElseThrow());
        LogParser.Lines lines = new LogParser.Lines();
        NEOFORGE_1211_MIXED.forEach(lines::accept);
        assertEquals(LocalTime.of(20, 18, 45), lines.firstTime().orElseThrow());
        assertEquals(LocalTime.of(20, 19, 40), lines.lastTime().orElseThrow());
    }

    @Test
    void neoForge1211MixedFileBuildsTheWorldSession() {
        FileRecord r = FileRecords.parse("latest.log", true, "f", LocalDate.of(2026, 4, 20), NEOFORGE_1211_MIXED);
        assertEquals(List.of(new Session("C3PO251", Session.Target.world(),
                LocalDateTime.of(2026, 4, 20, 20, 19, 14), LocalDateTime.of(2026, 4, 20, 20, 19, 37))), r.sessions());
    }

    @Test
    void datedFileCrossingMidnightMatchesVanillaShape() {
        List<String> vanilla = List.of(
                "[23:50:00] [Render thread/INFO]: Setting user: iCJH",
                "[23:55:00] [Render thread/INFO]: Connecting to mc.example.net, 25565",
                "[00:10:00] [Render thread/INFO]: [CHAT] <iCJH> past midnight",
                "[00:20:00] [Render thread/WARN]: Client disconnected with reason: Disconnected",
                "[00:21:00] [Server thread/INFO]: iCJH[local:E:0a1b2c3d] logged in with entity id 5 at (0.5, 64.0, 0.5)",
                "[00:40:00] [Server thread/INFO]: Stopping singleplayer server as player logged out",
                "[00:41:00] [Render thread/INFO]: Stopping!");
        List<String> dated = List.of(
                "[14Dec2026 23:50:00.100] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Setting user: iCJH",
                "[14Dec2026 23:55:00.200] [Render thread/INFO] [net.minecraft.client.gui.screens.ConnectScreen/]: Connecting to mc.example.net, 25565",
                "[15Dec2026 00:10:00.300] [Render thread/INFO] [net.minecraft.client.gui.components.ChatComponent/]: [CHAT] <iCJH> past midnight",
                "[15Dec2026 00:20:00.400] [Render thread/WARN] [net.minecraft.client.multiplayer.ClientPacketListener/]: Client disconnected with reason: Disconnected",
                "[15Dec2026 00:21:00.500] [Server thread/INFO] [net.minecraft.server.players.PlayerList/]: iCJH[local:E:0a1b2c3d] logged in with entity id 5 at (0.5, 64.0, 0.5)",
                "[15Dec2026 00:40:00.600] [Server thread/INFO] [net.minecraft.server.network.ServerCommonPacketListenerImpl/]: Stopping singleplayer server as player logged out",
                "[15Dec2026 00:41:00.700] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!");
        LocalDate day = LocalDate.of(2026, 12, 14);
        FileRecord v = FileRecords.parse("2026-12-14-1.log.gz", false, "v", day, vanilla);
        FileRecord d = FileRecords.parse("2026-12-14-2.log.gz", false, "d", day, dated);
        assertEquals(List.of(
                new Session("iCJH", Session.Target.server("mc.example.net"),
                        LocalDateTime.of(2026, 12, 14, 23, 55), LocalDateTime.of(2026, 12, 15, 0, 20), false, 25565),
                new Session("iCJH", Session.Target.world(),
                        LocalDateTime.of(2026, 12, 15, 0, 21), LocalDateTime.of(2026, 12, 15, 0, 40))), v.sessions());
        assertEquals(v.sessions(), d.sessions());
        assertEquals(v.chat(), d.chat());
        assertEquals(v.edges(), d.edges());
    }

    @Test
    void samePlayInVanillaAndDatedShapeGivesEqualRecords() {
        List<String> vanilla = List.of(
                "[18:00:00] [main/INFO]: ModLauncher running: args [--username, iCJH]",
                "[18:00:05] [Render thread/INFO]: Setting user: iCJH",
                "[18:01:00] [Render thread/INFO]: Connecting to mc.example.net, 25565",
                "[18:02:00] [Render thread/INFO]: [CHAT] <iCJH> hello there friends",
                "[18:03:00] [Render thread/INFO]: [System] [CHAT] iCJH was slain by Zombie",
                "[18:30:00] [Render thread/WARN]: Client disconnected with reason: Disconnected",
                "[18:31:00] [Server thread/INFO]: iCJH[local:E:0a1b2c3d] logged in with entity id 5 at (0.5, 64.0, 0.5)",
                "[18:32:00] [Render thread/INFO]: [CHAT] <iCJH> single player now",
                "[18:40:00] [Server thread/INFO]: iCJH lost connection: Disconnected",
                "[18:40:00] [Server thread/INFO]: Stopping singleplayer server as player logged out",
                "[18:41:00] [Render thread/INFO]: Connecting to play.other.org, 25570",
                "[18:59:59] [Render thread/INFO]: Stopping!");
        List<String> dated = List.of(
                "[14Dec2026 18:00:00.120] [main/INFO] [cpw.mods.modlauncher.Launcher/MODLAUNCHER]: ModLauncher running: args [--username, iCJH]",
                "[14Dec2026 18:00:05.999] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Setting user: iCJH",
                "[14Dec2026 18:01:00.000] [Render thread/INFO] [net.minecraft.client.gui.screens.ConnectScreen/]: Connecting to mc.example.net, 25565",
                "[14Dec2026 18:01:30.500] [modloading-worker-1/INFO] [STDOUT/]: [com.example.Mod:log:1]: [CHAT] <iCJH> not real chat",
                "[14Dec2026 18:02:00.001] [Render thread/INFO] [net.minecraft.client.gui.components.ChatComponent/]: [CHAT] <iCJH> hello there friends",
                "\tat com.example.Mod.run(Mod.java:1)",
                "[14Dec2026 18:03:00.002] [Render thread/INFO] [net.minecraft.client.gui.components.ChatComponent/]: [System] [CHAT] iCJH was slain by Zombie",
                "[14Dec2026 18:30:00.003] [Render thread/WARN] [net.minecraft.client.multiplayer.ClientPacketListener/]: Client disconnected with reason: Disconnected",
                "[14Dec2026 18:31:00.004] [Server thread/INFO] [net.minecraft.server.players.PlayerList/]: iCJH[local:E:0a1b2c3d] logged in with entity id 5 at (0.5, 64.0, 0.5)",
                "[14Dec2026 18:32:00.005] [Render thread/INFO] [net.minecraft.client.gui.components.ChatComponent/]: [CHAT] <iCJH> single player now",
                "[14Dec2026 18:40:00.006] [Server thread/INFO] [net.minecraft.server.network.ServerGamePacketListenerImpl/]: iCJH lost connection: Disconnected",
                "[14Dec2026 18:40:00.007] [Server thread/INFO] [net.minecraft.server.network.ServerCommonPacketListenerImpl/]: Stopping singleplayer server as player logged out",
                "[14Dec2026 18:41:00.008] [Render thread/INFO] [net.minecraft.client.gui.screens.ConnectScreen/]: Connecting to play.other.org, 25570",
                "[14Dec2026 18:59:59.999] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!");
        LocalDate day = LocalDate.of(2026, 12, 14);
        FileRecord v = FileRecords.parse("2026-12-14-1.log.gz", false, "v", day, vanilla);
        FileRecord d = FileRecords.parse("2026-12-14-2.log.gz", false, "d", day, dated);
        assertEquals(3, v.sessions().size());
        assertFalse(v.chat().isEmpty());
        assertEquals(v.sessions(), d.sessions());
        assertEquals(v.chat(), d.chat());
        assertEquals(v.edges(), d.edges());
        assertEquals(v.date(), d.date());
        assertEquals(v.latest(), d.latest());
    }
}
