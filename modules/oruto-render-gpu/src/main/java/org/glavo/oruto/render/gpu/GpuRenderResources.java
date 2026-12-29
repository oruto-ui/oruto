package org.glavo.oruto.render.gpu;

import org.glavo.oruto.scene.GlyphColorResolver;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// External resource lookups for one scene.
@NotNullByDefault
public record GpuRenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs,
        GlyphColorResolver colors, GpuExternalSurfaceResolver externals) {
    /// Keeps external surfaces disabled.
    public GpuRenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs, GlyphColorResolver colors) {
        this(images, glyphs, colors, GpuExternalSurfaceResolver.EMPTY);
    }

    /// Uses monochrome outlines only.
    public GpuRenderResources(ImageResourceResolver images, GlyphOutlineResolver glyphs) {
        this(images, glyphs, GlyphColorResolver.EMPTY);
    }

    /// For scenes without external data.
    public static final GpuRenderResources EMPTY = new GpuRenderResources(ImageResourceResolver.EMPTY, GlyphOutlineResolver.EMPTY);

    /// Requires all lookup services.
    public GpuRenderResources {
        Objects.requireNonNull(images);
        Objects.requireNonNull(glyphs);
        Objects.requireNonNull(colors);
        Objects.requireNonNull(externals);
    }
}
