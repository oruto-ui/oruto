package org.glavo.oruto.scene.resource;

import org.glavo.oruto.scene.GlyphColorResolver;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Frame-local lookup services shared across software and GPU renderers.
@NotNullByDefault
public record SceneRenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs,
                                   GlyphColorResolver colors, ExternalSurfaceResolver externals) {
    /// Skips images, glyphs, color artwork, and external surfaces.
    public static final SceneRenderResources EMPTY =
            new SceneRenderResources(ImageResourceResolver.EMPTY, GlyphOutlineResolver.EMPTY);

    /// Keeps external surfaces disabled.
    public SceneRenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs,
                                GlyphColorResolver colors) {
        this(images, glyphs, colors, ExternalSurfaceResolver.EMPTY);
    }

    /// Uses monochrome outlines only.
    public SceneRenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs) {
        this(images, glyphs, GlyphColorResolver.EMPTY);
    }

    /// Requires all lookup services.
    public SceneRenderResources {
        Objects.requireNonNull(images, "images");
        Objects.requireNonNull(glyphs, "glyphs");
        Objects.requireNonNull(colors, "colors");
        Objects.requireNonNull(externals, "externals");
    }
}
