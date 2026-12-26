package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.render.cpu.CpuAlphaMode;
import org.glavo.oruto.render.cpu.CpuPixelFormat;
import org.glavo.oruto.render.cpu.ImageResourceResolver;
import org.glavo.oruto.render.cpu.ImageView;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages gallery-owned procedural images and delegates capture IDs to the fallback resolver.
@NotNullByDefault
final class DemoImageStore implements ImageResourceResolver, AutoCloseable {
    /// Width of the procedural codec showcase artwork in pixels.
    static final int ARTWORK_WIDTH = 256;
    /// Height of the procedural codec showcase artwork in pixels.
    static final int ARTWORK_HEIGHT = 160;
    /// Stable resource identifier for the decoded PNG artwork.
    static final ImageResourceId PNG_ARTWORK_ID = new ImageResourceId(900_001L);
    /// Stable resource identifier for the decoded QOI artwork.
    static final ImageResourceId QOI_ARTWORK_ID = new ImageResourceId(900_002L);

    /// Metadata produced when encoding and decoding one codec sample lazily.
    @NotNullByDefault
    record CodecAsset(ImageResourceId id, ImageFormat format, int encodedBytes, long decodeMicros) {}

    /// Lifecycle ledger pinning gallery images until the session shuts down.
    private final ResourceLifecycleTracker tracker;
    /// Secondary resolver serving screen captures.
    private final ImageResourceResolver fallback;
    /// Pinned gallery image snapshots keyed by resource identifier.
    private final ConcurrentMap<ImageResourceId, ImageView> images = new ConcurrentHashMap<>();
    /// Lazily generated PNG codec sample metadata.
    private volatile @Nullable CodecAsset pngAsset;
    /// Lazily generated QOI codec sample metadata.
    private volatile @Nullable CodecAsset qoiAsset;

    /// Creates an image store backed by the given resource ledger and fallback resolver.
    DemoImageStore(ResourceLifecycleTracker tracker, ImageResourceResolver fallback) {
        this.tracker = tracker;
        this.fallback = fallback;
    }

    /// Resolves a gallery-owned image first, falling back to screen captures otherwise.
    @Override
    public @Nullable ImageView resolve(ImageResourceId id) {
        @Nullable ImageView owned = images.get(id);
        return owned != null ? owned : fallback.resolve(id);
    }

