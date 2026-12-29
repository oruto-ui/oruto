package org.glavo.oruto.app;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.host.DirectorySystemFontProvider;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.resource.ExternalSurfaceResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.svg.SvgDocument;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Unified font, decoded image, SVG, and resource-lifetime store shared across windows and presenters.
@NotNullByDefault
public final class AppAssets implements AutoCloseable {
    /// Default UI family stack deferring script fallback selection to {@link FontManager}.
    private static final @Unmodifiable List<String> UI_STACK = List.of("system-ui");

    /// Owns one pinned decoded image snapshot and its managed native storage arena.
    @NotNullByDefault
    private static final class ImageEntry {
        /// Immutable pixel view backed by {@link #arena}.
        final SceneImageView view;
        /// Shared arena released when the lifecycle tracker reclaims this image.
        final Arena arena;
        /// Guards against double unpinning.
        final AtomicBoolean released = new AtomicBoolean();

        /// Binds a view to the arena that owns its backing memory.
        ImageEntry(SceneImageView view, Arena arena) {
            this.view = view;
            this.arena = arena;
        }
    }

    /// Lifecycle tracker keeping fonts and images pinned until rendering finishes.
    private final ResourceLifecycleTracker tracker;
    /// Shared font catalog and fallback resolver.
    private final FontManager fontManager;
    /// Default fallback chain retained for hosts with no installed system fonts.
    private final FontFallbackChain defaultChain;
    /// Codec registry initialized with built-in PNG/QOI codecs plus discovered service providers.
    private final ImageCodecRegistry codecs;
    /// Monotonic identifier allocator separated from application-defined IDs.
    private final AtomicLong nextImageId;
    /// Exclusive upper bound for the store's image namespace.
    private final long imageLimit;
    /// Borrowed foundation, absent when this store owns the font manager.
    private final @Nullable AppAssets foundation;
    /// Active pinned images keyed by resource identifier.
    private final ConcurrentMap<ImageResourceId, ImageEntry> images = new ConcurrentHashMap<>();
    /// Prevents use after teardown.
    private final AtomicBoolean closed = new AtomicBoolean();

    /// Creates an asset store wired to the given tracker and optional platform system font provider.
    public AppAssets(ResourceLifecycleTracker tracker, @Nullable SystemFontProvider systemFonts) {
        this(tracker, systemFonts, ImageCodecRegistry.createDefault());
    }

    /// Creates an asset store with an explicit image codec registry.
    public AppAssets(ResourceLifecycleTracker tracker, @Nullable SystemFontProvider systemFonts,
                     ImageCodecRegistry codecs) {
        this(tracker, systemFonts, codecs, false);
    }

    /// Creates a store owning its fonts and optionally reserving the low range of image IDs.
    AppAssets(ResourceLifecycleTracker tracker, @Nullable SystemFontProvider systemFonts,
              ImageCodecRegistry codecs, boolean shared) {
        foundation = null;
        nextImageId = new AtomicLong(shared ? 1 : 1_000_001L);
        imageLimit = shared ? 1_000_000L : Long.MAX_VALUE;
        this.tracker = Objects.requireNonNull(tracker, "tracker");
        this.codecs = Objects.requireNonNull(codecs, "codecs");
        var provider = systemFonts == null ? DirectorySystemFontProvider.systemDefault() : systemFonts;
        this.fontManager = new FontManager(provider, tracker);
        fontManager.setSvgGlyphRenderer(new org.glavo.oruto.app.OpenTypeSvgGlyphRenderer());
        try {
            ensurePrimaryFace();
            this.defaultChain = fontManager.resolveChain(UI_STACK, 400,
                    FontSlant.NORMAL, FontSynthesis.ALL, Locale.getDefault());
        } catch (RuntimeException | Error ex) {
            fontManager.close();
            throw ex;
        }
    }

    /// Borrows shared fonts and preloads while keeping new images local to the supplied tracker.
    public static AppAssets derived(ResourceLifecycleTracker tracker, SharedAppAssets shared) {
        return new AppAssets(tracker, shared.store());
    }

    /// Shares font registrations for the lifetime of the foundation.
    private AppAssets(ResourceLifecycleTracker tracker, AppAssets foundation) {
        foundation.ensureOpen();
        this.tracker = Objects.requireNonNull(tracker);
        this.foundation = foundation;
        tracker.borrowPinnedResourcesFrom(foundation.tracker);
        nextImageId = new AtomicLong(1_000_000L);
        imageLimit = Long.MAX_VALUE;
        fontManager = foundation.fontManager;
        defaultChain = foundation.defaultChain;
        codecs = foundation.codecs;
    }

