package com.wrapped;

import com.wrapped.store.ScanStore;

final class ScanTurnOn {
    private ScanTurnOn() {
    }

    static boolean merges(ScanStore.Choice stored, boolean undecided) {
        return stored == ScanStore.Choice.UNASKED && undecided;
    }
}
