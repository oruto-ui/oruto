package org.glavo.oruto.tui.spi;

import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Supported ANSI color fidelity levels.
@SuppressWarnings("exports")
@NotNullByDefault
public enum TerminalColorProfile {
    /// 24-bit RGB SGR sequences (`38;2;r;g;b` / `48;2;r;g;b`).
    TRUECOLOR,
    /// 256-color indexed SGR sequences (`38;5;n` / `48;5;n`).
    ANSI_256,
    /// Classic 16-color ANSI SGR sequences.
    ANSI_16,
    /// No color SGR codes; structural text attributes remain active.
    MONOCHROME;

    /// Detects the active terminal color capability from the current process environment.
    public static TerminalColorProfile detectFromEnvironment() {
        return detectFrom(System.getenv());
    }

    /// Detects color capability from an explicit environment variable map.
    public static TerminalColorProfile detectFrom(Map<String, String> env) {
        @Nullable String noColor = env.get("NO_COLOR");
        if (noColor != null && !noColor.isEmpty()) {
            return MONOCHROME;
        }
        @Nullable String colorTerm = env.get("COLORTERM");
        if (colorTerm != null) {
            String lower = colorTerm.toLowerCase(Locale.ROOT);
            if (lower.contains("truecolor") || lower.contains("24bit")) {
                return TRUECOLOR;
            }
        }
        if (isNonBlank(env.get("WT_SESSION"))
                || isNonBlank(env.get("KITTY_WINDOW_ID"))
                || isNonBlank(env.get("TERM_PROGRAM"))) {
            return TRUECOLOR;
        }
        @Nullable String term = env.get("TERM");
        if (term != null && term.toLowerCase(Locale.ROOT).contains("256color")) {
            return ANSI_256;
        }
        return ANSI_16;
    }

    /// Checks whether an environment variable carries a non-blank value.
    private static boolean isNonBlank(@Nullable String value) {
        return value != null && !value.isBlank();
    }
}
