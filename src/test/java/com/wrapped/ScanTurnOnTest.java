package com.wrapped;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.store.ScanStore;
import org.junit.jupiter.api.Test;

class ScanTurnOnTest {
    @Test
    void mergesOnlyTheFirstTimeTheChoiceIsMade() {
        assertTrue(ScanTurnOn.merges(ScanStore.Choice.UNASKED, true));
        assertFalse(ScanTurnOn.merges(ScanStore.Choice.UNASKED, false));
    }

    @Test
    void laterOffToOnNeverMerges() {
        assertFalse(ScanTurnOn.merges(ScanStore.Choice.OFF, true));
        assertFalse(ScanTurnOn.merges(ScanStore.Choice.ON, true));
        assertFalse(ScanTurnOn.merges(ScanStore.Choice.OFF, false));
    }
}
