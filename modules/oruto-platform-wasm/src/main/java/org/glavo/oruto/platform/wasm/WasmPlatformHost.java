package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.output.RawFrameSink;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.MemorySegment;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/// A single browser canvas on the creating thread. The browser owns the event loop.
/// All operations, including posting and dispatching tasks, run on this thread.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WasmPlatformHost implements PlatformHost, HostEventLoop {
    /// Synchronous receiver of packed premultiplied RGBA subrectangles.
    @NotNullByDefault
    @FunctionalInterface
    public interface RegionSink {
        /// Pixel storage starts at the region origin and is borrowed only during this call.
        void onRegion(long frameId, int fullWidth, int fullHeight, IntRect bounds, int stride, MemorySegment pixels);
    }

    /// Optional receiver for canvases that preserve pixels outside each upload.
    private final @Nullable RegionSink regionSink;
    /// The browser's UI thread.
    private final Thread owner = Thread.currentThread();
    /// Monotonic source shared with input events and rendering.
    private final LongSupplier clock;
    /// Browser frame scheduler.
    private final Consumer<Runnable> requestAnimationFrame;
    /// Receives submitted RGBA pixels synchronously.
    private final RawFrameSink sink;
    /// FIFO work for the next browser tick.
    private final ArrayDeque<Runnable> work = new ArrayDeque<>();
    /// Stable callback shared by all frame requests.
    private final Runnable tick = this::onFrame;
    /// DOM clipboard service, absent for raw frame hosts.
    private @Nullable WasmClipboard clipboard;
    /// The current occupant of the canvas.
    private @Nullable WasmWindowSurface window;
    /// Last assigned window identity.
    private long sequence;
    /// One browser callback is pending or running.
    private boolean scheduled;
    /// The host no longer accepts work.
    private boolean closed;

    /// Uses a monotonic nanosecond clock and an asynchronous, one-shot scheduler.
    /// The scheduler must invoke each submitted callback exactly once on the owning thread.
    public WasmPlatformHost(LongSupplier clockNanos, Consumer<Runnable> requestAnimationFrame, RawFrameSink sink) {
        this(clockNanos, requestAnimationFrame, sink, null);
    }

    /// Enables region streaming when an independent region receiver is available.
    public WasmPlatformHost(LongSupplier clockNanos, Consumer<Runnable> requestAnimationFrame, RawFrameSink sink,
                            @Nullable RegionSink regionSink) {
        this.regionSink = regionSink;
        this.clock = Objects.requireNonNull(clockNanos);
        this.requestAnimationFrame = Objects.requireNonNull(requestAnimationFrame);
        this.sink = Objects.requireNonNull(sink);
    }

    /// Installs the clipboard owned by the browser canvas.
    void bindClipboard(WasmClipboard clipboard) {
        this.clipboard = clipboard;
    }

    /// Raw frame hosts do not expose browser permissions.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == ClipboardCapability.class ? type.cast(clipboard) : null;
    }

    /// Backend identifier.
    @Override public String name() { return "wasm"; }

    /// The host is its own event loop.
    @Override public WasmPlatformHost eventLoop() { return this; }

    /// Current time on the browser clock.
    @Override public long nanoTime() { return clock.getAsLong(); }

    /// Whether the current thread can touch this canvas.
    @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }

    /// Rejects access from other threads.
    void checkThread() {
        if (!isPlatformThread()) throw new IllegalStateException("Not the browser thread");
    }

    /// Opens the canvas at unit scale. Close the current window before opening another.
    @Override public WasmWindowSurface createWindow(WindowDescriptor descriptor) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        if (window != null) throw new IllegalStateException("Canvas already in use");
        return window = new WasmWindowSurface(this, ++sequence, descriptor.initialLogicalSize(), sink, regionSink);
    }

    /// Releases the canvas for another window.
    void releaseWindow() { window = null; }

    /// Queues a task for the next browser frame. Work posted after exit is ignored.
    @Override public void post(Runnable task) {
        checkThread();
        if (closed) return;
        work.addLast(task);
        wakeUp();
    }

    /// Schedules at most one frame while work or paint is pending.
    @Override public void wakeUp() {
        checkThread();
        if (closed || scheduled || (work.isEmpty() && (window == null || !window.needsPaint()))) return;
        scheduled = true;
        try {
            requestAnimationFrame.accept(tick);
        } catch (RuntimeException | Error ex) {
            scheduled = false;
            throw ex;
        }
    }

    /// Runs only tasks present at frame entry, then handles one paint.
    private void onFrame() {
        checkThread();
        try {
            for (int left = work.size(); left > 0 && !closed; left--) work.removeFirst().run();
            if (window != null && window.needsPaint()) window.paint();
        } finally {
            scheduled = false;
            wakeUp();
        }
    }

    /// Blocking the browser would prevent it from delivering frame callbacks.
    @Override public void runLoop() {
        throw new UnsupportedOperationException("Return control to the browser event loop");
    }

    /// Exits immediately, dropping outstanding work and closing the canvas.
    @Override public void requestExit() { close(); }

    /// Cancels queued callbacks and retires the window. A pending browser tick becomes inert.
    @Override public void close() {
        checkThread();
        if (closed) return;
        closed = true;
        work.clear();
        try {
            if (window != null) window.close();
        } finally {
            if (clipboard != null) clipboard.close();
            clipboard = null;
        }
    }
}
