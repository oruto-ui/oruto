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

    /// Cached CPU image view paired with its PNG representation.
    @NotNullByDefault
    private record Entry(ImageView view, byte[] png) {}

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
        return entry == null ? null : entry.view();
    }

    /// Returns a copy of the PNG bytes associated with an image, or null if unknown.
    public byte @Nullable [] pngBytes(ImageResourceId id) {
        @Nullable Entry entry = entries.get(id);
        return entry == null ? null : entry.png().clone();
    }

    /// Registers raw pixels by copying them onto the heap, pinning the resource, and encoding PNG bytes.
    public RegisteredImage registerPixels(int width, int height, int strideBytes,
                                          CpuPixelFormat format, CpuAlphaMode alpha, byte[] data) {
        var id = new ImageResourceId(nextId.incrementAndGet());
        byte[] copy = data.clone();
        var view = new ImageView(MemorySegment.ofArray(copy), width, height, strideBytes,
                format, alpha, ColorSpace.SRGB);
        byte[] png = encodePng(view);
        pin(id, view, png);
        return new RegisteredImage(id, width, height, png);
    }

    /// Decodes an encoded image payload (PNG, QOI, JPEG, WebP, BMP, etc.) using built-in codecs and pins it.
    public RegisteredImage registerEncodedImage(byte[] encodedBytes) {
        var codecs = ImageCodecRegistry.withBuiltins();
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
                ? CpuPixelFormat.BGRA8_UNORM : CpuPixelFormat.RGBA8_UNORM;
        var cpuAlpha = alphaMode == AlphaMode.PREMULTIPLIED
                ? CpuAlphaMode.PREMULTIPLIED : CpuAlphaMode.STRAIGHT;
        var view = new ImageView(MemorySegment.ofArray(pixels), width, height, stride,
                cpuFormat, cpuAlpha, ColorSpace.SRGB);
        byte[] png = encodePng(view);
        var id = new ImageResourceId(nextId.incrementAndGet());
        pin(id, view, png);
        return new RegisteredImage(id, width, height, png);
    }

    /// Stores and pins an entry in the lifecycle tracker.
    private void pin(ImageResourceId id, ImageView view, byte[] png) {
        entries.put(id, new Entry(view, png));
        var key = ResourceKey.of(id);
        tracker.registerBorrowed(key, () -> entries.remove(id));
        tracker.pin(key);
    }

    /// Unpins and schedules reclamation for one registered image.
    public void release(ImageResourceId id) {
        if (entries.containsKey(id)) {
            tracker.unpin(ResourceKey.of(id));
            tracker.collectReclaimable();
        }
    }

    /// Encodes a CPU image view into PNG bytes without relying on `java.desktop`.
    public static byte[] encodePng(ImageView view) {
        var format = view.pixelFormat() == CpuPixelFormat.BGRA8_UNORM
                ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM;
        var alpha = view.alphaMode() == CpuAlphaMode.PREMULTIPLIED
                ? AlphaMode.PREMULTIPLIED : AlphaMode.STRAIGHT;
        try (var buffer = PixelBuffer.wrapBorrowed(view.segment(), view.width(), view.height(),
                view.strideBytes(), format, alpha, view.colorSpace())) {
            return ImageCodecRegistry.withBuiltins().encodeToBytes(ImageFormat.PNG, buffer, EncodeOptions.defaults());
        }
    }

    /// Unpins every image owned by this registry and reclaims unused resources.
    @Override
    public void close() {
        for (var id : List.copyOf(entries.keySet())) {
            tracker.unpin(ResourceKey.of(id));
        }
        tracker.collectReclaimable();
        entries.clear();
    }
}
