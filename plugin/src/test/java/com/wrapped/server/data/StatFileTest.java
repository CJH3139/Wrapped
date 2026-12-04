package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StatFileTest {
    @Test
    void readsDeckStats() throws IOException {
        String json;
        try (var in = getClass().getResourceAsStream("/stats/sample.json")) {
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        StatValues v = StatFile.read(json);
        assertEquals(105, v.blocksMined());
        assertEquals(5, v.diamondsMined());
        assertEquals(40, v.mobKills());
        assertEquals(5, v.deaths());
        assertEquals(1750, v.distanceCm());
        assertEquals(Map.of("minecraft:zombie", 3L, "minecraft:creeper", 2L), v.killedBy());
    }

    @Test
    void missingSectionsAreZero() {
        assertEquals(StatValues.ZERO, StatFile.read("{\"stats\":{},\"DataVersion\":3337}"));
    }

    @Test
    void minusFloorsAtZeroAndPlusAdds() {
        StatValues a = new StatValues(5, 1, 0, 10, 0, Map.of("z", 2L));
        StatValues b = new StatValues(7, 0, 0, 4, 0, Map.of("z", 5L));
        assertEquals(new StatValues(0, 1, 0, 6, 0, Map.of()), a.minus(b));
        assertEquals(new StatValues(12, 1, 0, 14, 0, Map.of("z", 7L)), a.plus(b));
    }

    @Test
    void userCacheKeepsLastDuplicate() {
        String json = "[{\"name\":\"Old\",\"uuid\":\"069a79f4-44e9-4726-a5be-fca90e38aaf5\"},"
                + "{\"name\":\"Steve\",\"uuid\":\"069a79f4-44e9-4726-a5be-fca90e38aaf5\"}]";
        assertEquals(Map.of(java.util.UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"), "Steve"),
                UserCache.read(json));
    }
}
