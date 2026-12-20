package com.wrapped.scan;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "WRAPPED_DEMO_BUILD", matches = ".+")
class DemoPcBuild {
    @Test
    void buildFakePc() throws Exception {
        Path root = Path.of(System.getenv("WRAPPED_DEMO_BUILD")).toAbsolutePath().normalize();
        if (!root.toString().replace('\\', '/').endsWith(".superpowers/demo")) {
            throw new IllegalStateException("Refusing to build outside .superpowers/demo: " + root);
        }
        DemoPc.build(root);
        System.out.println(DemoPc.readme(root));
    }
}
