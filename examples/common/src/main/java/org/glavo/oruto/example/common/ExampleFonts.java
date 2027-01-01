package org.glavo.oruto.example.common;

import org.glavo.oruto.app.AppAssets;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.font.WebFontFaceSource;
import org.glavo.oruto.font.FontStyle;
import org.glavo.oruto.font.UnicodeRangeSet;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Window-local font catalog backed by {@link AppAssets}, adding the bundled Mongolian OFL face and mono stack.
@NotNullByDefault
public final class ExampleFonts implements AutoCloseable {
    /// Default monospace coding stack with automatic fallback.
    private static final List<String> MONO_STACK =
            List.of("JetBrains Mono", "Cascadia Code", "Fira Code", "Consolas", "monospace", "system-ui");

    /// Shared underlying asset store.
    private final AppAssets assets;
    /// Whether {@link #close()} owns closing {@link #assets}.
    private final boolean ownsAssets;
    /// Default UI fallback chain retained as a safe fallback on fontless hosts.
    private final FontFallbackChain defaultChain;

    /// Initializes fonts using an owned {@link AppAssets} instance.
    public ExampleFonts(ResourceLifecycleTracker tracker, @Nullable SystemFontProvider provider) {
        this(new AppAssets(tracker, provider), true);
    }

    /// Creates a view sharing an existing {@link AppAssets} store and {@link FontManager} without owning {@code assets}.
    public static ExampleFonts sharing(AppAssets assets) {
        return new ExampleFonts(assets, false);
    }

    /// Wraps an existing {@link AppAssets} store without taking ownership of closing it.
    ExampleFonts(AppAssets assets, boolean ownsAssets) {
        this.assets = Objects.requireNonNull(assets, "assets");
        this.ownsAssets = ownsAssets;
        try {
            assets.fontManager().registerWebFont(new WebFontFaceSource("Noto Sans Mongolian",
                    new FontStyle(400, 5, false, false, false),
                    UnicodeRangeSet.of(0x1800, 0x18af), 0, ExampleFonts::mongolianFont));
            this.defaultChain = assets.fontChain(Locale.getDefault());
        } catch (RuntimeException | Error failure) {
            if (ownsAssets) assets.close();
            throw failure;
        }
    }

    /// Loads the bundled OFL Mongolian font lazily when Mongolian code points are shaped.
    private static MemorySegment mongolianFont() {
        try (var stream = ExampleFonts.class.getResourceAsStream("fonts/NotoSansMongolian-Regular.ttf")) {
            if (stream == null) throw new IllegalStateException("Missing Mongolian font resource");
            return MemorySegment.ofArray(stream.readAllBytes()).asReadOnly();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /// Returns the backing {@link AppAssets} store.
    AppAssets assets() {
        return assets;
    }

    /// Resolves the UI font fallback chain for the requested locale.
    public FontFallbackChain chain(Locale locale) {
        return assets.fontChain(locale);
    }

    /// Resolves a monospace font fallback chain for code snippets and shortcuts.
    public FontFallbackChain monoChain(Locale locale) {
        try {
            return assets.fontManager().resolveChain(MONO_STACK, 400, FontSlant.NORMAL, FontSynthesis.ALL, locale);
        } catch (IllegalStateException unavailable) {
            return defaultChain;
        }
    }

    /// Shared font manager exposed to text widgets and controls via the UI environment.
    public FontManager manager() {
        return assets.fontManager();
    }

    /// Composes application images with color emoji bitmaps and glyph outlines.
    public SceneRenderResources resources(ImageResourceResolver images) {
        return new SceneRenderResources(assets.fontManager().composeImageResolver(images),
                assets.fontManager().outlineResolver(), assets.fontManager().colorResolver());
    }

    /// Releases the owned {@link AppAssets} store when created standalone.
    @Override
    public void close() {
        if (ownsAssets) assets.close();
    }
}
