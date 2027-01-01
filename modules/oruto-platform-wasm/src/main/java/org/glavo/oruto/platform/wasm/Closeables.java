package org.glavo.oruto.platform.wasm;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Ordered teardown for browser bindings with nested-finally failure semantics.
@NotNullByDefault
final class Closeables {
    /// Static cleanup helper.
    private Closeables() {
    }

    /// Closes every present binding in order and propagates the last failure.
    static void closeAll(@Nullable AutoCloseable... resources) {
        @Nullable Throwable last = null;
        for (@Nullable var resource : resources) {
            if (resource == null) continue;
            try {
                resource.close();
            } catch (Throwable failure) {
                last = failure;
            }
        }
        if (last instanceof Error error) throw error;
        if (last instanceof RuntimeException failure) throw failure;
        if (last != null) throw new IllegalStateException(last);
    }
}
