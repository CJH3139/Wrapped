package com.wrapped.stats;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.wrapped.sessions.Session;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class FileRecordsTest {
    @Test
    void sessionCarriedIntoTheNextFileKeepsItsPort() {
        FileRecord first = FileRecords.parse("2026-03-01-1.log.gz", false, "a", LocalDate.of(2026, 3, 1), List.of(
                "[22:00:00] [main/INFO]: Setting user: iCJH",
                "[22:00:05] [Render thread/INFO]: Connecting to node.host.com, 25601",
                "[23:59:00] [Render thread/INFO]: still here"));
        FileRecord second = FileRecords.parse("2026-03-02-1.log.gz", false, "b", LocalDate.of(2026, 3, 2), List.of(
                "[00:00:10] [Render thread/INFO]: still here",
                "[01:00:00] [Render thread/INFO]: Stopping!"));
        List<FileRecord> stitched = FileRecords.stitchAll(List.of(first, second));
        Session carried = stitched.get(1).sessions().get(0);
        assertEquals("node.host.com", carried.target().id());
        assertEquals(25601, carried.port());
        assertEquals(25601, stitched.get(0).sessions().get(0).port());
    }

    @Test
    void colourCodesAroundTheNameStillCountAsOwnMessages() {
        FileRecord r = FileRecords.parse("2026-03-01-1.log.gz", false, "a", LocalDate.of(2026, 3, 1), List.of(
                "[22:00:00] [main/INFO]: Setting user: iCJH",
                "[22:00:05] [Render thread/INFO]: Connecting to a.net, 25565",
                "[22:01:00] [Render thread/INFO]: [CHAT] §a[VIP] iCJH§f: hello there"));
        assertEquals(1, r.chat().get("iCJH").get(2026).messagesSent());
    }
}