    /// Returns the shared font manager.
    public FontManager fontManager() {
        return fontManager;
    }

    /// Returns the image codec registry backing decoding and PNG encoding.
    public ImageCodecRegistry codecs() {
        return codecs;
    }

    /// Resolves the UI font fallback chain for the given locale.
    public FontFallbackChain fontChain(Locale locale) {
        return fontChain(locale, null);
    }

    /// Resolves a font fallback chain favoring {@code preferredFamily} when non-blank.
    public FontFallbackChain fontChain(Locale locale, @Nullable String preferredFamily) {
        Objects.requireNonNull(locale, "locale");
        List<String> families;
        if (preferredFamily == null || preferredFamily.isBlank()) {
            families = UI_STACK;
        } else {
            var list = new ArrayList<String>(2);
            list.add(preferredFamily);
            list.add("system-ui");
            families = List.copyOf(list);
        }
        try {
            return fontManager.resolveChain(families, 400, FontSlant.NORMAL, FontSynthesis.ALL, locale);
        } catch (IllegalStateException unavailable) {
            return defaultChain;
        }
    }

    /// Registers an SFNT face. In derived stores the face lives until the shared foundation closes.
    public FontFace registerFont(byte[] sfntBytes) {
        ensureOpen();
        Objects.requireNonNull(sfntBytes, "sfntBytes");
        var face = FontFace.parse(MemorySegment.ofArray(sfntBytes.clone()));
        fontManager.registerFace(face);
        return face;
    }

    /// Reads, parses, and pins an SFNT font face from an input stream.
    public FontFace registerFont(InputStream in) throws IOException {
        Objects.requireNonNull(in, "in");
        return registerFont(in.readAllBytes());
    }

    /// Looks up a registered or loaded font face by identifier (useful for PDF export resolvers).
    public @Nullable FontFace resolveFontFace(FontResourceId id) {
        return fontManager.resolveFace(Objects.requireNonNull(id, "id"));
    }

    /// Decodes an encoded image payload (PNG, QOI, or service-discovered format) and pins it.
    public ImageResourceId loadImage(byte[] encodedBytes) {
        ensureOpen();
        Objects.requireNonNull(encodedBytes, "encodedBytes");
        try (var decoded = codecs.decode(MemorySegment.ofArray(encodedBytes))) {
            var cpuFormat = switch (decoded.pixelFormat()) {
                case BGRA8_UNORM -> ScenePixelFormat.BGRA8_UNORM;
                case RGBA8_UNORM -> ScenePixelFormat.RGBA8_UNORM;
                case RGBA16_FLOAT -> ScenePixelFormat.RGBA16_FLOAT;
                default -> throw new IllegalArgumentException(
                        "Unsupported decoded pixel format: " + decoded.pixelFormat());
            };
            var cpuAlpha = switch (decoded.alphaMode()) {
                case PREMULTIPLIED -> SceneAlphaMode.PREMULTIPLIED;
                case OPAQUE -> SceneAlphaMode.OPAQUE;
                case STRAIGHT -> SceneAlphaMode.STRAIGHT;
            };
            return registerPixels(decoded.width(), decoded.height(), decoded.strideBytes(),
                    cpuFormat, cpuAlpha, decoded.segment());
        }
    }

    /// Reads and decodes an encoded image from disk and pins it.
    public ImageResourceId loadImage(Path path) throws IOException {
        return loadImage(Files.readAllBytes(Objects.requireNonNull(path, "path")));
    }

    /// Reads and decodes an encoded image from an input stream and pins it.
    public ImageResourceId loadImage(InputStream in) throws IOException {
        return loadImage(Objects.requireNonNull(in, "in").readAllBytes());
    }

