package org.glavo.oruto.media.mpv.internal;

import org.glavo.oruto.media.mpv.MPVBackendOptions;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.jetbrains.annotations.NotNullByDefault;

import java.lang.foreign.*;
import java.util.List;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.media.mpv.internal.MPVLayout.HOST;

/// Software render parameters and staging buffer reused across frames by one worker.
@NotNullByDefault
final class MPVRenderer implements AutoCloseable {
    /// Output bounds.
    private final MPVBackendOptions options;
    /// Native control and error reporting.
    private final MPVClient client;
    /// Software context retained until after the worker exits.
    private final MemorySegment context;
    /// Reusable, zero-terminated parameter array.
    private final MemorySegment params;
    /// Width and height as two native ints.
    private final MemorySegment size;
    /// Row pitch as a size_t.
    private final MemorySegment stride;
    /// Allocation retired on a change in raster byte count.
    private Arena buffer = Arena.ofConfined();
    /// Current raster.
    private MemorySegment pixels = MemorySegment.NULL;
    /// Output width after scaling.
    private int width;
    /// Output height after scaling.
    private int height;

    /// Allocates the table once per context.
    MPVRenderer(MPVClient client, MemorySegment context, MPVBackendOptions options, Arena lifetime) {
        this.client = client;
        this.context = context;
        this.options = options;
        params = lifetime.allocate(5L * HOST.parameterSize(), HOST.pointerBytes());
        size = lifetime.allocate(JAVA_INT, 2);
        stride = lifetime.allocate(ADDRESS);
        HOST.parameter(params, 0, 17, size);
        HOST.parameter(params, 1, 18, lifetime.allocateFrom("rgba"));
        HOST.parameter(params, 2, 19, stride);
    }

    /// Renders into tightly packed RGBA rows, shrinking proportionally when capped.
    void render(int w, int h) {
        double scale = 1;
        if (options.maxRenderWidth() > 0) scale = Math.min(scale, (double) options.maxRenderWidth() / w);
        if (options.maxRenderHeight() > 0) scale = Math.min(scale, (double) options.maxRenderHeight() / h);
        width = Math.max(1, (int) Math.round(w * scale));
        height = Math.max(1, (int) Math.round(h * scale));
        int pitch = Math.multiplyExact(width, 4);
        long bytes = (long) pitch * height;
        if (pixels.byteSize() != bytes) {
            buffer.close();
            buffer = Arena.ofConfined();
            pixels = buffer.allocate(bytes, 64);
            HOST.parameter(params, 3, 20, pixels);
        }
        size.set(JAVA_INT, 0, width);
        size.set(JAVA_INT, 4, height);
        if (HOST.pointerBytes() == 8) stride.set(JAVA_LONG, 0, pitch);
        else stride.set(JAVA_INT, 0, pitch);
        client.check(client.api.render(context, params), "Render video");
    }

    /// The channel takes a copy before the next render.
    void publish(ExternalSurfaceChannel channel) {
        channel.submitPixels(width, height, width * 4, GPUTextureFormat.RGBA8_UNORM, false, pixels, List.of());
        client.api.swap(context);
    }

    /// Releases the last borrowed raster on the worker.
    @Override public void close() { buffer.close(); }
}
