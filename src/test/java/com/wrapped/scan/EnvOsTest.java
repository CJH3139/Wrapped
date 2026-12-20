package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class EnvOsTest {
    @Test
    void osNamesResolve() {
        assertEquals(Env.Os.MAC, Env.osOf("Mac OS X"));
        assertEquals(Env.Os.MAC, Env.osOf("Darwin"));
        assertEquals(Env.Os.WINDOWS, Env.osOf("Windows 10"));
        assertEquals(Env.Os.LINUX, Env.osOf("Linux"));
    }
}