    /// Lazily encodes and decodes the Spectrum showcase artwork via built-in PNG and QOI codecs.
    synchronized void ensureCodecDemoImages() {
        if (pngAsset != null && qoiAsset != null) return;
        byte[] raw = generateArtworkPixels();
        var codecs = ImageCodecRegistry.withBuiltins();
        try (var source = PixelBuffer.wrapBorrowed(
                MemorySegment.ofArray(raw), ARTWORK_WIDTH, ARTWORK_HEIGHT, ARTWORK_WIDTH * 4,
                PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            pngAsset = roundTrip(codecs, ImageFormat.PNG, source, PNG_ARTWORK_ID);
            qoiAsset = roundTrip(codecs, ImageFormat.QOI, source, QOI_ARTWORK_ID);
        }
    }

    /// Returns the PNG sample metadata after ensuring lazy initialization.
    CodecAsset pngAsset() {
        ensureCodecDemoImages();
        CodecAsset asset = pngAsset;
        if (asset == null) throw new IllegalStateException("PNG sample was not initialized");
        return asset;
    }

    /// Returns the QOI sample metadata after ensuring lazy initialization.
    CodecAsset qoiAsset() {
        ensureCodecDemoImages();
        CodecAsset asset = qoiAsset;
        if (asset == null) throw new IllegalStateException("QOI sample was not initialized");
        return asset;
    }

    /// Encodes the source buffer, times decoding, and pins the resulting CPU snapshot.
    private CodecAsset roundTrip(ImageCodecRegistry codecs, ImageFormat format, PixelBuffer source, ImageResourceId id) {
        byte[] encoded = codecs.encodeToBytes(format, source, EncodeOptions.defaults());
        long start = System.nanoTime();
        byte[] decodedBytes;
        int stride;
        PixelFormat pixelFormat;
        AlphaMode alphaMode;
        try (var decoded = codecs.decode(MemorySegment.ofArray(encoded))) {
            decodedBytes = decoded.segment().toArray(ValueLayout.JAVA_BYTE);
            stride = decoded.strideBytes();
            pixelFormat = decoded.pixelFormat();
            alphaMode = decoded.alphaMode();
        }
        long micros = Math.max(1L, (System.nanoTime() - start) / 1_000L);
        var view = new ImageView(
                MemorySegment.ofArray(decodedBytes), ARTWORK_WIDTH, ARTWORK_HEIGHT, stride,
                pixelFormat == PixelFormat.BGRA8_UNORM ? CpuPixelFormat.BGRA8_UNORM : CpuPixelFormat.RGBA8_UNORM,
                alphaMode == AlphaMode.PREMULTIPLIED ? CpuAlphaMode.PREMULTIPLIED : CpuAlphaMode.STRAIGHT,
                ColorSpace.SRGB);
        images.put(id, view);
        tracker.registerBorrowed(ResourceKey.of(id), () -> images.remove(id));
        tracker.pin(ResourceKey.of(id));
        return new CodecAsset(id, format, encoded.length, micros);
    }

    /// Renders a deterministic geometric Spectrum artwork directly into an RGBA8 pixel array.
    private static byte[] generateArtworkPixels() {
        int w = ARTWORK_WIDTH;
        int h = ARTWORK_HEIGHT;
        byte[] pixels = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            float ny = y / (float) (h - 1);
            for (int x = 0; x < w; x++) {
                float nx = x / (float) (w - 1);
                // Indigo-to-violet layered backdrop with subtle grid lines.
                float r = 18f + 78f * nx + 24f * (1f - ny);
                float g = 28f + 40f * (1f - nx) + 34f * ny;
                float b = 78f + 132f * (0.6f * nx + 0.4f * (1f - ny));
                if ((x % 32 == 0) || (y % 32 == 0)) {
                    r += 14f;
                    g += 16f;
                    b += 26f;
                }
                // Warm solar disc in the upper-right quadrant.
                float d1 = (float) Math.hypot(x - w * 0.70f, y - h * 0.34f);
                if (d1 < 38f) {
                    float t = Math.clamp((38f - d1) / 3f, 0f, 1f);
                    float grad = Math.clamp((y - h * 0.1f) / 76f, 0f, 1f);
                    r = lerp(r, 255f - grad * 28f, t);
                    g = lerp(g, 198f - grad * 98f, t);
                    b = lerp(b, 108f + grad * 74f, t);
                }
                // Translucent teal wave band crossing the foreground.
                float waveY = h * 0.66f + (float) Math.sin(nx * Math.PI * 2.4f) * 18f;
                if (y >= waveY) {
                    float edge = Math.clamp((y - waveY) / 2.2f, 0f, 1f);
                    r = lerp(r, 40f + nx * 36f, edge * 0.78f);
                    g = lerp(g, 208f - ny * 40f, edge * 0.78f);
                    b = lerp(b, 192f + nx * 42f, edge * 0.78f);
                }
                // Crisp diagonal highlight ribbon.
                float distLine = Math.abs((x * 0.55f + y) - 188f);
                if (distLine < 5f) {
                    float t = Math.clamp((5f - distLine) / 2f, 0f, 1f) * 0.42f;
                    r = lerp(r, 255f, t);
                    g = lerp(g, 255f, t);
                    b = lerp(b, 255f, t);
                }
                int offset = (y * w + x) * 4;
                pixels[offset] = (byte) Math.clamp(Math.round(r), 0, 255);
                pixels[offset + 1] = (byte) Math.clamp(Math.round(g), 0, 255);
                pixels[offset + 2] = (byte) Math.clamp(Math.round(b), 0, 255);
                pixels[offset + 3] = (byte) 255;
            }
        }
        return pixels;
    }

    /// Linearly interpolates between two scalar channel values.
    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /// Unpins all gallery-owned images and asks the lifecycle tracker to reclaim unused entries.
    @Override
    public void close() {
        for (var id : images.keySet()) {
            tracker.unpin(ResourceKey.of(id));
        }
        tracker.collectReclaimable();
        images.clear();
    }
}
