package cloud.oruto.core.widgets;

import org.jetbrains.annotations.*;
import cloud.oruto.base.geometry.*;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.core.layout.*;
import java.util.Objects;
import cloud.oruto.spi.nativeview.*;
import cloud.oruto.spi.surface.HostKeyEvent;
import java.util.function.*;

/// Owns a native slot for the lifetime of a mounted widget.
@NotNullByDefault
@SuppressWarnings("exports")
public final class NativeViewWidget extends Widget {
    /// Optional geometry-only placeholder.
    private @Nullable NativeViewHandle mirror;

    /// Initial child configuration.
    private final NativeViewSlotConfig config;
    /// Slot lifecycle observers.
    private @Nullable Consumer<NativeViewHandle> attached;
    /// Detach observer.
    private @Nullable Runnable detached;
    /// Accelerator filter.
    private @Nullable Predicate<HostKeyEvent> filter;
    /// Live platform child.
    private @Nullable NativeViewHandle handle;
    /// Commit registration.
    private @Nullable Runnable remove;

    /// Creates an initially detached child.
    public NativeViewWidget(NativeViewSlotConfig config) { this.config = Objects.requireNonNull(config); }
    /// Receives the newly created slot.
    public NativeViewWidget onAttached(Consumer<NativeViewHandle> callback) { attached = callback; return this; }
    /// Runs before the slot is destroyed.
    public NativeViewWidget onDetached(Runnable callback) { detached = callback; return this; }
    /// Installs a host shortcut filter.
    public NativeViewWidget acceleratorPreemptor(@Nullable Predicate<HostKeyEvent> value) {
        filter = value;
        if (handle != null) handle.setAcceleratorPreemptor(value);
        return this;
    }

    /// Attaches only when a compatible container exists.
    @Override protected void onMount() {
        @Nullable var session = environment().get(WindowHostSession.CURRENT);
        if (session == null) return;
        @Nullable var provider = session.nativeViews();
        if (provider == null) return;
        handle = provider.createNativeViewSlot(config);
        @Nullable var secondary = session.nativeViewMirror();
        if (secondary != null) mirror = secondary.createNativeViewSlot(config);
        handle.setAcceleratorPreemptor(filter);
        remove = session.observeEmbedding(this::sync);
        if (attached != null) attached.accept(handle);
    }

    /// Rounds corresponding edges together.
    private static IntRect snap(Rect r, float scale) {
        int x = Math.round(r.x() * scale), y = Math.round(r.y() * scale);
        return new IntRect(x, y, Math.round(r.maxX() * scale) - x, Math.round(r.maxY() * scale) - y);
    }

    /// Projects committed bounds through ancestor scroll and clip state.
    private void sync() {
        if (handle == null) return;
        @Nullable var hits = runtime().hitTestSnapshot(runtime().commitVersion());
        @Nullable var entry = hits == null ? null : hits.entry(this, null);
        float scale = Objects.requireNonNull(environment().get(WindowHostSession.CURRENT)).surfaceScaleFactor();
        var bounds = entry == null ? IntRect.EMPTY : snap(entry.worldBounds(), scale);
        var clip = entry == null ? IntRect.EMPTY : snap(entry.clipBounds().intersect(entry.worldBounds()), scale);
        var placement = new NativeViewPlacement(bounds, clip, scale, !clip.isEmpty(),
                hits != null && entry != null && hits.isBlocked(this, null));
        handle.updatePlacement(placement);
        if (mirror != null) mirror.updatePlacement(placement);
    }

    /// Releases the native slot even if the engine fails to detach.
    @Override protected void onUnmount() {
        @Nullable var detachObserver = remove;
        remove = null;
        @Nullable var secondary = mirror;
        mirror = null;
        @Nullable var slot = handle;
        handle = null;
        @Nullable var callback = detached;
        try {
            if (detachObserver != null) detachObserver.run();
        } finally {
            try {
                if (callback != null && slot != null) callback.run();
            } finally {
                try {
                    if (slot != null) slot.close();
                } finally {
                    if (secondary != null) secondary.close();
                }
            }
        }
    }

    /// Uses a conventional embedded viewport unless constrained by its parent.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var size = constraints.constrain(new Size(320, 180));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Matches the default viewport size so shrinkable flex layouts never collapse to zero.
    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        return inline != cx.writingMode().isVertical() ? 320 : 180;
    }
}
