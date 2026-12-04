package com.wrapped.server.bukkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.server.show.ShowController.Mode;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StartAndRescueTest {
    private static final UUID HOST = UUID.randomUUID();
    private static final UUID GUEST = UUID.randomUUID();

    @Test
    void hostPartyFallsBackToTimerWhenHostIsNotWatching() {
        assertEquals(Mode.PARTY_TIMER, ShowStarter.startMode(Mode.PARTY_HOST, HOST, Set.of(GUEST)));
    }

    @Test
    void hostPartyKeepsHostModeWhenHostIsWatching() {
        assertEquals(Mode.PARTY_HOST, ShowStarter.startMode(Mode.PARTY_HOST, HOST, Set.of(HOST, GUEST)));
    }

    @Test
    void otherModesUnchanged() {
        assertEquals(Mode.SOLO, ShowStarter.startMode(Mode.SOLO, HOST, Set.of()));
        assertEquals(Mode.PARTY_TIMER, ShowStarter.startMode(Mode.PARTY_TIMER, HOST, Set.of(GUEST)));
    }

    @Test
    void restoreSucceedsWhenTeleported() {
        assertTrue(StateRestore.restored(false, true, 384, 320));
    }

    @Test
    void restoreSucceedsWhenDead() {
        assertTrue(StateRestore.restored(true, false, 384, 320));
    }

    @Test
    void restoreSucceedsWhenAlreadyBelowMaxHeight() {
        assertTrue(StateRestore.restored(false, false, 70, 320));
        assertTrue(StateRestore.restored(false, false, 319.9, 320));
    }

    @Test
    void restoreFailsWhenStillAtShowHeight() {
        assertFalse(StateRestore.restored(false, false, 382.4, 320));
        assertFalse(StateRestore.restored(false, false, 320, 320));
    }
}
