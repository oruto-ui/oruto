package org.glavo.oruto.core.font;

import org.jetbrains.annotations.*;
import org.glavo.oruto.font.*;
import java.io.*;
import java.lang.foreign.MemorySegment;
import java.nio.file.*;
import java.util.Objects;
import java.util.function.Supplier;

/// CSS face declaration. Supplier storage must remain readable across threads until the manager closes.
@SuppressWarnings("exports")
@NotNullByDefault
public record WebFontFaceSource(String familyName, FontStyle style, @Nullable UnicodeRangeSet unicodeRange,
                                int faceIndex, Supplier<MemorySegment> supplier) {
    public WebFontFaceSource {
        if (familyName.isBlank() || faceIndex < 0) throw new IllegalArgumentException("Invalid web font source");
        Objects.requireNonNull(style);
        Objects.requireNonNull(supplier);
    }

    /// Snapshots mutable input without opening its font container.
    public static WebFontFaceSource ofBytes(String family, FontStyle style, @Nullable UnicodeRangeSet range, byte[] data) {
        return ofBytes(family, style, range, 0, data);
    }

    /// Selects a face inside an owned copy of a font collection.
    public static WebFontFaceSource ofBytes(String family, FontStyle style, @Nullable UnicodeRangeSet range,
                                             int faceIndex, byte[] data) {
        var segment = MemorySegment.ofArray(data.clone()).asReadOnly();
        return new WebFontFaceSource(family, style, range, faceIndex, () -> segment);
    }

    /// Defers all file access until a matching character is requested.
    public static WebFontFaceSource ofPath(String family, FontStyle style, @Nullable UnicodeRangeSet range, Path path) {
        return ofPath(family, style, range, 0, path);
    }

    /// Selects a face by directory index when first requested.
    public static WebFontFaceSource ofPath(String family, FontStyle style, @Nullable UnicodeRangeSet range,
                                            int faceIndex, Path path) {
        return new WebFontFaceSource(family, style, range, faceIndex, () -> {
            try {
                return MemorySegment.ofArray(Files.readAllBytes(path)).asReadOnly();
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        });
    }
}
