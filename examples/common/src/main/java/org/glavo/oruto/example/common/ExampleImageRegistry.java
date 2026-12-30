package org.glavo.oruto.example.common;

import org.glavo.oruto.app.AppAssets;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Thread-safe registry of pinned procedural and decoded images backed by {@link AppAssets} when available.
@NotNullByDefault
public final class ExampleImageRegistry implements ImageResourceResolver, AutoCloseable {
    /// Metadata returned when an image is stored in the registry.
    @NotNullByDefault
    public record RegisteredImage(ImageResourceId id, int width, int height, byte @Unmodifiable [] pngBytes) {
        /// Defensively copies PNG bytes so callers cannot mutate cached clipboard/save payloads.
        public RegisteredImage {
            pngBytes = pngBytes.clone();
        }

        /// Returns a fresh copy of the encoded PNG payload.
        @Override
        public byte[] pngBytes() {
            return pngBytes.clone();
        }
    }

    /// Shared built-in codec registry used by standalone unit-test instances.
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();
    /// Standard 8-byte PNG file signature.
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    /// Cached CPU image metadata paired with its lazy PNG representation and one-shot release flag.
    @NotNullByDefault
    private static final class Entry {
        final SceneImageView view;
        final AtomicBoolean released = new AtomicBoolean();
        volatile byte @Nullable [] encodedPng;

        Entry(SceneImageView view, byte @Nullable [] rawPng) {
            this.view = view;
            this.encodedPng = rawPng;
        }

        byte[] png(ImageCodecRegistry codecs) {
            byte @Nullable [] cached = encodedPng;
            if (cached != null) return cached;
            synchronized (this) {
                cached = encodedPng;
                if (cached == null) {
                    cached = encodePNG(codecs, view);
                    encodedPng = cached;
                }
                return cached;
            }
        }
    }

    /// Optional shared {@link AppAssets} store managing pixel memory and codecs.
    private final @Nullable AppAssets assets;
    /// Lifecycle tracker keeping standalone pinned images alive until presentation completes.
    private final @Nullable ResourceLifecycleTracker tracker;
    /// Codec registry used for decoding and PNG encoding.
    private final ImageCodecRegistry codecs;
    /// Monotonic identifier allocator for standalone registries.
    private final AtomicLong nextId = new AtomicLong(2_000_000L);
    /// Active image snapshots keyed by resource identifier.
    private final ConcurrentMap<ImageResourceId, Entry> entries = new ConcurrentHashMap<>();

    /// Creates a registry delegating pixel storage and decoding to a shared {@link AppAssets} store.
    public ExampleImageRegistry(AppAssets assets) {
        this.assets = Objects.requireNonNull(assets, "assets");
        this.tracker = null;
        this.codecs = assets.codecs();
    }

    /// Creates a standalone lightweight registry bound to the supplied lifecycle tracker.
    public ExampleImageRegistry(ResourceLifecycleTracker tracker) {
        this.assets = null;
        this.tracker = Objects.requireNonNull(tracker, "tracker");
        this.codecs = CODECS;
    }

    /// Resolves an image snapshot for CPU or GPU rendering.
    @Override
    public @Nullable SceneImageView resolve(ImageResourceId id) {
        if (assets != null) return assets.resolveImage(id);
        @Nullable Entry entry = entries.get(id);
        return entry == null ? null : entry.view;
    }

    /// Returns a copy of the PNG bytes associated with an image, encoding lazily on first request.
    public byte @Nullable [] pngBytes(ImageResourceId id) {
        @Nullable Entry entry = entries.get(id);
        return entry == null ? null : entry.png(codecs).clone();
    }

    /// Registers raw pixels and pins the resource (PNG encoded lazily).
    public RegisteredImage registerPixels(int width, int height, int strideBytes,
                                          ScenePixelFormat format, SceneAlphaMode alpha, byte[] data) {
        if (assets != null) {
            var id = assets.registerPixels(width, height, strideBytes, format, alpha, MemorySegment.ofArray(data));
            var view = Objects.requireNonNull(assets.resolveImage(id));
            var entry = new Entry(view, null);
            entries.put(id, entry);
            return new RegisteredImage(id, width, height, entry.png(codecs));
        }
        var id = new ImageResourceId(nextId.incrementAndGet());
        byte[] copy = data.clone();
        var view = new SceneImageView(MemorySegment.ofArray(copy), width, height, strideBytes,
                format, alpha, ColorSpace.SRGB);
        var entry = new Entry(view, null);
        pinStandalone(id, entry);
        return new RegisteredImage(id, width, height, entry.png(codecs));
    }

