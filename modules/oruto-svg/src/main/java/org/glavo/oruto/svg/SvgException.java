package org.glavo.oruto.svg;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Unchecked exception raised when SVG XML is malformed, invalid, or exceeds configured safety limits.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SvgException extends RuntimeException {
    /// One-based source line number, or `-1` when unavailable.
    private final int line;
    /// Zero-based character offset in the input, or `-1` when unavailable.
    private final int offset;

    /// Creates an exception with no positional metadata.
    public SvgException(String message) {
        this(message, -1, -1, null);
    }

    /// Creates an exception wrapping an underlying cause.
    public SvgException(String message, @Nullable Throwable cause) {
        this(message, -1, -1, cause);
    }

    /// Creates an exception annotated with source line and character offset.
    public SvgException(String message, int line, int offset) {
        this(message, line, offset, null);
    }

    /// Creates an exception with full positional and causal details.
    public SvgException(String message, int line, int offset, @Nullable Throwable cause) {
        super(formatMessage(message, line, offset), cause);
        this.line = line;
        this.offset = offset;
    }

    /// Returns the one-based line number where parsing failed, or `-1` if unknown.
    public int line() {
        return line;
    }

    /// Returns the zero-based character offset where parsing failed, or `-1` if unknown.
    public int offset() {
        return offset;
    }

    /// Appends positional metadata when available.
    private static String formatMessage(String message, int line, int offset) {
        if (line > 0 && offset >= 0) {
            return message + " (line " + line + ", offset " + offset + ")";
        }
        if (line > 0) {
            return message + " (line " + line + ")";
        }
        if (offset >= 0) {
            return message + " (offset " + offset + ")";
        }
        return message;
    }
}
