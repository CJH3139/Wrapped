package com.wrapped.stats;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;

public record Coverage(int files, LocalDate first, LocalDate last) {
    public static Optional<Coverage> of(int year, Collection<FileRecord> records) {
        int files = 0;
        LocalDate first = null;
        LocalDate last = null;
        for (FileRecord r : records) {
            LocalDate d = r.date();
            if (d == null || d.getYear() != year) {
                continue;
            }
            files++;
            first = first == null || d.isBefore(first) ? d : first;
            last = last == null || d.isAfter(last) ? d : last;
        }
        return files == 0 ? Optional.empty() : Optional.of(new Coverage(files, first, last));
    }
}
