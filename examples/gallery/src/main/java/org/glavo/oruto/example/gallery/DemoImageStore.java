package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.GainMapComposer;
import org.glavo.oruto.image.HDRGainMapMetadata;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelBufferAllocator;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.particles.ParticleAtlas;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneImageView;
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
    /// Stable resource identifier for the synthetic UltraHDR gain-map composite image.
    static final ImageResourceId GAINMAP_ARTWORK_ID = new ImageResourceId(900_003L);
    /// Stable resource identifier for the procedural 2x2 particle sprite sheet.
    static final ImageResourceId PARTICLE_ATLAS_ID = new ImageResourceId(900_010L);

    /// Metadata produced when encoding and decoding one codec sample lazily.
    @NotNullByDefault
    record CodecAsset(ImageResourceId id, ImageFormat format, int encodedBytes, long decodeMicros,
                      int width, int height) {}

    /// Active local image, if the user has replaced the sample.
    final Signal<@Nullable CodecAsset> imported = Signal.of(null);
    /// Imported snapshots have distinct IDs so in-flight frames retain the old texture.
    private long nextImageId = 900_004L;
    /// Lifecycle ledger pinning gallery images until the session shuts down.
    private final ResourceLifecycleTracker tracker;
    /// Secondary resolver serving screen captures.
    private final ImageResourceResolver fallback;
    /// Pinned gallery image snapshots keyed by resource identifier.
    private final ConcurrentMap<ImageResourceId, SceneImageView> images = new ConcurrentHashMap<>();
    /// Lazily generated PNG codec sample metadata.
    private volatile @Nullable CodecAsset pngAsset;
    /// Lazily generated QOI codec sample metadata.
    private volatile @Nullable CodecAsset qoiAsset;
    /// Whether the synthetic UltraHDR gain-map composite has been pinned.
    private volatile boolean gainMapReady;
    /// Whether the procedural 2x2 particle sprite sheet has been pinned.
    private volatile boolean particleAtlasReady;

    /// Creates an image store backed by the given resource ledger and fallback resolver.
    DemoImageStore(ResourceLifecycleTracker tracker, ImageResourceResolver fallback) {
        this.tracker = tracker;
        this.fallback = fallback;
    }

    /// Resolves a gallery-owned image first, falling back to screen captures otherwise.
    @Override
    public @Nullable SceneImageView resolve(ImageResourceId id) {
        @Nullable SceneImageView owned = images.get(id);
        return owned != null ? owned : fallback.resolve(id);
    }

    /// Returns the desktop PNG sample, encoding it only on first use.
    synchronized CodecAsset pngAsset() {
        if (pngAsset == null) pngAsset = sample(ImageFormat.PNG, PNG_ARTWORK_ID);
        return pngAsset;
    }

    /// Returns the shared pure Java QOI sample.
    synchronized CodecAsset qoiAsset() {
        if (qoiAsset == null) qoiAsset = sample(ImageFormat.QOI, QOI_ARTWORK_ID);
        return qoiAsset;
    }

    /// Lazily pins the procedural 2x2 RGBA8 particle sprite atlas once per window session.
    synchronized ImageResourceId particleAtlasAsset() {
        if (!particleAtlasReady) {
            pin(PARTICLE_ATLAS_ID, ParticleAtlas.ProceduralSprites.createDefaultAtlas());
            particleAtlasReady = true;
        }
        return PARTICLE_ATLAS_ID;
    }

    /// Lazily composes a synthetic UltraHDR gain-map sample into extended linear RGBA16F.
    synchronized ImageResourceId gainMapAsset() {
        if (!gainMapReady) {
            int w = ARTWORK_WIDTH;
            int h = ARTWORK_HEIGHT;
            int gmW = w / 2;
            int gmH = h / 2;
            byte[] gainPixels = new byte[gmW * gmH];
            for (int y = 0; y < gmH; y++) {
                for (int x = 0; x < gmW; x++) {
                    float sx = x * 2f;
                    float sy = y * 2f;
                    float dSun = (float) Math.hypot(sx - w * 0.70f, sy - h * 0.34f);
                    float sunBoost = Math.clamp((44f - dSun) / 22f, 0f, 1f);
                    float ribbon = Math.clamp((5f - Math.abs((sx * 0.55f + sy) - 188f)) / 4f, 0f, 1f) * 0.7f;
                    float boost = Math.max(sunBoost, ribbon);
                    gainPixels[y * gmW + x] = (byte) Math.clamp(Math.round(boost * 255f), 0, 255);
                }
            }
            var metadata = HDRGainMapMetadata.sdrBase(2.0f, 2.0f);
            var allocator = PixelBufferAllocator.heap();
            try (var base = PixelBuffer.wrapBorrowed(
                    MemorySegment.ofArray(generateArtworkPixels()), w, h, w * 4,
                    PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
                 var gainMap = PixelBuffer.wrapBorrowed(
                    MemorySegment.ofArray(gainPixels), gmW, gmH, gmW,
                    PixelFormat.R8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
                 var composed = GainMapComposer.compose(base, gainMap, metadata, 3.0f, allocator)) {
                byte[] fp16Bytes = composed.segment().toArray(ValueLayout.JAVA_BYTE);
                pin(GAINMAP_ARTWORK_ID, new SceneImageView(
                        MemorySegment.ofArray(fp16Bytes), w, h, composed.strideBytes(),
                        ScenePixelFormat.RGBA16_FLOAT, SceneAlphaMode.OPAQUE, ColorSpace.EXTENDED_LINEAR_SRGB));
            }
            gainMapReady = true;
        }
        return GAINMAP_ARTWORK_ID;
    }

    /// Registers the browser-decoded sample in straight RGBA order.
    CodecAsset browserPNG(byte[] pixels, int encodedBytes, long decodeMicros) {
        return registerRGBA(PNG_ARTWORK_ID, ImageFormat.PNG, encodedBytes, decodeMicros,
                ARTWORK_WIDTH, ARTWORK_HEIGHT, pixels);
    }

    /// Replaces a local image only after a complete straight RGBA snapshot is available.
    void replaceImage(ImageFormat format, int encodedBytes, long micros, int width, int height, byte[] pixels) {
        var id = new ImageResourceId(nextImageId++);
        setImported(registerRGBA(id, format, encodedBytes, micros, width, height, pixels));
    }

    /// Pins an immutable browser snapshot at its native resolution.
    private CodecAsset registerRGBA(ImageResourceId id, ImageFormat format, int encodedBytes, long micros,
                                    int width, int height, byte[] pixels) {
        pin(id, new SceneImageView(MemorySegment.ofArray(pixels), width, height, width * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB));
        return new CodecAsset(id, format, encodedBytes, micros, width, height);
    }

    /// Releases the previous image once its last consumer has finished.
    void setImported(@Nullable CodecAsset next) {
        @Nullable var previous = imported.peek();
        imported.set(next);
        if (previous != null) {
            tracker.unpin(ResourceKey.of(previous.id()));
            tracker.collectReclaimable();
        }
    }

    /// Creates one sample without requiring other codecs to run on this host.
    private CodecAsset sample(ImageFormat format, ImageResourceId id) {
        try (var source = PixelBuffer.wrapBorrowed(
                MemorySegment.ofArray(generateArtworkPixels()), ARTWORK_WIDTH, ARTWORK_HEIGHT, ARTWORK_WIDTH * 4,
                PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            return roundTrip(ImageCodecRegistry.createDefault(), format, source, id);
        }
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
        var view = new SceneImageView(
                MemorySegment.ofArray(decodedBytes), ARTWORK_WIDTH, ARTWORK_HEIGHT, stride,
                pixelFormat == PixelFormat.BGRA8_UNORM ? ScenePixelFormat.BGRA8_UNORM : ScenePixelFormat.RGBA8_UNORM,
                alphaMode == AlphaMode.PREMULTIPLIED ? SceneAlphaMode.PREMULTIPLIED : SceneAlphaMode.STRAIGHT,
                ColorSpace.SRGB);
        pin(id, view);
        return new CodecAsset(id, format, encoded.length, micros, ARTWORK_WIDTH, ARTWORK_HEIGHT);
    }

    /// Holds a snapshot until the session releases its pin.
    private void pin(ImageResourceId id, SceneImageView view) {
        images.put(id, view);
        tracker.registerBorrowed(ResourceKey.of(id), () -> images.remove(id));
        tracker.pin(ResourceKey.of(id));
    }

    /// Renders a deterministic geometric Spectrum artwork directly into an RGBA8 pixel array.
    static byte[] generateArtworkPixels() {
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
        @Nullable var local = imported.peek();
        if (local != null) tracker.unpin(ResourceKey.of(local.id()));
        if (images.containsKey(PNG_ARTWORK_ID)) tracker.unpin(ResourceKey.of(PNG_ARTWORK_ID));
        if (images.containsKey(QOI_ARTWORK_ID)) tracker.unpin(ResourceKey.of(QOI_ARTWORK_ID));
        if (images.containsKey(GAINMAP_ARTWORK_ID)) tracker.unpin(ResourceKey.of(GAINMAP_ARTWORK_ID));
        if (images.containsKey(PARTICLE_ATLAS_ID)) tracker.unpin(ResourceKey.of(PARTICLE_ATLAS_ID));
        tracker.collectReclaimable();
    }
}
