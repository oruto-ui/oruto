package cloud.oruto.render.cpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Frame-local lookup services.
@SuppressWarnings("exports")
@NotNullByDefault
public record RenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs) {
    /// Skips images and glyphs.
    public static final RenderResources EMPTY = new RenderResources(ImageResourceResolver.EMPTY, GlyphOutlineResolver.EMPTY);

    /// Requires both lookup services.
    public RenderResources {
        Objects.requireNonNull(images);
        Objects.requireNonNull(glyphs);
    }
}