    /// Decodes an encoded image payload (PNG, QOI, or service-discovered format) and pins it.
    public RegisteredImage registerEncodedImage(byte[] encodedBytes) {
        byte @Nullable [] png = isPNG(encodedBytes) ? encodedBytes.clone() : null;
        if (assets != null) {
            var id = assets.loadImage(encodedBytes);
            var view = Objects.requireNonNull(assets.resolveImage(id));
            var entry = new Entry(view, png);
            entries.put(id, entry);
            return new RegisteredImage(id, view.width(), view.height(), entry.png(codecs));
        }
        byte[] pixels;
        int width;
        int height;
        int stride;
        PixelFormat pixelFormat;
        AlphaMode alphaMode;
        try (var decoded = codecs.decode(MemorySegment.ofArray(encodedBytes))) {
            width = decoded.width();
            height = decoded.height();
            stride = decoded.strideBytes();
            pixelFormat = decoded.pixelFormat();
            alphaMode = decoded.alphaMode();
            pixels = decoded.segment().toArray(ValueLayout.JAVA_BYTE);
        }
        var cpuFormat = pixelFormat == PixelFormat.BGRA8_UNORM
                ? ScenePixelFormat.BGRA8_UNORM : ScenePixelFormat.RGBA8_UNORM;
        var cpuAlpha = switch (alphaMode) {
            case PREMULTIPLIED -> SceneAlphaMode.PREMULTIPLIED;
            case OPAQUE -> SceneAlphaMode.OPAQUE;
            case STRAIGHT -> SceneAlphaMode.STRAIGHT;
        };
        var view = new SceneImageView(MemorySegment.ofArray(pixels), width, height, stride,
                cpuFormat, cpuAlpha, ColorSpace.SRGB);
        var entry = new Entry(view, png);
        var id = new ImageResourceId(nextId.incrementAndGet());
        pinStandalone(id, entry);
        return new RegisteredImage(id, width, height, entry.png(codecs));
    }

    /// Returns true if the buffer begins with the standard PNG signature.
    private static boolean isPNG(byte[] bytes) {
        if (bytes.length < PNG_MAGIC.length) return false;
        for (int i = 0; i < PNG_MAGIC.length; i++) {
            if (bytes[i] != PNG_MAGIC[i]) return false;
        }
        return true;
    }

    /// Stores and pins an entry in the standalone lifecycle tracker.
    private void pinStandalone(ImageResourceId id, Entry entry) {
        var activeTracker = Objects.requireNonNull(tracker);
        entries.put(id, entry);
        var key = ResourceKey.of(id);
        activeTracker.registerBorrowed(key, () -> entries.remove(id));
        activeTracker.pin(key);
    }

    /// Unpins and schedules reclamation for one registered image at most once.
    public void release(ImageResourceId id) {
        @Nullable Entry entry = entries.get(id);
        if (entry != null && entry.released.compareAndSet(false, true)) {
            if (assets != null) {
                entries.remove(id, entry);
                assets.releaseImage(id);
            } else {
                var activeTracker = Objects.requireNonNull(tracker);
                activeTracker.unpin(ResourceKey.of(id));
                activeTracker.collectReclaimable();
            }
        }
    }

    /// Encodes a CPU image view into PNG bytes without relying on `java.desktop`.
    public static byte[] encodePNG(SceneImageView view) {
        return encodePNG(CODECS, view);
    }

    /// Encodes a CPU image view using the supplied codec registry.
    private static byte[] encodePNG(ImageCodecRegistry registry, SceneImageView view) {
        var format = view.pixelFormat() == ScenePixelFormat.BGRA8_UNORM
                ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM;
        var alpha = switch (view.alphaMode()) {
            case PREMULTIPLIED -> AlphaMode.PREMULTIPLIED;
            case OPAQUE -> AlphaMode.OPAQUE;
            case STRAIGHT -> AlphaMode.STRAIGHT;
        };
        try (var buffer = PixelBuffer.wrapBorrowed(view.segment(), view.width(), view.height(),
                view.strideBytes(), format, alpha, view.colorSpace())) {
            return registry.encodeToBytes(ImageFormat.PNG, buffer, EncodeOptions.defaults());
        }
    }

    /// Unpins every image tracked by this registry and reclaims unused resources.
    @Override
    public void close() {
        if (assets != null) {
            for (var kv : List.copyOf(entries.entrySet())) {
                if (kv.getValue().released.compareAndSet(false, true)) {
                    assets.releaseImage(kv.getKey());
                }
            }
            entries.clear();
            return;
        }
        var activeTracker = Objects.requireNonNull(tracker);
        for (var kv : List.copyOf(entries.entrySet())) {
            if (kv.getValue().released.compareAndSet(false, true)) {
                activeTracker.unpin(ResourceKey.of(kv.getKey()));
            }
        }
        activeTracker.collectReclaimable();
        entries.clear();
    }
}
