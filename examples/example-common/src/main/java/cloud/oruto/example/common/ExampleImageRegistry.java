package cloud.oruto.example.common;

import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.resource.ImageResourceId;
import cloud.oruto.image.AlphaMode;
import cloud.oruto.image.EncodeOptions;
import cloud.oruto.image.ImageCodecRegistry;
import cloud.oruto.image.ImageFormat;
import cloud.oruto.image.PixelBuffer;
import cloud.oruto.image.PixelFormat;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import cloud.oruto.render.cpu.ImageResourceResolver;
import cloud.oruto.render.cpu.ImageView;
import cloud.oruto.spi.resource.ResourceKey;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Thread-safe registry of pinned procedural and decoded images shared across CPU and GPU presenters.
@NotNullByDefault
@SuppressWarnings("exports")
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

    /// Shared built-in codec registry reused across decode and PNG export calls.
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.withBuiltins();
    /// Standard 8-byte PNG file signature.
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    /// Cached CPU image view paired with its PNG representation and one-shot release flag.
    @NotNullByDefault
    private static final class Entry {
        final ImageView view;
        final byte @Nullable [] rawPng;
        final AtomicBoolean released = new AtomicBoolean();
        volatile byte @Nullable [] encodedPng;

        Entry(ImageView view, byte @Nullable [] rawPng) {
            this.view = view;
            this.rawPng = rawPng;
            this.encodedPng = rawPng;
        }

        byte[] png() {
            byte @Nullable [] cached = encodedPng;
            if (cached != null) return cached;
            synchronized (this) {
                cached = encodedPng;
                if (cached == null) {
                    cached = encodePng(view);
                    encodedPng = cached;
                }
                return cached;
            }
        }
    }

    /// Lifecycle tracker keeping pinned images alive until presentation completes.
    private final ResourceLifecycleTracker tracker;
    /// Monotonic identifier allocator separated from application-level IDs.
    private final AtomicLong nextId = new AtomicLong(1_000_000L);
    /// Active image snapshots keyed by resource identifier.
    private final ConcurrentMap<ImageResourceId, Entry> entries = new ConcurrentHashMap<>();

    /// Creates an empty registry bound to the supplied lifecycle tracker.
    public ExampleImageRegistry(ResourceLifecycleTracker tracker) {
        this.tracker = tracker;
    }

    /// Resolves an image snapshot for CPU or GPU rendering.
    @Override
    public @Nullable ImageView resolve(ImageResourceId id) {
        @Nullable Entry entry = entries.get(id);
        return entry == null ? null : entry.view;
    }

    /// Returns a copy of the PNG bytes associated with an image, encoding lazily on first request.
    public byte @Nullable [] pngBytes(ImageResourceId id) {
        @Nullable Entry entry = entries.get(id);
        return entry == null ? null : entry.png().clone();
    }

    /// Registers raw pixels by copying them onto the heap and pinning the resource (PNG encoded lazily).
    public RegisteredImage registerPixels(int width, int height, int strideBytes,
                                          CpuPixelFormat format, CpuAlphaMode alpha, byte[] data) {
        var id = new ImageResourceId(nextId.incrementAndGet());
        byte[] copy = data.clone();
        var view = new ImageView(MemorySegment.ofArray(copy), width, height, strideBytes,
                format, alpha, ColorSpace.SRGB);
        var entry = new Entry(view, null);
        pin(id, entry);
        return new RegisteredImage(id, width, height, entry.png());
    }

    /// Decodes an encoded image payload (PNG, QOI, JPEG, WebP, BMP, etc.) using built-in codecs and pins it.
    public RegisteredImage registerEncodedImage(byte[] encodedBytes) {
        byte[] pixels;
        int width;
        int height;
        int stride;
        PixelFormat pixelFormat;
        AlphaMode alphaMode;
        try (var decoded = CODECS.decode(MemorySegment.ofArray(encodedBytes))) {
            width = decoded.width();
            height = decoded.height();
            stride = decoded.strideBytes();
            pixelFormat = decoded.pixelFormat();
            alphaMode = decoded.alphaMode();
            pixels = decoded.segment().toArray(ValueLayout.JAVA_BYTE);
        }
        var cpuFormat = pixelFormat == PixelFormat.BGRA8_UNORM
                ? CpuPixelFormat.BGRA8_UNORM : CpuPixelFormat.RGBA8_UNORM;
        var cpuAlpha = switch (alphaMode) {
            case PREMULTIPLIED -> CpuAlphaMode.PREMULTIPLIED;
            case OPAQUE -> CpuAlphaMode.OPAQUE;
            case STRAIGHT -> CpuAlphaMode.STRAIGHT;
        };
        var view = new ImageView(MemorySegment.ofArray(pixels), width, height, stride,
                cpuFormat, cpuAlpha, ColorSpace.SRGB);
        // Avoid decoding and immediately re-encoding payloads that are already valid PNGs.
        byte @Nullable [] png = isPng(encodedBytes) ? encodedBytes.clone() : null;
        var entry = new Entry(view, png);
        var id = new ImageResourceId(nextId.incrementAndGet());
        pin(id, entry);
        return new RegisteredImage(id, width, height, entry.png());
    }

    /// Returns true if the buffer begins with the standard PNG signature.
    private static boolean isPng(byte[] bytes) {
        if (bytes.length < PNG_MAGIC.length) return false;
        for (int i = 0; i < PNG_MAGIC.length; i++) {
            if (bytes[i] != PNG_MAGIC[i]) return false;
        }
        return true;
    }

    /// Stores and pins an entry in the lifecycle tracker.
    private void pin(ImageResourceId id, Entry entry) {
        entries.put(id, entry);
        var key = ResourceKey.of(id);
        tracker.registerBorrowed(key, () -> entries.remove(id));
        tracker.pin(key);
    }

    /// Unpins and schedules reclamation for one registered image at most once.
    public void release(ImageResourceId id) {
        @Nullable Entry entry = entries.get(id);
        if (entry != null && entry.released.compareAndSet(false, true)) {
            tracker.unpin(ResourceKey.of(id));
            tracker.collectReclaimable();
        }
    }

    /// Encodes a CPU image view into PNG bytes without relying on `java.desktop`.
    public static byte[] encodePng(ImageView view) {
        var format = view.pixelFormat() == CpuPixelFormat.BGRA8_UNORM
                ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM;
        var alpha = switch (view.alphaMode()) {
            case PREMULTIPLIED -> AlphaMode.PREMULTIPLIED;
            case OPAQUE -> AlphaMode.OPAQUE;
            case STRAIGHT -> AlphaMode.STRAIGHT;
        };
        try (var buffer = PixelBuffer.wrapBorrowed(view.segment(), view.width(), view.height(),
                view.strideBytes(), format, alpha, view.colorSpace())) {
            return CODECS.encodeToBytes(ImageFormat.PNG, buffer, EncodeOptions.defaults());
        }
    }

    /// Unpins every image owned by this registry and reclaims unused resources.
    @Override
    public void close() {
        for (var kv : List.copyOf(entries.entrySet())) {
            if (kv.getValue().released.compareAndSet(false, true)) {
                tracker.unpin(ResourceKey.of(kv.getKey()));
            }
        }
        tracker.collectReclaimable();
        entries.clear();
    }
}
