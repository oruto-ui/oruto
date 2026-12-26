package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import java.nio.file.*;

/// Side-effect-free system runtime diagnostic.
@NotNullByDefault
public final class Win32GameInputProbe {
    /// No runtime initialization.
    private Win32GameInputProbe() {}
    /// Checks installed system files without loading application-local DLLs.
    public static boolean isRuntimePresent() {
        @Nullable String root = System.getenv("SystemRoot");
        if (root == null) return false;
        var system = Path.of(root, "System32");
        return Files.isRegularFile(system.resolve("GameInputRedist.dll")) || Files.isRegularFile(system.resolve("GameInput.dll"));
    }
}
