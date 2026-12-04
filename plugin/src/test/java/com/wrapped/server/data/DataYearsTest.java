package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DataYearsTest {
    private static final UUID A = UUID.randomUUID();

    private static Session at(int year) {
        return new Session(A, "A", LocalDateTime.of(year, 6, 1, 10, 0), LocalDateTime.of(year, 6, 1, 11, 0));
    }

    @Test
    void collectsYearsFromEverySource() {
        History h = new History(List.of(at(2023), at(2027)), List.of(at(2026)),
                Map.of(LocalDate.of(2022, 1, 1), Map.of("A", 1), LocalDate.of(2021, 1, 1), Map.of("A", 1)),
                Map.of(LocalDate.of(2022, 1, 1), true, LocalDate.of(2021, 1, 1), false),
                Map.of(LocalDate.of(2026, 2, 2), Map.of(A, 3)), LocalDate.of(2026, 1, 1));
        List<Snapshot> snaps = List.of(new Snapshot(LocalDate.of(2028, 1, 1), Map.of()));
        assertEquals(List.of(2022, 2023, 2026, 2028), List.copyOf(DataYears.of(h, snaps)));
    }

    @Test
    void emptyWithoutHistory() {
        assertEquals(List.of(), List.copyOf(DataYears.of(null, List.of())));
    }
}
