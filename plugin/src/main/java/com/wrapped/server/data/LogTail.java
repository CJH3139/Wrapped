package com.wrapped.server.data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public record LogTail(LocalDate date, String file, List<Session> openAtEnd, Map<String, LocalDateTime> danglingCloses) {
}
