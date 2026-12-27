package org.glavo.oruto.terminal.spi;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/// Launch arguments, directory, environment overrides and initial character dimensions.
/// An empty argument list selects the platform shell.
@SuppressWarnings("exports")
@NotNullByDefault
public record TerminalPtyConfig(@Unmodifiable List<String> command, @Nullable Path workingDirectory,
                                @Unmodifiable Map<String, String> environment, int columns, int rows,
                                boolean inheritEnvironment) {
    /// Snapshots launch data and rejects values which cannot be represented in native strings.
    public TerminalPtyConfig {
        command = List.copyOf(command);
        environment = Map.copyOf(environment);
        if (columns < 2 || columns > 32767 || rows < 1 || rows > 32767) {
            throw new IllegalArgumentException("Invalid terminal size");
        }
        for (var arg : command) checkString(arg);
        if (!command.isEmpty() && command.getFirst().isEmpty()) throw new IllegalArgumentException("Empty executable");
        environment.forEach((key, value) -> {
            if (key.isEmpty() || key.contains("=")) throw new IllegalArgumentException("Invalid environment key");
            checkString(key);
            checkString(value);
        });
    }

    /// Rejects embedded native string terminators.
    private static void checkString(String value) {
        if (value.indexOf(0) >= 0) throw new IllegalArgumentException("Embedded NUL");
    }

    /// Launches the given program with the inherited environment at 80 by 24.
    public TerminalPtyConfig(List<String> command) { this(command, null, Map.of(), 80, 24, true); }

    /// Launches the default shell.
    public TerminalPtyConfig() { this(List.of()); }
}
