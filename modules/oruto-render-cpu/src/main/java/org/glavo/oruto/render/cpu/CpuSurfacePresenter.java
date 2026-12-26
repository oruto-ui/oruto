package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.Surface;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Renders translucent scenes with premultiplied alpha. Use one presenter per render thread.
@SuppressWarnings("exports")
@NotNullByDefault
public final class CpuSurfacePresenter {
    /// Reusable tile storage.
    private final CpuRenderer renderer = new CpuRenderer();
    /// Borrowed resource resolvers.
    private final RenderResources resources;

    /// Creates a presenter for scenes without external resources.
    public CpuSurfacePresenter() {
        this(RenderResources.EMPTY);
    }

    /// Creates a presenter with shared resource resolvers.
    public CpuSurfacePresenter(RenderResources resources) {
        this.resources = Objects.requireNonNull(resources);
    }

    /// Releases retained raster scratch storage between presentations.
    public void hibernate() {
        renderer.trimScratchMemory();
    }

    /// Returns false if the surface cannot supply a frame. Partial damage requires retained pixels.
    public boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage) {
        var capability = surface.queryCapability(SoftwarePresentCapability.class);
        if (capability == null) return false;
        int width = Math.round(scene.viewportSize().width() * scene.scaleFactor());
        int height = Math.round(scene.viewportSize().height() * scene.scaleFactor());
        if (width <= 0 || height <= 0) return false;
        try (var frame = capability.acquireFrame(width, height)) {
            if (frame == null) return false;
            var format = frame.bgraOrder() ? CpuPixelFormat.BGRA8_UNORM : CpuPixelFormat.RGBA8_UNORM;
            var target = CpuRenderTarget.of(frame.pixels(), frame.width(), frame.height(), frame.strideBytes(),
                    format, scene.backgroundColor().alpha() == 1f ? CpuAlphaMode.OPAQUE : CpuAlphaMode.PREMULTIPLIED,
                    ColorSpace.SRGB);
            renderer.render(scene, target, resources, logicalDamage);
            frame.present(renderer.lastRenderedPhysicalDamage());
            return true;
        }
    }

    /// Configures text on the owning presentation thread.
    public void configureText(org.glavo.oruto.scene.SubpixelLayout layout, org.glavo.oruto.scene.GlyphHintingMode hinting) {
        renderer.configureText(layout, hinting);
    }
}
