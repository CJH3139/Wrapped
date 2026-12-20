package com.wrapped.scan;

import com.wrapped.stats.FileRecord;
import com.wrapped.world.WorldTally;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record ScanSnapshot(List<FileRecord> records, Map<Integer, List<Map<String, WorldTally>>> worlds,
        Set<String> names) {
    public static final ScanSnapshot EMPTY = new ScanSnapshot(List.of(), Map.of(), Set.of());

    public ScanSnapshot {
        records = records == null ? List.of() : List.copyOf(records);
        Map<Integer, List<Map<String, WorldTally>>> byYear = new HashMap<>();
        if (worlds != null) {
            worlds.forEach((year, list) -> byYear.put(year, list.stream().map(Map::copyOf).toList()));
        }
        worlds = Map.copyOf(byYear);
        names = names == null ? Set.of() : Set.copyOf(names);
    }
}
