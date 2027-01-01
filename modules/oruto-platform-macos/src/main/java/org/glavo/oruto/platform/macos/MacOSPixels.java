package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;

/// Retained top-down BGRA pixels. CoreGraphics takes an immutable snapshot on presentation.
@NotNullByDefault
@SuppressWarnings("try")
final class MacOSPixels extends RetainedSoftwareFrameBase implements SoftwarePresentCapability {
    /// Target layer owner.
    private final MacOSSurface surface;
    /// Retained native storage.
    private @Nullable Arena storage;
    /// Pixel bytes.
    private MemorySegment data = NULL;
    /// At most one immutable image may wait for the AppKit thread.
    private MemorySegment pending = NULL;
    /// Binds a layer.
    MacOSPixels(MacOSSurface surface) { this.surface = surface; }
    /// Acquires one mutable frame.
    @Override public synchronized @Nullable SoftwareFrame acquireFrame(int w, int h) {
        if (isLeased() || w<=0 || h<=0 || surface.lifecycleState()!=SurfaceLifecycleState.ACTIVE) return null;
        if (storage==null || w!=width() || h!=height()) {
            if (storage!=null) storage.close();
            storage = Arena.ofShared();
            data = storage.allocate(Math.multiplyExact(4L*w,h),16);
        }
        beginLease(w, h);
        return new Frame(pendingSequence());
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
        @Override public int width() { return MacOSPixels.this.width(); }
        /// Physical height.
        @Override public int height() { return MacOSPixels.this.height(); }
        /// Bytes per row.
        @Override public int strideBytes() { return MacOSPixels.this.width()*4; }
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
                var image = (MemorySegment)call("CGImageCreate",(long)width(),(long)height(),8L,32L,(long)strideBytes(),
                        space,0x2002,provider,NULL,(byte)0,0);
                if (image.address()==0) throw new IllegalStateException("Cannot create CGImage");
                var loop = surface.host.loop;
                if (loop.isPlatformThread()) display(image);
                else enqueue(image);
            } finally {
                if (space.address()!=0) call("CGColorSpaceRelease",space);
                if (provider.address()!=0) call("CGDataProviderRelease",provider);
                if (bytes.address()!=0) cfRelease(bytes);
            }
        }
        /// Ends exclusive access.
        @Override public void close() {
            synchronized (MacOSPixels.this) {
                if (closed) return;
                closed=true;
                if (submitted) commitLease();
                else abortLease();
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
    /// Layer changes occur on the platform thread, disabling implicit animations during live resize.
    private void display(MemorySegment image) {
        try (var scope = pool()) {
            if (surface.lifecycleState()==SurfaceLifecycleState.ACTIVE)
                surface.withDisabledLayerActions(() -> send(surface.layer,"setContents:",image));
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
        if (!isLeased()) release();
    }
}
