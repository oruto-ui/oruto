package org.glavo.oruto.app;

import java.util.Objects;
import java.util.ServiceLoader;
import java.util.function.Function;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.SubtreeSnapshotOptions;
import org.glavo.oruto.core.WidgetSnapshot;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.SoftwareRendererProvider;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateless helper capturing and rasterizing mounted widget subtrees into vectors, bitmaps, PNGs, or pinned images.
@NotNullByDefault
final class WidgetSnapshotter {
    /// Utility class.
    private WidgetSnapshotter() {}

    /// Captures a standalone vector snapshot of {@code target} inside {@code owner}.
    static WidgetSnapshot captureScene(ManagedWindow owner, Widget target, SubtreeSnapshotOptions options) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(options, "options");
        return owner.session().runtime().captureSubtreeScene(target, options);
    }

    /// Rasterizes {@code target} into an owned RGBA8 sRGB {@link PixelBuffer}.
    static PixelBuffer rasterize(
            ManagedWindow owner,
            Widget target,
            SubtreeSnapshotOptions options,
            AppAssets assets,
            Function<ManagedWindow, @Nullable SoftwareRendererProvider> cpuProviderLookup
    ) {
        var snapshot = captureScene(owner, target, options);
        if (snapshot.isEmpty()) {
            throw new IllegalArgumentException("Cannot rasterize an empty widget snapshot");
        }
        @Nullable SoftwareRendererProvider provider = cpuProviderLookup.apply(owner);
        if (provider == null) {
            provider = ServiceLoader.load(SoftwareRendererProvider.class).findFirst()
                    .orElseThrow(() -> new IllegalStateException("No SoftwareRendererProvider available"));
        }
        int width = snapshot.physicalWidth();
        int height = snapshot.physicalHeight();
        boolean opaque = options.backgroundColor().alpha() == 1f;
        var buffer = PixelBuffer.allocateHeap(width, height, PixelFormat.RGBA8_UNORM,
                opaque ? AlphaMode.OPAQUE : AlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
        try {
            var resources = assets.renderResources(id -> AppRenderResources.image(owner.session(), id));
            provider.renderToBuffer(snapshot.scene(), resources, buffer.segment(), width, height,
                    buffer.strideBytes(), opaque ? SceneAlphaMode.OPAQUE : SceneAlphaMode.PREMULTIPLIED);
            return buffer;
        } catch (RuntimeException | Error ex) {
            buffer.close();
            throw ex;
        }
    }

    /// Rasterizes {@code target} and encodes the result as PNG bytes.
    static byte[] encodePNG(
            ManagedWindow owner,
            Widget target,
            SubtreeSnapshotOptions options,
            AppAssets assets,
            Function<ManagedWindow, @Nullable SoftwareRendererProvider> cpuProviderLookup
    ) {
        try (var buffer = rasterize(owner, target, options, assets, cpuProviderLookup)) {
            return assets.codecs().encodeToBytes(ImageFormat.PNG, buffer, EncodeOptions.defaults());
        }
    }

    /// Rasterizes {@code target} and pins the resulting bitmap into {@code assets}.
    static ImageResourceId pinImage(
            ManagedWindow owner,
            Widget target,
            SubtreeSnapshotOptions options,
            AppAssets assets,
            Function<ManagedWindow, @Nullable SoftwareRendererProvider> cpuProviderLookup
    ) {
        try (var buffer = rasterize(owner, target, options, assets, cpuProviderLookup)) {
            var alpha = buffer.alphaMode() == AlphaMode.OPAQUE
                    ? SceneAlphaMode.OPAQUE : SceneAlphaMode.PREMULTIPLIED;
            return assets.registerPixels(buffer.width(), buffer.height(), buffer.strideBytes(),
                    ScenePixelFormat.RGBA8_UNORM, alpha, buffer.segment());
        }
    }
}
