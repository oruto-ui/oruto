package org.glavo.oruto.render.gpu;

import org.glavo.oruto.scene.GlyphColorResolver;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// External resource lookups for one scene.
@NotNullByDefault
public record GPURenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs,
        GlyphColorResolver colors, GPUExternalSurfaceResolver externals) {
    /// Keeps external surfaces disabled.
    public GPURenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs, GlyphColorResolver colors) {
        this(images, glyphs, colors, GPUExternalSurfaceResolver.EMPTY);
    }

    /// Uses monochrome outlines only.
    public GPURenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs) {
        this(images, glyphs, GlyphColorResolver.EMPTY);
    }

    /// For scenes without external data.
    public static final GPURenderResources EMPTY = new GPURenderResources(ImageResourceResolver.EMPTY, GlyphOutlineResolver.EMPTY);

    /// Requires all lookup services.
    public GPURenderResources {
        Objects.requireNonNull(images);
        Objects.requireNonNull(glyphs);
        Objects.requireNonNull(colors);
        Objects.requireNonNull(externals);
    }
}
