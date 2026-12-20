package com.wrapped.gui;

import com.wrapped.scan.ScanView;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

final class SelfTestScan implements ScanUi {
    static final String STATUS = "Reading other instances... 3 of 9";
    static final String LONG_LABEL = "My Extremely Long Modpack Name With Far Too Many Words To Ever Fit On One Settings Row";
    static final String LONG_PATH = "C:\\Games\\Minecraft\\Launchers\\Modrinth App\\profiles\\"
            + "My Extremely Long Modpack Name With Far Too Many Words To Ever Fit On One Settings Row\\"
            + "a\\very\\deeply\\nested\\folder\\structure\\that\\keeps\\going\\logs";
    static final List<String> FOUR = List.of("Prism Launcher", "Modrinth App", "CurseForge", "Minecraft Launcher");
    static final List<String> NINE = List.of("Prism Launcher", "Modrinth App", "CurseForge", "Minecraft Launcher",
            "Feather", "ATLauncher", "MultiMC", "GDLauncher", "Lunar Client");

    private final boolean sandboxed;
    private final Map<String, Integer> calls = new LinkedHashMap<>();
    private final List<Answer> answers = new ArrayList<>();
    private List<ScanView.Row> rows = fixture();
    private Optional<Prompt> prompt = Optional.empty();
    private String status;
    private boolean on = true;

    SelfTestScan(boolean sandboxed) {
        this.sandboxed = sandboxed;
    }

    static Prompt threeButtons() {
        return new Prompt(FOUR, true, false);
    }

    static Prompt nineNames() {
        return new Prompt(NINE, true, false);
    }

    static Prompt yesNo() {
        return new Prompt(FOUR, false, false);
    }

    static Prompt mac() {
        return new Prompt(FOUR, true, true);
    }

    private static ScanView.Row row(String key, String launcher, boolean bestEffort, String label, String path,
            int logs, boolean on, ScanView.State state) {
        return new ScanView.Row(key, launcher, bestEffort, label, path, logs, on, state);
    }

    static List<ScanView.Row> fixture() {
        String prism = "C:\\Games\\PrismLauncher\\instances\\";
        String modrinth = "C:\\Games\\ModrinthApp\\profiles\\";
        String curse = "C:\\Games\\CurseForge\\Instances\\";
        String feather = "C:\\Games\\Feather\\";
        return List.of(
                row("prism-fabric", "Prism Launcher", false, "1.21.4 Fabric", prism + "1.21.4 Fabric\\minecraft\\logs",
                        412, true, ScanView.State.NORMAL),
                row("prism-hypixel", "Prism Launcher", false, "Hypixel PvP", prism + "Hypixel PvP\\minecraft\\logs",
                        1, true, ScanView.State.IN_TOTAL),
                row("prism-this", "Prism Launcher", false, "Wrapped dev", prism + "Wrapped dev\\minecraft\\logs",
                        23, false, ScanView.State.THIS_INSTANCE),
                row("prism-old", "Prism Launcher", false, "Old survival", prism + "Old survival\\minecraft\\logs",
                        0, false, ScanView.State.DECLINED),
                row("modrinth-long", "Modrinth App", false, LONG_LABEL, LONG_PATH, 12345, true,
                        ScanView.State.NORMAL),
                row("modrinth-fo", "Modrinth App", false, "Fabulously Optimized",
                        modrinth + "Fabulously Optimized\\logs", 87, true, ScanView.State.NORMAL),
                row("modrinth-cobble", "Modrinth App", false, "Cobblemon", modrinth + "Cobblemon\\logs", 12, false,
                        ScanView.State.NORMAL),
                row("curse-atm", "CurseForge", false, "All the Mods 9", curse + "All the Mods 9\\logs", 2048, true,
                        ScanView.State.NORMAL),
                row("curse-rl", "CurseForge", false, "RLCraft", curse + "RLCraft\\logs", 156, false,
                        ScanView.State.NORMAL),
                row("curse-sky", "CurseForge", false, "SkyFactory 4", curse + "SkyFactory 4\\logs", 77, false,
                        ScanView.State.DECLINED),
                row("vanilla", "Minecraft Launcher", false, ".minecraft", "C:\\Games\\.minecraft\\logs", 930, true,
                        ScanView.State.NORMAL),
                row("feather-120", "Feather", true, "Feather 1.20.1", feather + "1.20.1\\logs", 45, true,
                        ScanView.State.NORMAL),
                row("feather-189", "Feather", true, "Feather 1.8.9", feather + "1.8.9\\logs", 3, false,
                        ScanView.State.NORMAL),
                row("feather-snap", "Feather", true, "Feather snapshot", feather + "snapshot\\logs", 8, true,
                        ScanView.State.IN_TOTAL));
    }

    private void record(String name) {
        calls.merge(name, 1, Integer::sum);
    }

    int calls(String name) {
        return calls.getOrDefault(name, 0);
    }

    int mutations() {
        return calls("answer") + calls("dismiss") + calls("setOn") + calls("setSource") + calls("addFolder")
                + calls("scanAgain") + calls("forget");
    }

    List<Answer> answers() {
        return List.copyOf(answers);
    }

    void offer(Prompt next) {
        prompt = Optional.ofNullable(next);
    }

    void showStatus(String text) {
        status = text;
    }

    @Override
    public Optional<Prompt> prompt() {
        record("prompt");
        return prompt;
    }

    @Override
    public void answer(Answer answer) {
        record("answer");
        answers.add(answer);
    }

    @Override
    public void dismiss() {
        record("dismiss");
    }

    @Override
    public Optional<String> status() {
        record("status");
        return Optional.ofNullable(status);
    }

    @Override
    public boolean pending() {
        return false;
    }

    @Override
    public boolean available() {
        record("available");
        return true;
    }

    @Override
    public boolean sandboxed() {
        return sandboxed;
    }

    @Override
    public boolean on() {
        return on;
    }

    @Override
    public void setOn(boolean on) {
        record("setOn");
        this.on = on;
    }

    @Override
    public List<ScanView.Row> rows() {
        return rows;
    }

    @Override
    public void setSource(String key, boolean on) {
        record("setSource");
        List<ScanView.Row> next = new ArrayList<>();
        for (ScanView.Row r : rows) {
            next.add(r.key().equals(key)
                    ? new ScanView.Row(r.key(), r.launcher(), r.bestEffort(), r.label(), r.path(), r.logs(), on, r.state())
                    : r);
        }
        rows = List.copyOf(next);
    }

    @Override
    public void addFolder(Path folder, Consumer<Added> result) {
        record("addFolder");
    }

    @Override
    public void scanAgain() {
        record("scanAgain");
    }

    @Override
    public void forget() {
        record("forget");
    }

    @Override
    public int failures() {
        record("failures");
        return 0;
    }
}
