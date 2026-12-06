package com.wrapped.stats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.sessions.HostAliases;
import com.wrapped.sessions.Session;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AccountTest {
    private static Session session(String account, int day) {
        LocalDateTime start = LocalDateTime.of(2026, 3, day, 10, 0);
        return new Session(account, new Session.Target(Session.Kind.SERVER, "a.net"), start, start.plusHours(2));
    }

    @Test
    void earlierNamesCountIgnoringCase() {
        Account a = Account.of("iCJH", List.of("CJH1126"));
        assertTrue(a.matches("icjh"));
        assertTrue(a.matches("CJH1126"));
        assertFalse(a.matches("Someone"));
        assertFalse(a.matches(""));
        assertFalse(a.matches(null));
    }

    @Test
    void yearIncludesSessionsAndChatUnderAnEarlierName() {
        ChatSummary chat = new ChatSummary(3, Map.of("hi", 3), 1, 0, Map.of());
        FileRecord old = new FileRecord("2026-03-01-1.log.gz", false, "a", LocalDate.of(2026, 3, 1),
                List.of(session("CJH1126", 1)), Map.of("CJH1126", Map.of(2026, chat)));
        FileRecord now = new FileRecord("2026-03-02-1.log.gz", false, "b", LocalDate.of(2026, 3, 2),
                List.of(session("iCJH", 2), session("Sibling", 3)), Map.of());
        List<FileRecord> records = List.of(old, now);
        LocalDate today = LocalDate.of(2026, 12, 5);

        YearStats only = YearStatsBuilder.build(2026, "iCJH", records, today);
        assertEquals(Duration.ofHours(2), only.totalTime());
        assertEquals(0, only.messagesSent());

        YearStats both = YearStatsBuilder.build(2026, Account.of("iCJH", List.of("CJH1126")), records, today,
                HostAliases.NONE);
        assertEquals(Duration.ofHours(4), both.totalTime());
        assertEquals(3, both.messagesSent());
        assertEquals(1, both.serverDeaths());
        assertEquals(Optional.of(LocalDate.of(2026, 3, 1)), both.firstDay());
    }

    @Test
    void coverageCountsTheYearsLogs() {
        FileRecord a = new FileRecord("x", false, "a", LocalDate.of(2026, 3, 1), List.of(), Map.of());
        FileRecord b = new FileRecord("y", false, "b", LocalDate.of(2026, 11, 28), List.of(), Map.of());
        FileRecord c = new FileRecord("z", false, "c", LocalDate.of(2025, 12, 31), List.of(), Map.of());
        assertEquals(Optional.of(new Coverage(2, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 11, 28))),
                Coverage.of(2026, List.of(a, b, c)));
        assertTrue(Coverage.of(2024, List.of(a, b, c)).isEmpty());
    }
}
