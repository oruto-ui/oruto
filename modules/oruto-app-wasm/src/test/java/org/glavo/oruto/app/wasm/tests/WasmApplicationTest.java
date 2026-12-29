package org.glavo.oruto.app.wasm.tests;

import org.glavo.oruto.app.wasm.WasmApplication;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Setup failure and release order before the browser context exists.
@NotNullByDefault
final class WasmApplicationTest {
    /// Closing a failed application does not run cleanup twice.
    @Test void failedSetup() {
        var app = new WasmApplication();
        var trace = new StringBuilder();
        app.onClose(() -> trace.append("first"));
        app.onClose(() -> {
            trace.append("second");
            throw new IllegalStateException("release");
        });
        var failure = assertThrows(IllegalArgumentException.class, () ->
                app.start("test", "missing-slash", "cpu", SceneRenderResources.EMPTY, (_, _, _) -> fail()));
        assertEquals(1, failure.getSuppressed().length);
        app.close();
        assertEquals("secondfirst", trace.toString());
        assertThrows(IllegalStateException.class, () -> app.onClose(() -> fail()));
    }
}