    /// Copies pixel rows into a managed shared {@link Arena} and pins the image until released.
    public synchronized ImageResourceId registerPixels(int width, int height, int strideBytes,
                                          ScenePixelFormat format, SceneAlphaMode alphaMode,
                                          MemorySegment pixels) {
        ensureOpen();
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(alphaMode, "alphaMode");
        Objects.requireNonNull(pixels, "pixels");
        if (width <= 0 || height <= 0 || strideBytes < (long) width * format.bytesPerPixel()) {
            throw new IllegalArgumentException("Invalid image dimensions or stride");
        }
        long byteSize = (long) strideBytes * height;
        if (pixels.byteSize() < byteSize) {
            throw new IllegalArgumentException("Pixel segment is smaller than strideBytes * height");
        }
        if (nextImageId.get() >= imageLimit) throw new IllegalStateException("Image namespace exhausted");
        var arena = Arena.ofShared();
        try {
            MemorySegment copy = arena.allocate(byteSize);
            MemorySegment.copy(pixels, 0, copy, 0, byteSize);
            var view = new SceneImageView(copy.asReadOnly(), width, height, strideBytes,
                    format, alphaMode, ColorSpace.SRGB);
            var id = new ImageResourceId(nextImageId.getAndIncrement());
            var entry = new ImageEntry(view, arena);
            var key = ResourceKey.of(id);
            tracker.registerBorrowed(key, () -> {
                images.remove(id, entry);
                if (entry.arena.scope().isAlive()) {
                    entry.arena.close();
                }
            });
            tracker.pin(key);
            images.put(id, entry);
            return id;
        } catch (RuntimeException | Error ex) {
            if (arena.scope().isAlive()) arena.close();
            throw ex;
        }
    }

    /// Unpins a previously registered image and triggers immediate reclamation when safe.
    public void releaseImage(ImageResourceId id) {
        Objects.requireNonNull(id, "id");
        @Nullable ImageEntry entry = images.get(id);
        if (entry != null && entry.released.compareAndSet(false, true)) {
            tracker.unpin(ResourceKey.of(id));
            tracker.collectReclaimable();
        }
    }

    /// Resolves a registered image view by identifier, or null when missing or released.
    public @Nullable SceneImageView resolveImage(ImageResourceId id) {
        @Nullable ImageEntry entry = images.get(Objects.requireNonNull(id, "id"));
        if (entry == null && foundation != null) return foundation.resolveImage(id);
        return entry == null || entry.released.get() ? null : entry.view;
    }

    /// Looks up a local or shared image.
    public @Nullable SceneImageView image(ImageResourceId id) {
        return resolveImage(id);
    }

    /// Parses an SVG XML string into an immutable {@link SvgDocument}.
    public SvgDocument loadSvg(String xml) {
        return SvgDocument.parse(Objects.requireNonNull(xml, "xml"));
    }

    /// Parses an SVG or `.svgz` input stream into an immutable {@link SvgDocument}.
    public SvgDocument loadSvg(InputStream in) throws IOException {
        return SvgDocument.parse(Objects.requireNonNull(in, "in"));
    }

    /// Builds {@link SceneRenderResources} combining registered fonts, color glyphs, images, and external surfaces.
    public SceneRenderResources renderResources(ExternalSurfaceResolver externals) {
        Objects.requireNonNull(externals, "externals");
        return new SceneRenderResources(
                fontManager.composeImageResolver(this::resolveImage),
                fontManager.outlineResolver(),
                fontManager.colorResolver(),
                externals);
    }

    /// Builds {@link SceneRenderResources} with no external surface resolver.
    public SceneRenderResources renderResources() {
        return renderResources(ExternalSurfaceResolver.EMPTY);
    }

    /// Encodes a {@link SceneImageView} into PNG bytes using this store's codec registry.
    public byte[] encodePng(SceneImageView view) {
        Objects.requireNonNull(view, "view");
        var format = switch (view.pixelFormat()) {
            case BGRA8_UNORM -> PixelFormat.BGRA8_UNORM;
            case RGBA8_UNORM -> PixelFormat.RGBA8_UNORM;
            case RGBA16_FLOAT -> PixelFormat.RGBA16_FLOAT;
            default -> throw new IllegalArgumentException("Unsupported PNG source format: " + view.pixelFormat());
        };
        var alpha = switch (view.alphaMode()) {
            case PREMULTIPLIED -> AlphaMode.PREMULTIPLIED;
            case OPAQUE -> AlphaMode.OPAQUE;
            case STRAIGHT -> AlphaMode.STRAIGHT;
        };
        try (var buffer = PixelBuffer.wrapBorrowed(view.segment(), view.width(), view.height(),
                view.strideBytes(), format, alpha, view.colorSpace())) {
            return codecs.encodeToBytes(ImageFormat.PNG, buffer, EncodeOptions.defaults());
        }
    }

    /// Rejects new registrations once closed.
    private void ensureOpen() {
        if (closed.get()) throw new IllegalStateException("AppAssets is closed");
    }

