package com.wrapped.gui;

enum ScreenGate {
    LOADING, SCAN_PROMPT, MERGE_PROMPT, RECAP;

    static ScreenGate of(boolean loaded, boolean pending, boolean scanPromptDue, boolean mergeDue, boolean mergeAsked) {
        if (!loaded || pending) {
            return LOADING;
        }
        if (scanPromptDue) {
            return SCAN_PROMPT;
        }
        if (!mergeAsked && mergeDue) {
            return MERGE_PROMPT;
        }
        return RECAP;
    }
}
