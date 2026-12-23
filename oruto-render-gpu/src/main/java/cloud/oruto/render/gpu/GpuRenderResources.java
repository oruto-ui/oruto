package cloud.oruto.render.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// External resource lookups for one scene.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuRenderResources(GpuImageResolver images, GpuGlyphOutlineResolver glyphs) {
    /// For scenes without external data.
    public static final GpuRenderResources EMPTY = new GpuRenderResources(GpuImageResolver.EMPTY, GpuGlyphOutlineResolver.EMPTY);

    /// Requires both lookup services.
    public GpuRenderResources {
        Objects.requireNonNull(images);
        Objects.requireNonNull(glyphs);
    }
}
