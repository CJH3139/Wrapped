package com.wrapped.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NameStoreTest {
    private static final UUID ID = UUID.fromString("eec6d818-03ad-455b-af19-26ef3884b437");

    @TempDir
    Path dir;

    @Test
    void readsNameHistoryForThisAccountOnly() {
        String body = "{\"success\":true,\"data\":{\"uuid\":\"" + ID + "\",\"username\":\"iCJH\",\"usernames\":["
                + "{\"username\":\"iCJH\",\"changed_at\":\"2024-12-21T07:44:05+01:00\"},"
                + "{\"username\":\"CJH1126\",\"changed_at\":\"2023-08-11T15:31:47+02:00\"},"
                + "{\"username\":\"Royboi1126\",\"changed_at\":null},{\"hidden\":true}]}}";
        assertEquals(Set.of("iCJH", "CJH1126", "Royboi1126"), NameStore.fromHistory(body, ID));
        String other = body.replace(ID.toString(), UUID.randomUUID().toString());
        assertTrue(NameStore.fromHistory(other, ID).isEmpty());
        assertTrue(NameStore.fromHistory("<html>", ID).isEmpty());
        assertTrue(NameStore.fromHistory("{\"data\":[]}", ID).isEmpty());
    }

    @Test
    void readsEarlierNamesFromTheUserCache() throws IOException {
        Files.writeString(dir.resolve("usercache.json"), "[{\"name\":\"OldName\",\"uuid\":\"" + ID
                + "\",\"expiresOn\":\"x\"},{\"name\":\"Someone\",\"uuid\":\"" + UUID.randomUUID() + "\"}]");
        assertEquals(Set.of("OldName"), NameStore.fromUserCache(dir, ID));
        Files.writeString(dir.resolve("usercache.json"), "not json");
        assertTrue(NameStore.fromUserCache(dir, ID).isEmpty());
    }

    @Test
    void remembersNamesAndWhenItLastAsked() {
        NameStore store = NameStore.load(dir, ID);
        LocalDate today = LocalDate.of(2026, 12, 5);
        assertTrue(store.due(today));
        assertTrue(store.add(List.of("iCJH", "CJH1126")));
        assertFalse(store.add(List.of("iCJH")));
        store.checked(today);
        store.save();
        NameStore again = NameStore.load(dir, ID);
        assertEquals(Set.of("iCJH", "CJH1126"), again.names());
        assertFalse(again.due(today.plusDays(NameStore.RECHECK_DAYS)));
        assertTrue(again.due(today.plusDays(NameStore.RECHECK_DAYS + 1)));
    }
}