    /// Registers a tiny procedural fallback font if the host provides no usable system fonts.
    private void ensurePrimaryFace() {
        try {
            fontManager.resolveChain(UI_STACK, 400, FontSlant.NORMAL, FontSynthesis.ALL, Locale.getDefault());
        } catch (IllegalStateException unavailable) {
            fontManager.registerFace("Oruto Placeholder", fallbackFace());
        }
    }

    /// Unpins all images, reclaims their native arenas, and closes owned fonts only.
    @Override
    public synchronized void close() {
        if (!closed.compareAndSet(false, true)) return;
        try {
            for (var kv : List.copyOf(images.entrySet())) {
                if (kv.getValue().released.compareAndSet(false, true)) {
                    tracker.unpin(ResourceKey.of(kv.getKey()));
                }
            }
            tracker.collectReclaimable();
            for (var entry : images.values()) {
                if (entry.arena.scope().isAlive()) entry.arena.close();
            }
            images.clear();
        } finally {
            if (foundation == null) fontManager.close();
        }
    }

    /// Minimal procedural CFF font ensuring readable labels on fontless headless environments.
    private static FontFace fallbackFace() {
        String alphabet = "? ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789:-./";
        String[] rows = {
                "72102", "00000", "25755", "65656", "34443", "65556", "74647", "74644",
                "34553", "55755", "72227", "11152", "55655", "44447", "57755", "57775",
                "25552", "65644", "25573", "65655", "34216", "72222", "55557", "55552",
                "55775", "55255", "55222", "71247", "75557", "26227", "71247", "71217",
                "55711", "74617", "24757", "71122", "75757", "75712", "02020", "00700",
                "00002", "11244"
        };
        int n = rows.length;
        var cmap = ByteBuffer.allocate(274).putInt(1).putInt(0x10000).putInt(12).putInt(262);
        var cff = ByteBuffer.allocate(8192);
        cff.put(new byte[]{1, 0, 4, 1, 0, 1, 1, 1, 2, 65, 0, 1, 1, 1, 3, (byte) 160, 17, 0, 0, 0, 0});
        cff.putShort((short) n).put((byte) 2);
        int offsets = cff.position();
        int start = offsets + 2 * (n + 1);
        cff.position(start);
        for (int i = 0; i < n; i++) {
            char ch = alphabet.charAt(i);
            cmap.put(18 + ch, (byte) i).put(18 + Character.toLowerCase(ch), (byte) i);
            cff.putShort(offsets + 2 * i, (short) (cff.position() - start + 1));
            int x = 0;
            int y = 0;
            for (int row = 0; row < 5; row++) {
                for (int col = 0; col < 3; col++) {
                    if (((rows[i].charAt(row) - '0') & (4 >> col)) == 0) continue;
                    int left = 50 + col * 150;
                    int bottom = (4 - row) * 150;
                    cff.put((byte) 28).putShort((short) (left - x))
                            .put((byte) 28).putShort((short) (bottom - y)).put((byte) 21);
                    cff.put(new byte[]{(byte) 247, 42, (byte) 247, 42, (byte) 251, 42, 6});
                    x = left;
                    y = bottom + 150;
                }
            }
            cff.put((byte) 14);
        }
        cff.putShort(offsets + 2 * n, (short) (cff.position() - start + 1));
        var tables = new TreeMap<String, byte[]>();
        tables.put("CFF ", Arrays.copyOf(cff.array(), cff.position()));
        tables.put("cmap", cmap.array());
        tables.put("head", ByteBuffer.allocate(54).putShort(18, (short) 1000).putInt(40, 500 << 16 | 750).array());
        tables.put("hhea", ByteBuffer.allocate(36).putInt(4, 800 << 16 | 0xff38).putShort(34, (short) 1).array());
        tables.put("hmtx", ByteBuffer.allocate(2 * n + 2).putInt(600 << 16).array());
        tables.put("maxp", ByteBuffer.allocate(6).putInt(0x5000).putShort((short) n).array());
        var b = ByteBuffer.allocate(10000).putInt(0x4f54544f).putShort((short) 6).position(12);
        int offset = 108;
        for (var entry : tables.entrySet()) {
            b.putInt(TableTag.of(entry.getKey()).value()).putInt(0).putInt(offset).putInt(entry.getValue().length);
            b.put(offset, entry.getValue());
            offset += (entry.getValue().length + 3) & ~3;
        }
        return FontFace.parse(MemorySegment.ofArray(b.array()));
    }
}
