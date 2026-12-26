package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.surface.*;
import java.util.function.*;

/// Common platform-thread lifetime and engine hooks for a native child.
@NotNullByDefault
@SuppressWarnings("exports")
public abstract class NativeChildSlot implements NativeViewHandle, NativeHandleCapability {
    /// Slot retirement callback.
    private final Consumer<NativeChildSlot> remove;
    /// Active keyboard filter.
    private @Nullable Predicate<HostKeyEvent> keys;
    /// Engine geometry sink.
    private @Nullable Consumer<NativeViewPlacement> listener;
    /// Latest committed geometry.
    private @Nullable NativeViewPlacement last;
    /// Ownership flag.
    private boolean closed;

    /// Registers a retirement callback.
    protected NativeChildSlot(Consumer<NativeChildSlot> remove) { this.remove = remove; }
    /// Borrowed child handle.
    @Override public final long viewId() { return nativeHandle(); }
    /// Only the child handle is exposed.
    @Override public final <C> @Nullable C queryCapability(Class<C> type) {
        return !closed && type == NativeHandleCapability.class ? type.cast(this) : null;
    }
    /// Installs the application shortcut filter.
    @Override public final void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> value) {
        if (!closed) keys = value;
    }
    /// Tests a key before the engine processes it.
    @Override public boolean preempt(HostKeyEvent event) { return keys != null && keys.test(event); }
    /// Replays existing geometry for late attachment.
    @Override public final void setPlacementListener(@Nullable Consumer<NativeViewPlacement> value) {
        if (closed) return;
        listener = value;
        if (value != null && last != null) value.accept(last);
    }
    /// Replays the last committed placement when host window position or visibility changes.
    protected final void replayPlacement() {
        if (!closed && listener != null && last != null) listener.accept(last);
    }
    /// Applies geometry only when it changes.
    @Override public final void updatePlacement(NativeViewPlacement value) {
        if (closed || value.equals(last)) return;
        place(value);
        last = value;
        if (listener != null) listener.accept(value);
    }
    /// Updates the platform container.
    protected abstract void place(NativeViewPlacement placement);
    /// Requests platform keyboard focus.
    protected abstract void focus();
    /// Ignores stale focus requests.
    @Override public final void requestFocus() { if (!closed) focus(); }
    /// Destroys platform resources.
    protected abstract void destroySlot();
    /// Releases all hooks and native resources once.
    @Override public final void close() {
        if (closed) return;
        closed = true;
        listener = null;
        keys = null;
        try {
            remove.accept(this);
        } finally {
            destroySlot();
        }
    }
}
