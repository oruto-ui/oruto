package org.glavo.oruto.text;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.FontFace;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Client-assigned rendering identity and its corresponding immutable face.
@SuppressWarnings("exports")
@NotNullByDefault
public record FontEntry(FontResourceId id, FontFace face, boolean syntheticBold, float syntheticObliqueSkew) {
    /// Uses the face without synthetic styling.
    public FontEntry(FontResourceId id, FontFace face) {
        this(id, face, false, 0);
    }

    /// Requires both the identity and face.
    public FontEntry {
        Objects.requireNonNull(id);
        Objects.requireNonNull(face);
        if (!Float.isFinite(syntheticObliqueSkew)) throw new IllegalArgumentException("Invalid font skew");
    }
}
