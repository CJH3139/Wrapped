package com.wrapped.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class ScanPromptTextTest {
    private static final String READS = "It reads their game logs to build your Total. Nothing leaves your PC. "
            + "You can change this in Settings.";

    @Test
    void listsLaunchers() {
        ScanUi.Prompt prompt = new ScanUi.Prompt(List.of("Prism Launcher", "Lunar Client", "OneClient",
                "Minecraft Launcher"), true, false);
        assertEquals(List.of("Wrapped found Minecraft on this PC in: Prism Launcher, Lunar Client, OneClient, "
                + "Minecraft Launcher", READS), ScanPrompt.lines(prompt));
    }

    @Test
    void capsAtSixAndCountsTheRest() {
        ScanUi.Prompt prompt = new ScanUi.Prompt(List.of("A", "B", "C", "D", "E", "F", "G", "H"), false, false);
        assertEquals("Wrapped found Minecraft on this PC in: A, B, C, D, E, F and 2 more",
                ScanPrompt.lines(prompt).get(0));
        ScanUi.Prompt six = new ScanUi.Prompt(List.of("A", "B", "C", "D", "E", "F"), false, false);
        assertEquals("Wrapped found Minecraft on this PC in: A, B, C, D, E, F", ScanPrompt.lines(six).get(0));
    }

    @Test
    void macAddsPermissionLine() {
        ScanUi.Prompt prompt = new ScanUi.Prompt(List.of("Minecraft Launcher"), true, true);
        assertEquals(List.of("Wrapped found Minecraft on this PC in: Minecraft Launcher", READS,
                "macOS may ask for access to a folder."), ScanPrompt.lines(prompt));
    }
}
