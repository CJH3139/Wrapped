package com.wrapped.gui;

import com.wrapped.compat.Compat;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;

final class FolderPicker {
    private static final System.Logger LOGGER = System.getLogger("wrapped");

    private FolderPicker() {
    }

    static void pick(String title, Consumer<Optional<Path>> done, Runnable failed) {
        Minecraft client = Minecraft.getInstance();
        try {
            Thread t = new Thread(() -> {
                try {
                    Optional<Path> result = choose(title);
                    client.execute(() -> done.accept(result));
                } catch (Throwable e) {
                    LOGGER.log(System.Logger.Level.WARNING, "Could not open the folder picker", e);
                    client.execute(failed);
                }
            }, "Wrapped folder picker");
            t.setDaemon(true);
            t.start();
        } catch (Throwable e) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not open the folder picker", e);
            failed.run();
        }
    }

    private static Optional<Path> choose(String title) {
        Optional<String> picked = Compat.pickFolder(title);
        if (picked.isEmpty() || picked.get().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(Path.of(picked.get()));
    }
}
