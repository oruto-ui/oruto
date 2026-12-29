package org.glavo.oruto.app;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.text.FontFallbackChain;
import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared fonts and immutable image preloads. Close only after all derived sessions have closed.
@NotNullByDefault
public final class SharedAppAssets implements AutoCloseable {
    /// Independently pinned catalog with image IDs from 1 through 999,999.
    private final AppAssets catalog;

    /// Discovers local system fonts and default codecs once.
    public SharedAppAssets() { this(null); }

    /// Uses a host font provider when available.
    public SharedAppAssets(@Nullable SystemFontProvider provider) {
        this(provider, ImageCodecRegistry.createDefault());
    }

    /// Uses a configured registry shared by all derived stores.
    public SharedAppAssets(@Nullable SystemFontProvider provider, ImageCodecRegistry codecs) {
        catalog = new AppAssets(new ResourceLifecycleTracker(), provider, codecs, true);
    }

    /// Foundation for session-local resource overlays.
    AppAssets store() { return catalog; }

    /// Shared font discovery and registration.
    public FontManager fontManager() { return catalog.fontManager(); }

    /// Shared image decoders and encoders.
    public ImageCodecRegistry codecs() { return catalog.codecs(); }

    /// Resolves the default UI fallback chain.
    public FontFallbackChain fontChain(Locale locale) { return catalog.fontChain(locale); }

    /// Resolves the UI fallback chain with an optional preferred family.
    public FontFallbackChain fontChain(Locale locale, @Nullable String family) {
        return catalog.fontChain(locale, family);
    }

    /// Registers a font until this catalog closes.
    public FontFace registerFont(byte[] bytes) { return catalog.registerFont(bytes); }

    /// Reads a font without closing the stream.
    public FontFace registerFont(InputStream in) throws IOException { return catalog.registerFont(in); }

    /// Looks up a registered font.
    public @Nullable FontFace resolveFontFace(FontResourceId id) { return catalog.resolveFontFace(id); }

    /// Decodes and pins an image for all sessions.
    public ImageResourceId loadImage(byte[] bytes) { return catalog.loadImage(bytes); }

    /// Loads and pins an image from disk.
    public ImageResourceId loadImage(Path path) throws IOException { return catalog.loadImage(path); }

    /// Reads and pins an image without closing the stream.
    public ImageResourceId loadImage(InputStream in) throws IOException { return catalog.loadImage(in); }

    /// Pins an immutable copy of raw pixel rows.
    public ImageResourceId registerPixels(int width, int height, int strideBytes, ScenePixelFormat format,
                                          SceneAlphaMode alphaMode, MemorySegment pixels) {
        return catalog.registerPixels(width, height, strideBytes, format, alphaMode, pixels);
    }

    /// Resolves a pinned image while the catalog is open.
    public @Nullable SceneImageView image(ImageResourceId id) { return catalog.resolveImage(id); }

    /// Releases shared fonts and all preloaded images.
    @Override
    public void close() { catalog.close(); }
}
