package org.glavo.oruto.render.cpu.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Checks the render-cpu module on the test module path.
@NotNullByDefault
class RenderModuleTest {
    /// Scene and base are transitive dependencies. Image is visible only to tests.
    @Test
    void readsRenderingAndImageModules() {
        var tests = getClass().getModule();
        var renderer = ModuleLayer.boot().findModule("org.glavo.oruto.render.cpu").orElseThrow();
        assertTrue(tests.isNamed());
        for (String name : java.util.List.of("org.glavo.oruto.scene", "org.glavo.oruto.base", "org.glavo.oruto.image")) {
            var module = ModuleLayer.boot().findModule(name).orElseThrow();
            assertTrue(tests.canRead(module), name);
            assertEquals(!name.equals("org.glavo.oruto.image"), renderer.canRead(module), name);
            assertTrue(module.isExported(name, tests), name);
        }
    }
}
