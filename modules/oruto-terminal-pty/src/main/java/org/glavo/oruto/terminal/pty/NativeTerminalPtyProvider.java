package org.glavo.oruto.terminal.pty;

import org.glavo.oruto.terminal.pty.internal.posix.PosixPtyTransport;
import org.glavo.oruto.terminal.pty.internal.win32.ConPtyTransport;
import org.glavo.oruto.terminal.spi.TerminalPtyConfig;
import org.glavo.oruto.terminal.spi.TerminalPtyProvider;
import org.glavo.oruto.terminal.spi.TerminalTransport;
import org.glavo.oruto.win32.abi.WindowsAbi;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// Spawns local interactive processes using the operating system's pseudo terminal facilities.
@SuppressWarnings("exports")
@NotNullByDefault
public final class NativeTerminalPtyProvider implements TerminalPtyProvider {
    /// Host family determines both process argument and environment conventions.
    private static final String OS = System.getProperty("os.name", "");
    /// Selects the ConPTY backend without loading its bindings on Unix.
    private static final boolean WINDOWS = OS.startsWith("Windows");

    /// Creates a provider without loading any native libraries.
    public NativeTerminalPtyProvider() {}

    /// Stable selection identifier.
    @Override public String id() { return "native-pty"; }

    /// Prefers the platform implementation over fallback providers.
    @Override public int priority() { return 100; }

    /// Tests symbol availability without opening a terminal or starting a child.
    @Override public boolean isAvailable() {
        try {
            if (WINDOWS) return WindowsAbi.isSupported() && ConPtyTransport.available();
            return (OS.equals("Linux") || OS.equals("Mac OS X") || OS.equals("FreeBSD"))
                    && ValueLayout.ADDRESS.byteSize() == 8
                    && !System.getProperty("java.runtime.name", "").contains("Android")
                    && PosixPtyTransport.available();
        } catch (LinkageError | RuntimeException unavailable) {
            return false;
        }
    }

    /// Uses a default shell only for an empty command. Supplied arguments are passed directly.
    @Override public TerminalTransport spawn(TerminalPtyConfig config) throws IOException {
        if (!isAvailable()) throw new IOException("Native pseudo terminals are unavailable on " + OS);
        var command = config.command().isEmpty() ? List.of(defaultShell()) : config.command();
        Map<String, String> env = WINDOWS ? new TreeMap<>(String.CASE_INSENSITIVE_ORDER) : new HashMap<>();
        if (config.inheritEnvironment()) {
            System.getenv().forEach((key, value) -> {
                if (!key.startsWith("=")) env.put(key, value);
            });
        }
        env.put("TERM", "xterm-256color");
        env.put("COLORTERM", "truecolor");
        env.putAll(config.environment());
        var resolved = new TerminalPtyConfig(command, config.workingDirectory(), env,
                config.columns(), config.rows(), false);
        return WINDOWS ? ConPtyTransport.spawn(resolved) : PosixPtyTransport.spawn(resolved);
    }

    /// Finds the preferred interactive shell using the host's executable search path.
    private static String defaultShell() {
        if (!WINDOWS) {
            @Nullable var shell = System.getenv("SHELL");
            return shell != null && Files.isExecutable(Path.of(shell)) && Files.isRegularFile(Path.of(shell))
                    ? shell : "/bin/sh";
        }
        @Nullable String path = System.getenv("PATH");
        if (path != null) {
            for (var executable : List.of("pwsh.exe", "powershell.exe")) {
                for (String directory : path.split(";")) {
                    if (directory.isBlank()) continue;
                    try {
                        var file = Path.of(directory.replace("\"", ""), executable);
                        if (Files.isRegularFile(file)) return file.toString();
                    } catch (InvalidPathException ignored) {
                        // An invalid search directory does not invalidate later entries.
                    }
                }
            }
        }
        return "cmd.exe";
    }
}
