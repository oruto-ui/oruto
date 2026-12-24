package cloud.oruto.gpu.metal.internal;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.output.*;
import java.lang.foreign.*;
import static cloud.oruto.gpu.metal.internal.MetalObjc.*;

/// Publishes the private render image through a single-plane IOSurface.
@NotNullByDefault
@SuppressWarnings("try")
final class MetalSharedRenderTarget implements SharedRenderTarget {
    /// Submission queue owner.
    private final MetalDevice device;
    /// Retained rendering storage.
    private final MetalTexture render;
    /// CoreFoundation and Metal references.
    private MemorySegment surface = MemorySegment.NULL, shared = MemorySegment.NULL;
    /// Destination view with exactly the render image's sRGB format for raw blits.
    private MemorySegment destination = MemorySegment.NULL;
    /// Global identifier and actual stride.
    private final SharedTextureDescriptor descriptor;
    /// Lifetime guard.
    private boolean closed;

    /// Adds an integer property.
    private static void property(MemorySegment dict, String key, long value) {
        send(dict, "setObject:forKey:", ptr(cls("NSNumber"), "numberWithLongLong:", value), string("IOSurface" + key));
    }

    /// Allocates both images or releases every partially acquired reference.
    MetalSharedRenderTarget(MetalDevice device, GpuTextureDescriptor desc) {
        this.device = device;
        int w = desc.width(), h = desc.height();
        var layout = MetalIoSurfaceSpec.of(w, desc.format());
        render = (MetalTexture) device.createTexture(desc);
        try (var pool = pool()) {
            var dict = ptr(cls("NSMutableDictionary"), "dictionary");
            property(dict, "Width", w);
            property(dict, "Height", h);
            property(dict, "BytesPerElement", layout.bytesPerElement());
            property(dict, "BytesPerRow", layout.bytesPerRow());
            property(dict, "PixelFormat", layout.pixelFormatFourCC());
            send(dict, "setObject:forKey:", ptr(cls("NSNumber"), "numberWithBool:", (byte) 1), string("IOSurfaceIsGlobal"));
            surface = ioSurfaceCreate(dict);
            if (surface.address() == 0) throw new UnsupportedOperationException("Cannot allocate IOSurface");
            var spec = ptr(cls("MTLTextureDescriptor"), "new");
            try {
                send(spec, "setTextureType:", 2L);
                send(spec, "setWidth:", (long) w);
                send(spec, "setHeight:", (long) h);
                send(spec, "setPixelFormat:", layout.metalExportPixelFormat());
                send(spec, "setStorageMode:", device.unified ? 0L : 1L);
                send(spec, "setUsage:", 21L); // RenderTarget | ShaderRead | PixelFormatView
                shared = ptr(device.device, "newTextureWithDescriptor:iosurface:plane:", spec, surface, 0L);
                if (shared.address() == 0) throw new UnsupportedOperationException("Unsupported IOSurface format");
            } finally {
                release(spec);
            }
            destination = render.pixelFormat() == layout.metalExportPixelFormat() ? retain(shared)
                    : ptr(shared, "newTextureViewWithPixelFormat:", (long) render.pixelFormat());
            if (destination.address() == 0) throw new UnsupportedOperationException("Incompatible IOSurface view");
            descriptor = new SharedTextureDescriptor(device.handleKind(), Integer.toUnsignedLong(ioSurfaceGetId(surface)),
                    w, h, desc.format(), layout.pixelFormatFourCC(), Math.toIntExact(ioSurfaceGetBytesPerRow(surface)));
            device.live.add(this);
        } catch (Throwable failure) {
            close();
            throw failure;
        }
    }
    /// Renderable image.
    @Override public GpuTexture texture() { return render; }
    /// Borrowed surface ID.
    @Override public SharedTextureDescriptor descriptor() { return descriptor; }
    /// Complete the blit before notifying consumers.
    @Override public void flushForExport() {
        if (closed || device.isLost()) throw new IllegalStateException("Shared target unavailable");
        try (var arena = Arena.ofConfined(); var pool = pool()) {
            var command = ptr(device.queue, "commandBuffer");
            var blit = ptr(command, "blitCommandEncoder");
            if (blit.address() == 0) throw new GpuDeviceLostException("Metal blit unavailable");
            render.copyTo(blit, arena, destination);
            if (!device.unified) send(blit, "synchronizeResource:", shared);
            send(blit, "endEncoding");
            send(command, "commit");
            send(command, "waitUntilCompleted");
            if (number(command, "status") != 4) throw new IllegalStateException("IOSurface export failed");
        }
    }
    /// Releases the Metal reference before its backing surface.
    @Override public void close() {
        if (closed) return;
        closed = true;
        release(destination);
        release(shared);
        if (surface.address() != 0) cfRelease(surface);
        render.close();
        device.live.remove(this);
    }
}
