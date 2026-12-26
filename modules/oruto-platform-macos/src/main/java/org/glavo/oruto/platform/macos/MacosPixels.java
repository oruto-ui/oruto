package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacosObjc.*;

/// Retained top-down BGRA pixels. CoreGraphics takes an immutable snapshot on presentation.
@NotNullByDefault
@SuppressWarnings("try")
final class MacosPixels implements SoftwarePresentCapability {
    /// Target layer owner.
    private final MacosSurface surface;
    /// Retained native storage.
    private @Nullable Arena storage;
    /// Pixel bytes.
    private MemorySegment data = NULL;
    /// Dimensions and frame sequence.
    private int width, height;
    /// At most one immutable image may wait for the AppKit thread.
    private MemorySegment pending = NULL;
    /// Lease sequence.
    private long serial;
    /// Exclusive writer guard.
    private boolean leased;
    /// Binds a layer.
    MacosPixels(MacosSurface surface) { this.surface = surface; }
    /// Acquires one mutable frame.
    @Override public synchronized @Nullable SoftwareFrame acquireFrame(int w, int h) {
        if (leased || w<=0 || h<=0 || surface.lifecycleState()!=SurfaceLifecycleState.ACTIVE) return null;
        if (storage==null || w!=width || h!=height) {
            if (storage!=null) storage.close();
            storage = Arena.ofShared();
            data = storage.allocate(Math.multiplyExact(4L*w,h),16);
            width=w;
            height=h;
        }
        leased=true;
        return new Frame(++serial);
    }
    /// One software lease.
    @NotNullByDefault
    private final class Frame implements SoftwareFrame {
        /// Stable frame number.
        private final long id;
        /// Lease state.
        private boolean submitted, closed;
        /// Binds the sequence number.
        Frame(long id) { this.id=id; }
        /// Writable contiguous rows.
        @Override public MemorySegment pixels() { return data; }
        /// Physical width.
        @Override public int width() { return width; }
        /// Physical height.
        @Override public int height() { return height; }
        /// Bytes per row.
        @Override public int strideBytes() { return width*4; }
        /// Blue byte first.
        @Override public boolean bgraOrder() { return true; }
        /// Frame sequence.
        @Override public long frameId() { return id; }
        /// CFData copies the mutable bytes before the next lease.
        @Override public void present() {
            if (closed || submitted) throw new IllegalStateException("Invalid software lease");
            submitted=true;
            var bytes = NULL;
            var provider = NULL;
            var space = NULL;
            try {
                bytes = (MemorySegment)call("CFDataCreate",NULL,data,data.byteSize());
                if (bytes.address()==0) throw new IllegalStateException("Cannot create CFData");
                provider = (MemorySegment)call("CGDataProviderCreateWithCFData",bytes);
                if (provider.address()==0) throw new IllegalStateException("Cannot create CGDataProvider");
                space = (MemorySegment)call("CGColorSpaceCreateDeviceRGB");
                if (space.address()==0) throw new IllegalStateException("Cannot create CGColorSpace");
                var image = (MemorySegment)call("CGImageCreate",(long)width,(long)height,8L,32L,(long)strideBytes(),
                        space,0x2002,provider,NULL,(byte)0,0);
                if (image.address()==0) throw new IllegalStateException("Cannot create CGImage");
                var loop = surface.host.loop;
                if (loop.isPlatformThread()) display(image);
                else enqueue(image);
            } finally {
                if (space.address()!=0) call("CGColorSpaceRelease",space);
                if (provider.address()!=0) call("CGDataProviderRelease",provider);
                if (bytes.address()!=0) call("CFRelease",bytes);
            }
        }
        /// Ends exclusive access.
        @Override public void close() {
            synchronized (MacosPixels.this) {
                if (closed) return;
                closed=true;
                leased=false;
                if (surface.lifecycleState()!=SurfaceLifecycleState.ACTIVE) release();
            }
        }
    }
    /// Replaces obsolete snapshots when the main thread is busy.
    private synchronized void enqueue(MemorySegment image) {
        if (surface.lifecycleState()!=SurfaceLifecycleState.ACTIVE) {
            call("CGImageRelease",image);
            return;
        }
        boolean scheduled = pending.address()!=0;
        if (scheduled) call("CGImageRelease",pending);
        pending = image;
        if (!scheduled) surface.host.loop.post(this::flush);
    }
    /// Transfers the pending reference to the display operation.
    private synchronized void flush() {
        if (pending.address()==0) return;
        var image = pending;
        pending = NULL;
        display(image);
    }
    /// Layer changes occur on the platform thread.
    private void display(MemorySegment image) {
        try (var scope = pool()) {
            if (surface.lifecycleState()==SurfaceLifecycleState.ACTIVE)
                send(surface.layer,"setContents:",image);
        } finally { call("CGImageRelease",image); }
    }
    /// Retires retained storage.
    private void release() {
        if (storage!=null) storage.close();
        storage=null;
        data=NULL;
    }
    /// Invalidates queued frames and frees unused storage.
    synchronized void clear() {
        if (pending.address()!=0) call("CGImageRelease",pending);
        pending = NULL;
        send(surface.layer,"setContents:",NULL);
        if (!leased) release();
    }
}
