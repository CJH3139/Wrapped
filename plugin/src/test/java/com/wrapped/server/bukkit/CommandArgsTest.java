package com.wrapped.server.bukkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.server.config.Access;
import java.time.LocalDate;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CommandArgsTest {
    @Test
    void parsesEveryForm() {
        assertEquals(new CommandArgs.Solo(OptionalInt.empty()), CommandArgs.parse(new String[0]));
        assertEquals(new CommandArgs.Solo(OptionalInt.of(2025)), CommandArgs.parse(new String[] {"2025"}));
        assertEquals(new CommandArgs.Party(OptionalInt.empty()), CommandArgs.parse(new String[] {"PARTY"}));
        assertEquals(new CommandArgs.Party(OptionalInt.of(2024)), CommandArgs.parse(new String[] {"party", "2024"}));
        assertEquals(new CommandArgs.Reload(), CommandArgs.parse(new String[] {"reload"}));
        assertEquals(new CommandArgs.ExportPack(), CommandArgs.parse(new String[] {"exportPack"}));
    }

    @Test
    void rejectsJunk() {
        for (String[] args : List.of(new String[] {"abc"}, new String[] {"-1"}, new String[] {"0"},
                new String[] {"99999"}, new String[] {"2025", "x"}, new String[] {"party", "x"},
                new String[] {"party", "2025", "x"}, new String[] {"reload", "now"}, new String[] {"exportpack", "x"})) {
            assertInstanceOf(CommandArgs.Invalid.class, CommandArgs.parse(args));
        }
    }

    @Test
    void accessRules() {
        assertTrue(CommandArgs.canView(Access.OP, true, false));
        assertTrue(CommandArgs.canView(Access.OP, false, true));
        assertFalse(CommandArgs.canView(Access.OP, false, false));
        assertTrue(CommandArgs.canView(Access.PERMISSION, false, true));
        assertFalse(CommandArgs.canView(Access.PERMISSION, true, false));
        assertTrue(CommandArgs.canView(Access.EVERYONE, false, false));
    }

    @Test
    void completesYearsAndSubcommandsByPermission() {
        Set<Integer> years = Set.of(2026, 2025);
        assertEquals(List.of("2025", "2026", "party", "reload", "exportpack"),
                CommandArgs.complete(new String[] {""}, years, true, true, true));
        assertEquals(List.of("2025", "2026"), CommandArgs.complete(new String[] {""}, years, true, false, false));
        assertEquals(List.of("party"), CommandArgs.complete(new String[] {"p"}, years, true, true, false));
        assertEquals(List.of(), CommandArgs.complete(new String[] {"r"}, years, true, true, false));
        assertEquals(List.of("exportpack"), CommandArgs.complete(new String[] {"e"}, years, false, false, true));
        assertEquals(List.of("2026"), CommandArgs.complete(new String[] {"party", "2026"}, years, true, true, false));
        assertEquals(List.of(), CommandArgs.complete(new String[] {"party", ""}, years, true, false, false));
        assertEquals(List.of(), CommandArgs.complete(new String[] {"2025", ""}, years, true, true, true));
    }

    @Test
    void yearsHiddenFromSendersWhoCannotView() {
        Set<Integer> years = Set.of(2026, 2025);
        assertEquals(List.of("reload", "exportpack"), CommandArgs.complete(new String[] {""}, years, false, false, true));
        assertEquals(List.of(), CommandArgs.complete(new String[] {"20"}, years, false, false, false));
    }

    @Test
    void yearListIsSorted() {
        assertEquals("2024, 2025, 2026", CommandArgs.yearList(Set.of(2026, 2024, 2025)));
    }

    @Test
    void bareRequestInJanuaryFallsBackToPreviousYear() {
        LocalDate jan = LocalDate.of(2027, 1, 5);
        assertEquals(OptionalInt.of(2026), CommandArgs.fallbackYear(true, 2027, jan));
        assertEquals(OptionalInt.empty(), CommandArgs.fallbackYear(false, 2027, jan));
        assertEquals(OptionalInt.empty(), CommandArgs.fallbackYear(true, 2026, jan));
        assertEquals(OptionalInt.empty(), CommandArgs.fallbackYear(true, 2027, LocalDate.of(2027, 2, 1)));
    }

    @Test
    void noDataMessageListsOtherYears() {
        assertEquals("There is no Wrapped data for 2026 yet.", CommandArgs.noData(2026, Set.of()));
        assertEquals("There is no Wrapped data for 2026 yet.", CommandArgs.noData(2026, Set.of(2026)));
        assertEquals("No Wrapped data for 2026 yet. Available years: 2024, 2025.",
                CommandArgs.noData(2026, Set.of(2026, 2025, 2024)));
    }
}
