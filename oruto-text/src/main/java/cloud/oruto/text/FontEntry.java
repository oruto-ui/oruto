package cloud.oruto.text;

import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.font.FontFace;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Client-assigned rendering identity and its corresponding immutable face.
@SuppressWarnings("exports")
@NotNullByDefault
public record FontEntry(FontResourceId id, FontFace face) {
    /// Requires both the identity and face.
    public FontEntry {
        Objects.requireNonNull(id);
        Objects.requireNonNull(face);
    }
}
