package org.glavo.oruto.win32.abi;

import java.lang.foreign.Arena;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves Windows system DLL paths strictly under {@code %SystemRoot%\System32} to prevent
/// untrusted search-order DLL hijacking.
@NotNullByDefault
public final class Win32Libraries {
    /// Fallback Windows installation root when {@code SystemRoot} is unset or blank.
    private static final String DEFAULT_SYSTEM_ROOT = "C:\\Windows";

    /// Static helpers only.
    private Win32Libraries() {}

    /// Returns the active {@code SystemRoot} path, falling back to {@code C:\Windows}.
    public static String systemRoot() {
        @Nullable String root = System.getenv("SystemRoot");
        return root == null || root.isBlank() ? DEFAULT_SYSTEM_ROOT : root;
    }

    /// Returns the resolved {@code %SystemRoot%\System32} directory path.
    public static Path system32Dir() {
        return Path.of(systemRoot(), "System32");
    }

    /// Resolves {@code dllName} under {@code %SystemRoot%\System32}.
    public static Path system32Dll(String dllName) {
        Objects.requireNonNull(dllName, "dllName");
        return Path.of(systemRoot(), "System32", dllName);
    }

    /// Loads {@code dllName} directly from {@code %SystemRoot%\System32} into {@code arena}.
    @SuppressWarnings("restricted")
    public static SymbolLookup loadSystem32(String dllName, Arena arena) {
        Objects.requireNonNull(arena, "arena");
        return SymbolLookup.libraryLookup(system32Dll(dllName), arena);
    }
}
