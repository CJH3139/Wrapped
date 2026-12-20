package com.wrapped.logs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class LogParserTest {
    private static List<LogEvent> one(String line) {
        return LogParser.parse(List.of(line));
    }

    @Test
    void userSet() {
        assertEquals(List.of(new LogEvent.UserSet(LocalTime.of(23, 27, 16), "iCJH")),
                one("[23:27:16] [Render thread/INFO]: Setting user: iCJH"));
    }

    @Test
    void serverConnect() {
        assertEquals(List.of(new LogEvent.ServerConnect(LocalTime.of(23, 27, 54), "minehut.com", 25565)),
                one("[23:27:54] [Render thread/INFO]: Connecting to minehut.com, 25565"));
    }

    @Test
    void voiceServerIgnored() {
        assertTrue(one("[23:27:36] [feather-scheduler-0/INFO]: Connecting to voice server...").isEmpty());
    }

    @Test
    void worldJoin() {
        assertEquals(List.of(new LogEvent.WorldJoin(LocalTime.of(0, 7, 51), "iCJH")),
                one("[00:07:51] [Server thread/INFO]: iCJH[local:E:02b6151a] logged in with entity id 11302 at (-0.5, -60.0, 8.5)"));
    }

    @Test
    void transferDisconnectIsFlagged() {
        LocalTime t = LocalTime.of(22, 33, 26);
        assertEquals(List.of(new LogEvent.Leave(t, true)),
                one("[22:33:26] [Render thread/WARN]: Client disconnected with reason: Transferred to another server"));
        assertEquals(List.of(new LogEvent.Leave(t, true)),
                one("[22:33:26] [Render thread/WARN]: Client disconnected with reason: An einen anderen Server übertragen"));
        assertEquals(List.of(new LogEvent.Leave(t, false)),
                one("[22:33:26] [Render thread/WARN]: Client disconnected with reason: Timed out"));
        assertEquals(List.of(new LogEvent.Leave(t, false)),
                one("[22:33:26] [Render thread/WARN]: Client disconnected with reason: Transferred to another server, bye"));
    }

    @Test
    void leaveVariants() {
        LocalTime t = LocalTime.of(12, 0, 0);
        assertEquals(List.of(new LogEvent.Leave(t)), one("[12:00:00] [Render thread/INFO]: Client disconnected with reason: Disconnected"));
        assertEquals(List.of(new LogEvent.Leave(t)), one("[12:00:00] [Server thread/INFO]: Stopping singleplayer server as player logged out"));
        assertEquals(List.of(new LogEvent.Leave(t, false, "iCJH")), one("[12:00:00] [Server thread/INFO]: iCJH lost connection: Disconnected"));
        assertTrue(one("[12:00:00] [Netty Epoll Server IO #1/INFO]: iCJH lost connection: Disconnected").isEmpty());
    }

    @Test
    void gameStop() {
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(13, 44, 25))),
                one("[13:44:25] [Render thread/INFO]: Stopping!"));
    }

    @Test
    void chat() {
        assertEquals(List.of(new LogEvent.Chat(LocalTime.of(23, 50, 35), "[25\u2042] MINER iCJH: me")),
                one("[23:50:35] [Render thread/INFO]: [System] [CHAT] [25\u2042] MINER iCJH: me"));
    }

    @Test
    void couldNotConnectIsLeave() {
        assertEquals(List.of(new LogEvent.Leave(LocalTime.of(18, 45, 4))),
                one("[18:45:04] [Server Connector #9/ERROR]: Couldn't connect to server"));
        assertTrue(one("[18:45:04] [Render thread/INFO]: Couldn't connect to server").isEmpty());
    }

    @Test
    void brokenPrefixIgnored() {
        assertTrue(one("[00:00:05] [Render thread/WARN[00:00:05] [Render thread/INFO]: [System] [CHAT] hi").isEmpty());
        assertTrue(one("[0a:00:05] [Render thread/INFO]: Stopping!").isEmpty());
        assertTrue(one("[00:00:05] [Render thread/INFO]:").isEmpty());
    }

    @Test
    void chatMentioningJoinOrConnectStaysChat() {
        assertEquals(List.of(new LogEvent.Chat(LocalTime.of(1, 2, 3), "<Bob> Connecting to x, 1")),
                one("[01:02:03] [Render thread/INFO]: [CHAT] <Bob> Connecting to x, 1"));
        assertEquals(List.of(new LogEvent.Chat(LocalTime.of(1, 2, 3), "<Bob> logged in with entity id")),
                one("[01:02:03] [Render thread/INFO]: [CHAT] <Bob> logged in with entity id"));
    }

    @Test
    void streamingTracksFirstAndLastTime() {
        LogParser.Lines lines = new LogParser.Lines();
        assertTrue(lines.firstTime().isEmpty());
        lines.accept("noise");
        lines.accept("[23:59:58] [Render thread/INFO]: a");
        lines.accept("[00:00:01] [Render thread/INFO]: b");
        lines.accept("tail");
        assertEquals(LocalTime.of(23, 59, 58), lines.firstTime().orElseThrow());
        assertEquals(LocalTime.of(0, 0, 1), lines.lastTime().orElseThrow());
    }

    @Test
    void nonMatchingIgnored() {
        assertTrue(one("garbage line").isEmpty());
    }

    @Test
    void lastTime() {
        assertEquals(LocalTime.of(0, 7, 51), LogParser.lastTime(List.of(
                "[23:27:16] [Render thread/INFO]: x", "[00:07:51] [Server thread/INFO]: y", "tail")).orElseThrow());
        assertTrue(LogParser.lastTime(List.of("nothing")).isEmpty());
    }

    @Test
    void wrappedsOwnLeaveLineEndsASessionOnOldVersions() {
        assertEquals(List.of(new LogEvent.Leave(LocalTime.of(12, 0))),
                one("[12:00:00] [Render thread/INFO]: " + LogParser.MOD_LEFT));
    }

    @Test
    void forge1122LoggerBracketRealLines() {
        assertEquals(List.of(new LogEvent.UserSet(LocalTime.of(20, 55, 0), "hrenovka_051")),
                one("[20:55:00] [Client thread/INFO] [net.minecraft.client.Minecraft]: Setting user: hrenovka_051"));
        assertEquals(List.of(new LogEvent.WorldJoin(LocalTime.of(20, 56, 38), "hrenovka_051")),
                one("[20:56:38] [Server thread/INFO] [net.minecraft.server.management.PlayerList]: hrenovka_051[local:E:33635759] logged in with entity id 182 at (1407.287710827965, 65.0, -4753.703870596532)"));
        assertEquals(List.of(new LogEvent.Chat(LocalTime.of(20, 56, 52), "Local game hosted on port 51247")),
                one("[20:56:52] [Client thread/INFO] [net.minecraft.client.gui.GuiNewChat]: [CHAT] Local game hosted on port 51247"));
        assertEquals(List.of(new LogEvent.Leave(LocalTime.of(21, 6, 54), false, "hrenovka_051")),
                one("[21:06:54] [Server thread/INFO] [net.minecraft.network.NetHandlerPlayServer]: hrenovka_051 lost connection: Disconnected"));
        assertEquals(List.of(new LogEvent.Leave(LocalTime.of(21, 6, 54))),
                one("[21:06:54] [Server thread/INFO] [net.minecraft.network.NetHandlerPlayServer]: Stopping singleplayer server as player logged out"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(23, 55, 0))),
                one("[23:55:00] [Client thread/INFO] [net.minecraft.client.Minecraft]: Stopping!"));
    }

    @Test
    void forge1122RedactedConnectLineBehavesLikeItsVanillaTwin() {
        assertTrue(one("[21:39:25] [main/INFO] [net.minecraft.client.multiplayer.GuiConnecting]: Connecting to * SERBER IP *, 25565").isEmpty());
        assertTrue(one("[21:39:25] [main/INFO]: Connecting to * SERBER IP *, 25565").isEmpty());
    }

    @Test
    void forge1122ConnectBuiltFromPattern() {
        assertEquals(List.of(new LogEvent.ServerConnect(LocalTime.of(21, 39, 25), "mc.hypixel.net", 25565)),
                one("[21:39:25] [main/INFO] [net.minecraft.client.multiplayer.GuiConnecting]: Connecting to mc.hypixel.net, 25565"));
    }

    @Test
    void forge1165DatedRealLines() {
        assertEquals(List.of(new LogEvent.UserSet(LocalTime.of(21, 28, 7), "Garyzan")),
                one("[03Jun2021 21:28:07.875] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Setting user: Garyzan"));
        assertEquals(List.of(new LogEvent.ServerConnect(LocalTime.of(21, 29, 25), "109.230.238.141", 2000)),
                one("[03Jun2021 21:29:25.992] [Render thread/INFO] [net.minecraft.client.gui.screen.ConnectingScreen/]: Connecting to 109.230.238.141, 2000"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(21, 30, 43))),
                one("[03Jun2021 21:30:43.955] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!"));
        assertEquals(List.of(new LogEvent.Leave(LocalTime.of(10, 15, 18), false, "I_AM_TALLOS")),
                one("[31Dec2020 10:15:18.661] [Server thread/INFO] [net.minecraft.network.play.ServerPlayNetHandler/]: I_AM_TALLOS lost connection: Disconnected"));
    }

    @Test
    void forge119DatedRealLines() {
        assertEquals(List.of(new LogEvent.UserSet(LocalTime.of(22, 10, 6), "IPocketI")),
                one("[28Feb2023 22:10:06.010] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Setting user: IPocketI"));
        assertEquals(List.of(new LogEvent.ServerConnect(LocalTime.of(22, 12, 38), "2620:9b::1921:cb26", 2905)),
                one("[28Feb2023 22:12:38.699] [Render thread/INFO] [net.minecraft.client.gui.screens.ConnectScreen/]: Connecting to 2620:9b::1921:cb26, 2905"));
        assertEquals(List.of(new LogEvent.Chat(LocalTime.of(22, 14, 57), "Set own game mode to Creative Mode")),
                one("[28Feb2023 22:14:57.997] [Render thread/INFO] [net.minecraft.client.gui.components.ChatComponent/]: [System] [CHAT] Set own game mode to Creative Mode"));
        assertEquals(List.of(new LogEvent.WorldJoin(LocalTime.of(17, 32, 46), "Sellular")),
                one("[18Mar2023 17:32:46.579] [Server thread/INFO] [net.minecraft.server.players.PlayerList/]: Sellular[local:E:b3a509fe] logged in with entity id 186 at (-24.5, 64.0, -75.5)"));
        assertEquals(List.of(new LogEvent.Leave(LocalTime.of(9, 36, 13), false, "GloriousEvil")),
                one("[25Jan2023 09:36:13.979] [Server thread/INFO] [net.minecraft.server.network.ServerGamePacketListenerImpl/]: GloriousEvil lost connection: Timed out"));
    }

    @Test
    void neoForge1211DatedRealLines() {
        assertEquals(List.of(new LogEvent.UserSet(LocalTime.of(20, 18, 53), "C3PO251")),
                one("[20Apr2026 20:18:53.550] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Setting user: C3PO251"));
        assertEquals(List.of(new LogEvent.WorldJoin(LocalTime.of(20, 19, 14), "C3PO251")),
                one("[20Apr2026 20:19:14.206] [Server thread/INFO] [net.minecraft.server.players.PlayerList/]: C3PO251[local:E:bcf93b3b] logged in with entity id 27 at (-5.5, 81.0, -3.5)"));
        assertEquals(List.of(new LogEvent.Leave(LocalTime.of(20, 19, 37), false, "C3PO251")),
                one("[20Apr2026 20:19:37.051] [Server thread/INFO] [net.minecraft.server.network.ServerGamePacketListenerImpl/]: C3PO251 lost connection: Disconnected"));
        assertEquals(List.of(new LogEvent.Leave(LocalTime.of(20, 19, 37))),
                one("[20Apr2026 20:19:37.058] [Server thread/INFO] [net.minecraft.server.network.ServerCommonPacketListenerImpl/]: Stopping singleplayer server as player logged out"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(20, 19, 40))),
                one("[20Apr2026 20:19:40.386] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!"));
        assertEquals(List.of(new LogEvent.Chat(LocalTime.of(23, 31, 35), "Unknown or incomplete command, see below for error")),
                one("[03May2026 23:31:35.404] [Render thread/INFO] [net.minecraft.client.gui.components.ChatComponent/]: [System] [CHAT] Unknown or incomplete command, see below for error"));
    }

    @Test
    void consoleShapeRealLines() {
        assertEquals(List.of(new LogEvent.ServerConnect(LocalTime.of(23, 14, 12), "<REDACTED_SERVER_IP>", 25565)),
                one("[23:14:12] [Render thread/INFO] [minecraft/ConnectScreen]: Connecting to <REDACTED_SERVER_IP>, 25565"));
        assertEquals(List.of(new LogEvent.WorldJoin(LocalTime.of(19, 44, 41), "_MorningSage_")),
                one("[19:44:41] [Server thread/INFO] [minecraft/PlayerList]: _MorningSage_[local:E:818c3e60] logged in with entity id 2 at (...)"));
        assertEquals(List.of(new LogEvent.Leave(LocalTime.of(19, 44, 50))),
                one("[19:44:50] [Server thread/INFO] [minecraft/ServerPlayNetHandler]: Stopping singleplayer server as player logged out"));
        assertEquals(List.of(new LogEvent.Leave(LocalTime.of(20, 12, 10), false, "RamdomNumber")),
                one("[20:12:10] [Server thread/INFO] [minecraft/ServerGamePacketListenerImpl]: RamdomNumber lost connection: Disconnected"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(20, 12, 13))),
                one("[20:12:13] [Render thread/INFO] [minecraft/Minecraft]: Stopping!"));
    }

    @Test
    void consoleShapeUserAndChatBuiltFromPattern() {
        assertEquals(List.of(new LogEvent.UserSet(LocalTime.of(20, 0, 1), "Noir__01")),
                one("[20:00:01] [Render thread/INFO] [minecraft/Minecraft]: Setting user: Noir__01"));
        assertEquals(List.of(new LogEvent.Chat(LocalTime.of(20, 0, 2), "<Noir__01> hi")),
                one("[20:00:02] [Render thread/INFO] [minecraft/ChatComponent]: [System] [CHAT] <Noir__01> hi"));
    }

    @Test
    void datedTimeOfDayDropsMillisecondsWithoutRounding() {
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(20, 18, 39))),
                one("[26Nov2024 20:18:39.563] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(23, 59, 59))),
                one("[26Nov2024 23:59:59.999] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(12, 34, 56))),
                one("[12:34:56.999] [Render thread/INFO]: Stopping!"));
    }

    @Test
    void lowercaseAndNonAsciiMonthTokensParse() {
        assertEquals(List.of(new LogEvent.UserSet(LocalTime.of(19, 53, 57), "_Baconz")),
                one("[28jun2021 19:53:57.760] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Setting user: _Baconz"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(10, 11, 12))),
                one("[256月2023 10:11:12.131] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(10, 11, 12))),
                one("[14févr.2024 10:11:12.131] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!"));
    }

    @Test
    void sixteenCharacterDateTokenParses() {
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(1, 2, 3))),
                one("[1234567890123456 01:02:03.004] [Render thread/INFO] [x/]: Stopping!"));
    }

    @Test
    void emptyMarkerAndLoggersWithSpacesOrColonsParse() {
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(20, 18, 39))),
                one("[26Nov2024 20:18:39.563] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(12, 0, 0))),
                one("[12:00:00] [Client thread/INFO] [Apotheosis : Core]: Stopping!"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(12, 0, 0))),
                one("[12:00:00] [Client thread/INFO] [AE2:C]: Stopping!"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(20, 18, 39))),
                one("[26Nov2024 20:18:39.563] [Render thread/INFO] [Quark ASM/MARKER]: Stopping!"));
    }

    @Test
    void redirectedOutputIsNotAnEventButKeepsTime() {
        List<String> redirected = List.of(
                "[20:54:53] [main/INFO] [STDOUT]: [optifine.OptiFineForgeTweaker:dbg:56]: OptiFineForgeTweaker: acceptOptions",
                "[03Jun2021 21:28:13.434] [modloading-worker-15/INFO] [STDOUT/]: [wayoftime.bloodmagic.structures.DungeonRoomLoader:loadDungeons:69]: # schematics: 5",
                "[28jun2021 19:53:58.792] [Render thread/INFO] [STDERR/]: [net.minecraft.client.GameSettings:loadOfOptions:2543]: java.lang.IllegalArgumentException: Unknown key name: 46",
                "[12:00:01] [main/INFO] [STDERR]: [com.example.Mod:log:1]: oops",
                "[12:00:02] [Render thread/INFO] [STDOUT]: [CHAT] <Bob> hi",
                "[26Nov2024 12:00:03.000] [Render thread/INFO] [STDOUT/]: [com.example.Mod:log:1]: [System] [CHAT] <Bob> hi",
                "[12:00:04] [Render thread/INFO] [STDOUT/]: Setting user: Bob",
                "[26Nov2024 12:00:05.000] [Render thread/INFO] [STDERR]: [com.example.Mod:log:1]: Setting user: Bob");
        for (String line : redirected) {
            LogParser.Lines lines = new LogParser.Lines();
            assertNull(lines.accept(line), line);
            assertTrue(lines.lastTime().isPresent(), line);
            assertTrue(LogParser.lastTime(List.of(line)).isPresent(), line);
        }
        LogParser.Lines lines = new LogParser.Lines();
        lines.accept("[12:00:00] [Render thread/INFO]: Setting user: iCJH");
        lines.accept("[26Nov2024 12:00:05.000] [Render thread/INFO] [STDOUT/]: Setting user: Bob");
        assertEquals(LocalTime.of(12, 0, 0), lines.firstTime().orElseThrow());
        assertEquals(LocalTime.of(12, 0, 5), lines.lastTime().orElseThrow());
    }

    @Test
    void gluedDoubleTimeBracketIsRejected() {
        LogParser.Lines lines = new LogParser.Lines();
        assertNotNull(lines.accept("[10:57:20] [Render thread/INFO]: Stopping!"));
        assertNull(lines.accept("[10:57:26] [10:57:28] [Render thread/INFO]: [CHAT] <Bob> invented text"));
        assertEquals(LocalTime.of(10, 57, 20), lines.lastTime().orElseThrow());
        assertTrue(LogParser.lastTime(List.of("[10:57:26] [10:57:28] [Render thread/INFO]: [CHAT] <Bob> invented text")).isEmpty());
        assertTrue(one("[10:57:26] [10:57:28] [Render thread/INFO]: Stopping!").isEmpty());
    }

    @Test
    void loggerShapeNeedsThreadWithExactLevel() {
        List<String> rejected = List.of(
                "[26Nov2024 20:18:39.563] [main] [net.minecraft.client.Minecraft/]: Stopping!",
                "[12:34:56] [Client thread/Info] [FML]: x");
        for (String line : rejected) {
            LogParser.Lines lines = new LogParser.Lines();
            assertNull(lines.accept(line), line);
            assertTrue(lines.lastTime().isEmpty(), line);
            assertTrue(lines.firstTime().isEmpty(), line);
        }
    }

    @Test
    void loggerShapeAcceptsEachLevel() {
        for (String level : List.of("INFO", "WARN", "ERROR", "DEBUG", "FATAL", "TRACE")) {
            assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(12, 34, 56))),
                    one("[12:34:56] [Client thread/" + level + "] [net.minecraft.client.Minecraft]: Stopping!"), level);
        }
    }

    @Test
    void vanillaShapeThreadWithoutSlashStillCounts() {
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(12, 34, 56))),
                one("[12:34:56] [weird thread]: Stopping!"));
    }

    @Test
    void emptyLoggerBracketProducesItsEvent() {
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(12, 0, 0))),
                one("[12:00:00] [Client thread/INFO] []: Stopping!"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(20, 18, 39))),
                one("[26Nov2024 20:18:39.563] [Render thread/INFO] []: Stopping!"));
    }

    @Test
    void stdoutLoggerWithModMarkerIsNotAnEventButKeepsTime() {
        LogParser.Lines lines = new LogParser.Lines();
        assertNull(lines.accept("[26Nov2024 20:18:39.563] [Render thread/INFO] [STDOUT/modid]: Setting user: Bob"));
        assertEquals(LocalTime.of(20, 18, 39), lines.lastTime().orElseThrow());
        assertNull(lines.accept("[20:18:40] [Client thread/INFO] [STDOUT/lycanitesmobs]: [CHAT] <Bob> hi"));
        assertEquals(LocalTime.of(20, 18, 40), lines.lastTime().orElseThrow());
    }

    @Test
    void loggerNamesThatOnlyStartLikeStdoutStillProduceEvents() {
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(12, 0, 0))),
                one("[12:00:00] [Client thread/INFO] [STDOUTX]: Stopping!"));
        assertEquals(List.of(new LogEvent.GameStop(LocalTime.of(12, 0, 0))),
                one("[12:00:00] [Client thread/INFO] [stdout/]: Stopping!"));
    }

    @Test
    void newShapeRejectionsStayRejected() {
        List<String> rejected = List.of(
                "[26Nov2024 20:18:39.563] [main/INFO] [a] [b]: x",
                "[26 Nov2024 20:18:39.563] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!",
                "[12345678901234567 20:18:39.563] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!",
                "[12:34:56.7] [Render thread/INFO]: Stopping!",
                "[12:34:56.7] [Render thread/INFO] [x]: Stopping!",
                "[26Nov2024 20:18:39.56] [Render thread/INFO] [x/]: Stopping!",
                "[26Nov2024 20:18:39.5634] [Render thread/INFO] [x/]: Stopping!",
                "[ 20:18:39.563] [Render thread/INFO] [x/]: Stopping!",
                "[26Nov[26Nov2024 20:18:39.563] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!",
                "[12:3[26Nov2024 20:18:39.563] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!",
                "[26Nov2024 2a:18:39.563] [Render thread/INFO] [x/]: Stopping!",
                "[12:34:56] [main/INFO] [logger] no colon",
                "[12:34:56] [main/INFO] [logger]:",
                "[12:34:56] [main/INFO] [logger",
                "[26Nov2024 20:18:39.563] [main/INFO]",
                "\tat net.minecraft.client.Minecraft.run(Minecraft.java:1234) ~[?:?]",
                "Caused by: java.lang.IllegalStateException: [12:34:56] [main/INFO]: Stopping!",
                "",
                "[12:34:56] [a]:");
        for (String line : rejected) {
            LogParser.Lines lines = new LogParser.Lines();
            assertNull(lines.accept(line), line);
            assertTrue(lines.firstTime().isEmpty(), line);
            assertTrue(lines.lastTime().isEmpty(), line);
            assertTrue(LogParser.lastTime(List.of(line)).isEmpty(), line);
        }
    }

    @Test
    void vanillaShapeEventsArePinned() {
        List<String> lines = List.of(
                "[23:27:16] [Render thread/INFO]: Setting user: iCJH",
                "[23:27:54] [Render thread/INFO]: Connecting to minehut.com, 25565",
                "[23:27:36] [feather-scheduler-0/INFO]: Connecting to voice server...",
                "[00:07:51] [Server thread/INFO]: iCJH[local:E:02b6151a] logged in with entity id 11302 at (-0.5, -60.0, 8.5)",
                "[22:33:26] [Render thread/WARN]: Client disconnected with reason: Transferred to another server",
                "[12:00:00] [Server thread/INFO]: iCJH lost connection: Disconnected",
                "[12:00:00] [Netty Epoll Server IO #1/INFO]: iCJH lost connection: Disconnected",
                "[13:44:25] [Render thread/INFO]: Stopping!",
                "[23:50:35] [Render thread/INFO]: [System] [CHAT] [25⁂] MINER iCJH: me",
                "[18:45:04] [Server Connector #9/ERROR]: Couldn't connect to server",
                "[18:45:04] [Render thread/INFO]: Couldn't connect to server",
                "[01:02:03] [Render thread/INFO]: [CHAT] <Bob> Connecting to x, 1",
                "[12:00:00] [Server thread/INFO]: Stopping singleplayer server as player logged out",
                "[18:09:31] [Render thread/INFO]: Setting user: Im_Cup",
                "[15:41:19] [server thread/INFO]: ComixsYT[local:E:1f728514] logged in with entity id 354 at (-5.784126269666417, 71.0, 31.35788434154",
                "[17:11:55] [main/INFO]: [CHAT] Unknown or incomplete command, see below for error",
                "[29:61:75] [a/INFO]: Stopping!",
                "[12:00:00] [x [STDOUT]/INFO]: Setting user: no",
                "[12:00:00] [x [y/INFO]: Stopping!",
                "[12:00:00] [a]: ",
                "[00:00:05] [Render thread/WARN[00:00:05] [Render thread/INFO]: [System] [CHAT] hi",
                "[0a:00:05] [Render thread/INFO]: Stopping!",
                "[00:00:05] [Render thread/INFO]:");
        assertEquals(List.of(
                new LogEvent.UserSet(LocalTime.of(23, 27, 16), "iCJH"),
                new LogEvent.ServerConnect(LocalTime.of(23, 27, 54), "minehut.com", 25565),
                new LogEvent.WorldJoin(LocalTime.of(0, 7, 51), "iCJH"),
                new LogEvent.Leave(LocalTime.of(22, 33, 26), true),
                new LogEvent.Leave(LocalTime.of(12, 0), false, "iCJH"),
                new LogEvent.GameStop(LocalTime.of(13, 44, 25)),
                new LogEvent.Chat(LocalTime.of(23, 50, 35), "[25⁂] MINER iCJH: me"),
                new LogEvent.Leave(LocalTime.of(18, 45, 4)),
                new LogEvent.Chat(LocalTime.of(1, 2, 3), "<Bob> Connecting to x, 1"),
                new LogEvent.Leave(LocalTime.of(12, 0)),
                new LogEvent.UserSet(LocalTime.of(18, 9, 31), "Im_Cup"),
                new LogEvent.WorldJoin(LocalTime.of(15, 41, 19), "ComixsYT"),
                new LogEvent.Chat(LocalTime.of(17, 11, 55), "Unknown or incomplete command, see below for error"),
                new LogEvent.GameStop(LocalTime.of(23, 59, 59)),
                new LogEvent.GameStop(LocalTime.of(12, 0))),
                LogParser.parse(lines));
    }
}
