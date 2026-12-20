package com.wrapped.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.scan.ScanView;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class SettingsListTest {
    private static ScanView.Row row(String launcher, boolean bestEffort, String label, int logs, boolean on,
            ScanView.State state) {
        return new ScanView.Row(launcher + "/" + label, launcher, bestEffort, label, "C:/games/" + label, logs, on,
                state);
    }

    @Test
    void groupsRowsUnderLauncherHeaders() {
        ScanView.Row a = row("Prism Launcher", false, "26.3", 214, true, ScanView.State.NORMAL);
        ScanView.Row b = row("Prism Launcher", false, "Rowlet", 41, false, ScanView.State.DECLINED);
        ScanView.Row c = row("Lunar Client", false, "profiles/26", 388, true, ScanView.State.NORMAL);
        List<SettingsList.Line> lines = SettingsList.lines(List.of(a, b, c));
        assertEquals(5, lines.size());
        assertTrue(lines.get(0).header());
        assertEquals("Prism Launcher", lines.get(0).text());
        assertNull(lines.get(0).row());
        assertFalse(lines.get(1).header());
        assertSame(a, lines.get(1).row());
        assertEquals("[x] 26.3", lines.get(1).text());
        assertSame(b, lines.get(2).row());
        assertEquals("[ ] Rowlet", lines.get(2).text());
        assertTrue(lines.get(3).header());
        assertEquals("Lunar Client", lines.get(3).text());
        assertSame(c, lines.get(4).row());
    }

    @Test
    void groupsByLauncherEvenWhenRowsAreInterleaved() {
        ScanView.Row a = row("Prism Launcher", false, "a", 1, true, ScanView.State.NORMAL);
        ScanView.Row b = row("Lunar Client", false, "b", 1, true, ScanView.State.NORMAL);
        ScanView.Row c = row("Prism Launcher", false, "c", 1, true, ScanView.State.NORMAL);
        List<SettingsList.Line> lines = SettingsList.lines(List.of(a, b, c));
        assertEquals(List.of("Prism Launcher", "[x] a", "[x] c", "Lunar Client", "[x] b"),
                lines.stream().map(SettingsList.Line::text).toList());
    }

    @Test
    void marksBestEffortLaunchers() {
        ScanView.Row t = row("TLauncher", true, ".tlauncher", 12, true, ScanView.State.NORMAL);
        List<SettingsList.Line> lines = SettingsList.lines(List.of(t));
        assertEquals("TLauncher (best effort)", lines.get(0).text());
        assertEquals("[x] .tlauncher", lines.get(1).text());
    }

    @Test
    void rowDetailShowsCountAndStateSuffix() {
        assertEquals("214 logs", SettingsList.detail(row("P", false, "a", 214, true, ScanView.State.NORMAL)));
        assertEquals("1 log", SettingsList.detail(row("P", false, "a", 1, true, ScanView.State.NORMAL)));
        assertEquals("41 logs  (you said no)",
                SettingsList.detail(row("P", false, "a", 41, false, ScanView.State.DECLINED)));
        assertEquals("9 logs  in Total", SettingsList.detail(row("P", false, "a", 9, true, ScanView.State.IN_TOTAL)));
        assertEquals("3 logs  this instance",
                SettingsList.detail(row("P", false, "a", 3, false, ScanView.State.THIS_INSTANCE)));
    }

    @Test
    void onlyNormalAndDeclinedRowsTakeClicks() {
        assertTrue(SettingsList.clickable(row("P", false, "a", 1, true, ScanView.State.NORMAL)));
        assertTrue(SettingsList.clickable(row("P", false, "a", 1, false, ScanView.State.DECLINED)));
        assertFalse(SettingsList.clickable(row("P", false, "a", 1, true, ScanView.State.IN_TOTAL)));
        assertFalse(SettingsList.clickable(row("P", false, "a", 1, false, ScanView.State.THIS_INSTANCE)));
    }

    @Test
    void clampScrollStaysInRange() {
        assertEquals(0, SettingsList.maxScroll(3, 8));
        assertEquals(4, SettingsList.maxScroll(12, 8));
        assertEquals(0, SettingsList.clampScroll(-3, 12, 8));
        assertEquals(2, SettingsList.clampScroll(2, 12, 8));
        assertEquals(4, SettingsList.clampScroll(99, 12, 8));
        assertEquals(0, SettingsList.clampScroll(5, 3, 8));
    }

    @Test
    void scrollMovesOneLinePerNotch() {
        assertEquals(1, SettingsList.scrolled(2, 1.0, 12, 8));
        assertEquals(3, SettingsList.scrolled(2, -1.0, 12, 8));
        assertEquals(0, SettingsList.scrolled(0, 2.0, 12, 8));
        assertEquals(4, SettingsList.scrolled(4, -3.0, 12, 8));
        assertEquals(2, SettingsList.scrolled(2, 0.0, 12, 8));
    }

    @Test
    void lineAtMapsYToLineWithScroll() {
        assertEquals(OptionalInt.of(0), SettingsList.lineAt(40, 40, 11, 0, 5));
        assertEquals(OptionalInt.of(0), SettingsList.lineAt(50.9, 40, 11, 0, 5));
        assertEquals(OptionalInt.of(1), SettingsList.lineAt(51, 40, 11, 0, 5));
        assertEquals(OptionalInt.of(7), SettingsList.lineAt(62, 40, 11, 5, 5));
        assertEquals(OptionalInt.of(4), SettingsList.lineAt(94.5, 40, 11, 0, 5));
    }

    @Test
    void addButtonPastesWhenNoPickerExists() {
        assertEquals("Add folder", SettingsList.addLabel(true));
        assertEquals("Paste folder path", SettingsList.addLabel(false));
    }

    @Test
    void pastedTextBecomesAnAbsolutePath() {
        String abs = Path.of("").toAbsolutePath().resolve("games").toString();
        assertEquals(Optional.of(abs), SettingsList.pastedPath(abs));
        assertEquals(Optional.of(abs), SettingsList.pastedPath("  " + abs + "\n"));
        assertEquals(Optional.of(abs), SettingsList.pastedPath("\"" + abs + "\""));
        assertEquals(Optional.of(abs), SettingsList.pastedPath(" \"" + abs + "\" "));
    }

    @Test
    void pastedTextThatIsNotAPathIsRejected() {
        String abs = Path.of("").toAbsolutePath().toString();
        assertEquals(Optional.empty(), SettingsList.pastedPath(""));
        assertEquals(Optional.empty(), SettingsList.pastedPath("   "));
        assertEquals(Optional.empty(), SettingsList.pastedPath(null));
        assertEquals(Optional.empty(), SettingsList.pastedPath("\"\""));
        assertEquals(Optional.empty(), SettingsList.pastedPath("games/logs"));
        assertEquals(Optional.empty(), SettingsList.pastedPath(abs + "\n" + abs));
        assertEquals(Optional.empty(), SettingsList.pastedPath("\"\"" + abs + "\"\""));
    }

    @Test
    void messagesForEachOutcome() {
        assertEquals("Added.", SettingsList.addedMessage(ScanUi.Added.ADDED));
        assertEquals("Added. Turn on Include other instances to read it.",
                SettingsList.addedMessage(ScanUi.Added.ADDED_OFF));
        assertEquals("No Minecraft logs in that folder.", SettingsList.addedMessage(ScanUi.Added.NO_LOGS));
        assertEquals("Scanning...", SettingsList.scanAgainMessage(true));
        assertEquals("Turn on Include other instances first.", SettingsList.scanAgainMessage(false));
        assertEquals("Copy a folder path first, then click here.", SettingsList.PASTE_FIRST);
        assertEquals("Could not open the folder picker.", SettingsList.PICKER_FAILED);
        assertEquals("Scanned history forgotten.", SettingsList.FORGOTTEN);
        assertEquals("Something went wrong. See the game log.", SettingsList.FAILED);
    }

    @Test
    void lineAtOutsideListIsEmpty() {
        assertTrue(SettingsList.lineAt(39.9, 40, 11, 0, 5).isEmpty());
        assertTrue(SettingsList.lineAt(95, 40, 11, 0, 5).isEmpty());
        assertTrue(SettingsList.lineAt(40, 40, 11, 0, 0).isEmpty());
    }
}
