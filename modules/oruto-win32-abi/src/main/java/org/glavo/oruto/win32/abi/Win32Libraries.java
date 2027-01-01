package org.glavo.oruto.win32.abi;

import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves Windows system DLL paths strictly under {@code %SystemRoot%\System32} to prevent
/// untrusted search-order DLL hijacking.
///
/// This helper performs no restricted FFM calls; callers pass the returned path to
/// {@link java.lang.foreign.SymbolLookup#libraryLookup}.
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
}
