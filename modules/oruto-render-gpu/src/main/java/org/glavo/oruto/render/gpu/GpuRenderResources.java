package org.glavo.oruto.render.gpu;

import org.glavo.oruto.scene.GlyphColorResolver;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// External resource lookups for one scene.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuRenderResources(GpuImageResolver images, GpuGlyphOutlineResolver glyphs,
        GlyphColorResolver colors, GpuExternalSurfaceResolver externals) {
    /// Keeps external surfaces disabled.
    public GpuRenderResources(GpuImageResolver images, GpuGlyphOutlineResolver glyphs, GlyphColorResolver colors) {
        this(images, glyphs, colors, GpuExternalSurfaceResolver.EMPTY);
    }

    /// Uses monochrome outlines only.
    public GpuRenderResources(GpuImageResolver images, GpuGlyphOutlineResolver glyphs) {
        this(images, glyphs, GlyphColorResolver.EMPTY);
    }

    /// For scenes without external data.
    public static final GpuRenderResources EMPTY = new GpuRenderResources(GpuImageResolver.EMPTY, GpuGlyphOutlineResolver.EMPTY);

    /// Requires both lookup services.
    public GpuRenderResources {
        Objects.requireNonNull(images);
        Objects.requireNonNull(glyphs);
        Objects.requireNonNull(colors);
        Objects.requireNonNull(externals);
    }
}
