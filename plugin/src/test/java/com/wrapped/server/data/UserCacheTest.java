package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserCacheTest {
    private static final UUID STEVE = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private static final UUID ALEX = UUID.fromString("ec561538-f3fd-461d-aff5-086b22154bce");

    @Test
    void badEntriesAreSkippedIndividually() {
        String json = "[{\"uuid\":\"" + STEVE + "\",\"name\":\"Steve\"},"
                + "{\"uuid\":\"not-a-uuid\",\"name\":\"Bad\"},"
                + "42,"
                + "{\"uuid\":{\"x\":1},\"name\":\"Odd\"},"
                + "{\"name\":\"NoId\"},"
                + "{\"uuid\":\"" + ALEX + "\",\"name\":\"Alex\"}]";
        assertEquals(Map.of(STEVE, "Steve", ALEX, "Alex"), UserCache.read(json));
    }

    @Test
    void nonArrayRootIsEmpty() {
        assertEquals(Map.of(), UserCache.read("{\"uuid\":\"" + STEVE + "\"}"));
        assertEquals(Map.of(), UserCache.read("\"text\""));
    }
}
