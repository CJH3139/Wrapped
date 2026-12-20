package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EnvTest {
    private static Env env(Env.Os os, Path home, Map<String, String> vars) {
        return new Env(os, home, vars, home, home, Optional.empty());
    }

    @Test
    void windowsFallbacksUseHome(@TempDir Path home) {
        Env env = env(Env.Os.WINDOWS, home, Map.of());
        assertEquals(home.resolve("AppData").resolve("Roaming"), env.appData());
        assertEquals(home.resolve("AppData").resolve("Local"), env.localAppData());
    }

    @Test
    void linuxFallbacksUseHome(@TempDir Path home) {
        Env env = env(Env.Os.LINUX, home, Map.of());
        assertEquals(home.resolve(".config"), env.configHome());
        assertEquals(home.resolve(".local").resolve("share"), env.dataHome());
        assertEquals(List.of(home.resolve(".var").resolve("app").resolve("x.y")), env.flatpak("x.y"));
    }

    @Test
    void flatpakIsLinuxOnly(@TempDir Path home) {
        assertTrue(env(Env.Os.MAC, home, Map.of()).flatpak("x.y").isEmpty());
        assertTrue(env(Env.Os.WINDOWS, home, Map.of()).flatpak("x.y").isEmpty());
    }

    @Test
    void variablesOverrideFallbacks(@TempDir Path home) {
        Path other = home.resolve("elsewhere").toAbsolutePath();
        Env env = env(Env.Os.LINUX, home, Map.of("XDG_CONFIG_HOME", other.toString(), "XDG_DATA_HOME", "relative"));
        assertEquals(other, env.configHome());
        assertEquals(home.resolve(".local").resolve("share"), env.dataHome());
    }

    @Test
    void sandboxedFollowsVariable(@TempDir Path home) {
        assertFalse(env(Env.Os.LINUX, home, Map.of()).sandboxed());
        assertTrue(env(Env.Os.LINUX, home, Map.of("INSIDE_MODRINTH_SANDBOX", "1")).sandboxed());
    }
}
