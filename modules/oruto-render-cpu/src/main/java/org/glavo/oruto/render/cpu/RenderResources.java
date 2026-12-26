package org.glavo.oruto.render.cpu;

import org.glavo.oruto.scene.GlyphColorResolver;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Frame-local lookup services.
@SuppressWarnings("exports")
@NotNullByDefault
public record RenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs,
        GlyphColorResolver colors, ExternalSurfaceResolver externals) {
    /// Keeps external surfaces disabled.
    public RenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs, GlyphColorResolver colors) {
        this(images, glyphs, colors, ExternalSurfaceResolver.EMPTY);
    }

    /// Uses monochrome outlines only.
    public RenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs) {
        this(images, glyphs, GlyphColorResolver.EMPTY);
    }

    /// Skips images and glyphs.
    public static final RenderResources EMPTY = new RenderResources(ImageResourceResolver.EMPTY, GlyphOutlineResolver.EMPTY);

    /// Requires both lookup services.
    public RenderResources {
        Objects.requireNonNull(images);
        Objects.requireNonNull(glyphs);
        Objects.requireNonNull(colors);
        Objects.requireNonNull(externals);
    }
}
