package com.wrapped.gui;

import com.wrapped.scan.ScanView;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

public interface ScanUi {
    enum Answer { YES, ONLY_THIS, NOT_NOW }

    enum Added { ADDED, ADDED_OFF, NO_LOGS }

    record Prompt(List<String> launchers, boolean offerOnlyThis, boolean mac) {
        public Prompt {
            launchers = List.copyOf(launchers);
        }
    }

    Optional<Prompt> prompt();

    void answer(Answer answer);

    void dismiss();

    Optional<String> status();

    default boolean pending() {
        return false;
    }

    boolean available();

    boolean sandboxed();

    boolean on();

    void setOn(boolean on);

    List<ScanView.Row> rows();

    void setSource(String key, boolean on);

    void addFolder(Path folder, Consumer<Added> result);

    void scanAgain();

    void forget();

    int failures();
}
