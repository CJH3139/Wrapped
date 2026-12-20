package com.wrapped.scan;

import com.wrapped.scan.locators.AtLauncherLocator;
import com.wrapped.scan.locators.BestEffortLocator;
import com.wrapped.scan.locators.CurseForgeLocator;
import com.wrapped.scan.locators.DawnLocator;
import com.wrapped.scan.locators.FeatherLocator;
import com.wrapped.scan.locators.FtbLocator;
import com.wrapped.scan.locators.GdLauncherLocator;
import com.wrapped.scan.locators.HmclLocator;
import com.wrapped.scan.locators.KiteLocator;
import com.wrapped.scan.locators.LabyModLocator;
import com.wrapped.scan.locators.LegacyLauncherLocator;
import com.wrapped.scan.locators.LunarLocator;
import com.wrapped.scan.locators.ModrinthLocator;
import com.wrapped.scan.locators.MultiMcLocator;
import com.wrapped.scan.locators.OfficialLocator;
import com.wrapped.scan.locators.OneClientLocator;
import com.wrapped.scan.locators.PclCeLocator;
import com.wrapped.scan.locators.TechnicLocator;
import com.wrapped.scan.locators.XmclLocator;
import java.util.ArrayList;
import java.util.List;

public final class Locators {
    private Locators() {
    }

    public static List<Locator> all() {
        List<Locator> registered = new ArrayList<>();
        registered.add(new OfficialLocator());
        registered.addAll(MultiMcLocator.family());
        registered.add(new ModrinthLocator());
        registered.add(new CurseForgeLocator());
        registered.add(new GdLauncherLocator());
        registered.add(new AtLauncherLocator());
        registered.add(new FtbLocator());
        registered.add(new TechnicLocator());
        registered.add(new XmclLocator());
        registered.add(new LunarLocator());
        registered.add(new FeatherLocator());
        registered.add(new DawnLocator());
        registered.add(new OneClientLocator());
        registered.add(new KiteLocator());
        registered.add(new HmclLocator());
        registered.add(new PclCeLocator());
        registered.add(new LegacyLauncherLocator());
        registered.add(new LabyModLocator());
        registered.addAll(BestEffortLocator.all());
        List<Locator> ordered = new ArrayList<>();
        registered.stream().filter(locator -> !locator.bestEffort()).forEach(ordered::add);
        registered.stream().filter(Locator::bestEffort).forEach(ordered::add);
        return List.copyOf(ordered);
    }
}
