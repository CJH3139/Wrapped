package com.wrapped.server.data;

import static com.wrapped.server.data.LogLine.Kind.CHAT;
import static com.wrapped.server.data.LogLine.Kind.JOIN;
import static com.wrapped.server.data.LogLine.Kind.LEAVE;
import static com.wrapped.server.data.LogLine.Kind.LOGOUT;
import static com.wrapped.server.data.LogLine.Kind.START;
import static com.wrapped.server.data.LogLine.Kind.STOP;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ServerLogParserTest {
    @Test
    void vanillaAndPaperPrefixesParseTheSame() {
        var d = LocalDate.of(2026, 3, 4);
        var v = ServerLogParser.parse(d, List.of("[12:34:56] [Server thread/INFO]: Steve[/127.0.0.1:5555] logged in with entity id 12 at (1.0, 64.0, 2.0)"));
        var p = ServerLogParser.parse(d, List.of("[12:34:56 INFO]: Steve[/127.0.0.1:5555] logged in with entity id 12 at (1.0, 64.0, 2.0)"));
        assertEquals(v, p);
        assertEquals(new LogLine(LocalDateTime.of(2026, 3, 4, 12, 34, 56), LogLine.Kind.LOGIN, "Steve", null, null), v.get(0));
    }

    @Test
    void uuidLine() {
        var l = ServerLogParser.parse(LocalDate.of(2026, 1, 1), List.of("[00:00:01] [User Authenticator #1/INFO]: UUID of player Steve is 069a79f4-44e9-4726-a5be-fca90e38aaf5")).get(0);
        assertEquals(LogLine.Kind.UUID, l.kind());
        assertEquals(UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"), l.uuid());
    }

    @Test
    void logoutJoinLeaveChatStartStop() {
        var kinds = ServerLogParser.parse(LocalDate.of(2026, 1, 1), List.of(
                "[10:00:00 INFO]: Starting minecraft server version 1.21.4",
                "[10:00:05 INFO]: Steve joined the game",
                "[10:00:06 INFO]: <Steve> hi all",
                "[10:00:07 INFO]: [Not Secure] <Steve> hi again",
                "[10:00:08 INFO]: Steve lost connection: Disconnected",
                "[10:00:08 INFO]: Steve left the game",
                "[10:00:09 INFO]: Stopping server")).stream().map(LogLine::kind).toList();
        assertEquals(List.of(START, JOIN, CHAT, CHAT, LOGOUT, LEAVE, STOP), kinds);
    }

    @Test
    void chatCarriesText() {
        var ls = ServerLogParser.parse(LocalDate.of(2026, 1, 1), List.of(
                "[10:00:06 INFO]: <Steve> hi all",
                "[10:00:07 INFO]: [Not Secure] <Alex_1> hi again"));
        assertEquals("hi all", ls.get(0).text());
        assertEquals("Alex_1", ls.get(1).name());
        assertEquals("hi again", ls.get(1).text());
    }

    @Test
    void timeGoingBackwardsRollsToNextDay() {
        var ls = ServerLogParser.parse(LocalDate.of(2026, 12, 31), List.of("[23:59:58 INFO]: Steve joined the game", "[00:00:03 INFO]: Steve left the game"));
        assertEquals(LocalDate.of(2027, 1, 1), ls.get(1).time().toLocalDate());
    }

    @Test
    void smallBackwardStepIsNotARollover() {
        var ls = ServerLogParser.parse(LocalDate.of(2026, 11, 1), List.of("[01:59:00 INFO]: Steve joined the game", "[01:00:00 INFO]: Steve left the game"));
        assertEquals(LocalDate.of(2026, 11, 1), ls.get(1).time().toLocalDate());
    }

    @Test
    void midnightStepIsARollover() {
        var ls = ServerLogParser.parse(LocalDate.of(2026, 3, 4), List.of("[23:59:00 INFO]: Steve joined the game", "[00:01:00 INFO]: Steve left the game"));
        assertEquals(LocalDate.of(2026, 3, 5), ls.get(1).time().toLocalDate());
    }

    @Test
    void parseAllReturnsLinesAndOthersInOnePass() {
        var all = ServerLogParser.parseAll(LocalDate.of(2026, 1, 1), List.of(
                "[10:00:06 INFO]: <Steve> hi all",
                "[10:00:07 INFO]: [Member] Alex: hey",
                "[10:00:09 INFO]: Steve joined the game"));
        assertEquals(List.of(CHAT, JOIN), all.lines().stream().map(LogLine::kind).toList());
        assertEquals(List.of("[Member] Alex: hey"), all.others());
    }

    @Test
    void strayLinesAndAnsiAreIgnored() {
        assertEquals(List.of(), ServerLogParser.parse(LocalDate.of(2026, 1, 1), List.of("\u001b[0m", "java.lang.NullPointerException", "[10:00:00 WARN]: Can't keep up!")));
    }

    @Test
    void ansiAndColorCodesAreStripped() {
        var ls = ServerLogParser.parse(LocalDate.of(2026, 1, 1), List.of("\u001b[0;33m[10:00:05 INFO]: \u001b[0m§eSteve joined the game\u001b[m"));
        assertEquals(1, ls.size());
        assertEquals("Steve", ls.get(0).name());
    }

    @Test
    void fileDates() {
        assertEquals(Optional.of(LocalDate.of(2026, 3, 4)), ServerLogParser.fileDate("2026-03-04-2.log.gz"));
        assertEquals(Optional.empty(), ServerLogParser.fileDate("latest.log"));
    }

    @Test
    void otherMessagesReturnsUnparsedMessageBodies() {
        var others = ServerLogParser.parseAll(LocalDate.MIN, List.of(
                "[10:00:06 INFO]: <Steve> hi all",
                "[10:00:07 INFO]: [Member] Alex: hey",
                "[10:00:08 INFO]: Steve » yo",
                "[10:00:09 INFO]: Steve joined the game",
                "java.lang.NullPointerException")).others();
        assertEquals(List.of("[Member] Alex: hey", "Steve » yo"), others);
    }
}
