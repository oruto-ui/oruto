package org.glavo.oruto.tui;

import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import org.glavo.oruto.tui.spi.TerminalSize;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider exposing {@link TuiPlatformHost} under id {@code "tui"} and kind {@link PlatformHostKind#TERMINAL}.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TuiPlatformHostProvider implements PlatformHostProvider {
    /// Public no-arg constructor required for {@link java.util.ServiceLoader} and AOT discovery.
    public TuiPlatformHostProvider() {}

    @Override
    public String id() {
        return "tui";
    }

    @Override
    public PlatformHostKind kind() {
        return PlatformHostKind.TERMINAL;
    }

    @Override
    public int priority() {
        return 5;
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    /// Opens the configured terminal dimensions and optional transport.
    @Override
    public PlatformHost create(@Unmodifiable Map<String, String> options) {
        int cols = parsePositive(options.get("tui.cols"), 80);
        int rows = parsePositive(options.get("tui.rows"), 24);
        return TuiPlatformHost.openDefault(new TerminalSize(cols, rows), options.get("tui.transport"));
    }

    /// Parses a positive integer option, falling back to {@code defaultValue} when absent.
    private static int parsePositive(@Nullable String value, int defaultValue) {
        if (value == null || value.isBlank()) return defaultValue;
        int parsed = Integer.parseInt(value.trim());
        if (parsed < 1) {
            throw new IllegalArgumentException("Expected positive integer option, got: " + value);
        }
        return parsed;
    }
}
