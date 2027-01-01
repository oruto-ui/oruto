package org.glavo.oruto.terminal.pty;

import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.terminal.pty.internal.posix.PosixPTYTransport;
import org.glavo.oruto.terminal.pty.internal.win32.ConPTYTransport;
import org.glavo.oruto.terminal.spi.TerminalPTYConfig;
import org.glavo.oruto.terminal.spi.TerminalPTYProvider;
import org.glavo.oruto.terminal.spi.TerminalTransport;
import org.glavo.oruto.win32.abi.WindowsABI;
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
@NotNullByDefault
public final class NativeTerminalPTYProvider implements TerminalPTYProvider {
    /// Host family determines both process argument and environment conventions.
    private static final String OS = System.getProperty("os.name", "");
    /// Selects the ConPTY backend without loading its bindings on Unix.
    private static final boolean WINDOWS = HostEnvironmentInfo.isWindows(OS);

    /// Creates a provider without loading any native libraries.
    public NativeTerminalPTYProvider() {}

    /// Stable selection identifier.
    @Override public String id() { return "native-pty"; }

    /// Prefers the platform implementation over fallback providers.
    @Override public int priority() { return 100; }

    /// Tests symbol availability without opening a terminal or starting a child.
    @Override public boolean isAvailable() {
        try {
            if (WINDOWS) return WindowsABI.isSupported() && ConPTYTransport.available();
            return (HostEnvironmentInfo.isDesktopUnix(OS) || HostEnvironmentInfo.isMacOS(OS))
                    && ValueLayout.ADDRESS.byteSize() == 8
                    && !HostEnvironmentInfo.isAndroidRuntime()
                    && PosixPTYTransport.available();
        } catch (LinkageError | RuntimeException unavailable) {
            return false;
        }
    }

    /// Uses a default shell only for an empty command. Supplied arguments are passed directly.
    @Override public TerminalTransport spawn(TerminalPTYConfig config) throws IOException {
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
        var resolved = new TerminalPTYConfig(command, config.workingDirectory(), env,
                config.columns(), config.rows(), false);
        return WINDOWS ? ConPTYTransport.spawn(resolved) : PosixPTYTransport.spawn(resolved);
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
