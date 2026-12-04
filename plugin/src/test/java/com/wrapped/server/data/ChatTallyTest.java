package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ChatTallyTest {
    private static final Set<String> KNOWN = Set.of("Steve", "Alex");

    private static List<String> messages(int vanilla, int other) {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < vanilla; i++) {
            l.add("<Steve> hello " + i);
        }
        if (other > 0) {
            l.add("[Member] Alex: hey");
        }
        if (other > 1) {
            l.add("Steve \u00bb yo");
        }
        for (int i = 2; i < other; i++) {
            l.add("Alex: extra " + i);
        }
        return l;
    }

    @Test
    void recognisedWhenMostChatIsVanilla() {
        var t = ChatTally.of(messages(8, 2), KNOWN);
        assertTrue(t.recognised());
        assertEquals(8, t.byName().get("Steve"));
        assertNull(t.byName().get("Alex"));
    }

    @Test
    void looseMatchesOnlyAffectTheRatio() {
        var t = ChatTally.of(List.of("<Steve> a", "<Steve> b", "<Steve> c", "<Steve> d", "[VIP] [Mod] alex: hi"),
                KNOWN);
        assertTrue(t.recognised());
        assertEquals(java.util.Map.of("Steve", 4), t.byName());
        assertFalse(ChatTally.of(List.of("<Steve> a", "<Steve> b", "<Steve> c", "[VIP] alex: hi"), KNOWN)
                .recognised());
    }

    @Test
    void candidateTokenStripsRankTags() {
        assertEquals("Alex", ChatTally.candidate("[Member] Alex: hey"));
        assertEquals("Steve", ChatTally.candidate("Steve » yo"));
        assertEquals("Bob", ChatTally.candidate("<[Admin] ~Bob> hi"));
        assertNull(ChatTally.candidate("Alex was slain by Steve"));
        assertNull(ChatTally.candidate("This is a very long line without a delimiter early: x"));
    }

    @Test
    void largeInputIsFast() {
        Set<String> names = new java.util.HashSet<>();
        for (int i = 0; i < 2000; i++) {
            names.add("Player" + i);
        }
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < 200_000; i++) {
            lines.add(i % 3 == 0 ? "<Player" + (i % 2000) + "> hello there" : i % 3 == 1
                    ? "[Rank] Player" + (i % 2000) + ": hi" : "Can't keep up! Is the server overloaded? Running 2000ms");
        }
        long start = System.nanoTime();
        var t = ChatTally.of(lines, names);
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertTrue(ms < 3000, "took " + ms + " ms");
        assertFalse(t.recognised());
    }

    @Test
    void notRecognisedWhenTooMuchIsNonVanilla() {
        assertFalse(ChatTally.of(messages(7, 3), KNOWN).recognised());
    }

    @Test
    void notRecognisedWithoutVanillaChat() {
        assertFalse(ChatTally.of(List.of("Alex: hey"), KNOWN).recognised());
        assertFalse(ChatTally.of(List.of(), KNOWN).recognised());
    }

    @Test
    void unrelatedMessagesAreNotCandidates() {
        var t = ChatTally.of(List.of("<Steve> hi", "Alex was slain by Steve", "Server is restarting"), KNOWN);
        assertTrue(t.recognised());
        assertEquals(1, t.byName().get("Steve"));
    }
}
