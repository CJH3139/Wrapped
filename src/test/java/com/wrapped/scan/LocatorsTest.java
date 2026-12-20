package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LocatorsTest {
    @Test
    void namesAreUnique() {
        Set<String> seen = new HashSet<>();
        for (Locator locator : Locators.all()) {
            assertTrue(seen.add(locator.name()), locator.name());
        }
    }

    @Test
    void tierOneComesFirst() {
        List<Locator> all = Locators.all();
        int firstBestEffort = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).bestEffort() && firstBestEffort < 0) {
                firstBestEffort = i;
            }
            if (!all.get(i).bestEffort()) {
                assertTrue(firstBestEffort < 0, all.get(i).name());
            }
        }
        assertTrue(firstBestEffort > 0);
    }

    @Test
    void registryListsEveryLocatorInOrder() {
        assertEquals(List.of("Minecraft Launcher", "Prism Launcher", "MultiMC", "PolyMC", "UltimMC", "Fjord Launcher",
                "ElyPrism Launcher", "Freesm Launcher", "ManyMC", "Modrinth App", "CurseForge", "GDLauncher", "ATLauncher",
                "FTB App", "Technic Launcher", "X Minecraft Launcher", "Lunar Client", "Feather Client", "Dawn", "OneClient",
                "Kite Client", "HMCL", "PCL CE", "Legacy Launcher", "LabyMod", "Badlion Client", "TLauncher", "SKlauncher",
                "Salwyrr", "PCL", "NoRisk Client", "LabyMod 3", "PvPLounge"),
                Locators.all().stream().map(Locator::name).toList());
    }
}
