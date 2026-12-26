package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.environment.Environment;
import java.util.Objects;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import java.util.concurrent.atomic.AtomicBoolean;

/// Composites a caller-owned offscreen view and its popup.
@NotNullByDefault
@SuppressWarnings("exports")
public class ExternalSurfaceWidget extends Widget implements OverlayPainter {
    /// Producer mailbox.
    protected final ExternalSurfaceChannel channel;
    /// Session registration.
    private @Nullable Runnable remove;
    /// Image filter.
    private ImageSampling sampling = ImageSampling.LINEAR;

    /// Borrows the channel until unmount.
    public ExternalSurfaceWidget(ExternalSurfaceChannel channel) { this.channel = Objects.requireNonNull(channel); }

    /// Changes the view filter.
    public ExternalSurfaceWidget sampling(ImageSampling value) {
        sampling = Objects.requireNonNull(value);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Coalesces notifications into one pending UI invalidation.
    @Override protected void onMount() {
        @Nullable var session = environment().get(WindowHostSession.CURRENT);
        if (session != null) remove = session.registerExternalSurface(channel);
        var ui = environment().get(Environment.UI_EXECUTOR);
        var pending = new AtomicBoolean();
        var mount = mountId();
        channel.setFrameAvailableListener(() -> {
            if (pending.compareAndSet(false, true)) ui.execute(() -> {
                pending.set(false);
                if (isMounted() && mount.equals(mountId())) markDirty(DirtyDomain.PAINT);
            });
        });
    }

    /// Stops notifications before retiring the resolver.
    @Override protected void onUnmount() {
        channel.setFrameAvailableListener(null);
        if (remove != null) remove.run();
        remove = null;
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

    /// Popup coordinates are local to the view.
    @Override public void paintOverlay(Canvas canvas, Rect area) {
        long revision = channel.viewRevision();
        if (revision > 0) canvas.drawExternalSurface(channel.viewId(), revision, area, sampling, 1);
        @Nullable var popup = channel.popupFrame();
        if (popup != null) canvas.drawExternalSurface(channel.popupId(), popup.revision(), popup.logicalBounds());
    }
}
