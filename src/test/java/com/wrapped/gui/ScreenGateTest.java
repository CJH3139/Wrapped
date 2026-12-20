package com.wrapped.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ScreenGateTest {
    private static final boolean[] BOTH = {false, true};

    @Test
    void dataNotLoadedIsLoadingWhateverElseHolds() {
        for (boolean pending : BOTH) {
            for (boolean scanDue : BOTH) {
                for (boolean mergeDue : BOTH) {
                    for (boolean asked : BOTH) {
                        assertEquals(ScreenGate.LOADING, ScreenGate.of(false, pending, scanDue, mergeDue, asked));
                    }
                }
            }
        }
    }

    @Test
    void pendingWithDataLoadedIsLoading() {
        for (boolean scanDue : BOTH) {
            for (boolean mergeDue : BOTH) {
                for (boolean asked : BOTH) {
                    assertEquals(ScreenGate.LOADING, ScreenGate.of(true, true, scanDue, mergeDue, asked));
                }
            }
        }
    }

    @Test
    void settledWithNothingDueIsRecap() {
        assertEquals(ScreenGate.RECAP, ScreenGate.of(true, false, false, false, false));
        assertEquals(ScreenGate.RECAP, ScreenGate.of(true, false, false, false, true));
    }

    @Test
    void settledWithScanPromptDueIsScanPromptFirst() {
        for (boolean mergeDue : BOTH) {
            for (boolean asked : BOTH) {
                assertEquals(ScreenGate.SCAN_PROMPT, ScreenGate.of(true, false, true, mergeDue, asked));
            }
        }
    }

    @Test
    void settledWithOnlyMergeDueIsMergePromptUntilAsked() {
        assertEquals(ScreenGate.MERGE_PROMPT, ScreenGate.of(true, false, false, true, false));
        assertEquals(ScreenGate.RECAP, ScreenGate.of(true, false, false, true, true));
    }
}
