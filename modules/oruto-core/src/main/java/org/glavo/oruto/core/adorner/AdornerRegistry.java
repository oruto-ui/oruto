package org.glavo.oruto.core.adorner;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Per-{@link UIRuntime} registry coordinating zero-node {@link PaintAdorner} painters and
/// post-commit geometry notifications for interactive {@code AdornerHostWidget} overlays.
@NotNullByDefault
public final class AdornerRegistry {
    /// Registered non-interactive adorner entry ordered by {@code (priority, sequence)}.
    @NotNullByDefault
    private static final class PaintEntry {
        /// Monotonic registration order tie-breaker.
        final long sequence;
        /// Target widget providing transform, clipping, activity, and lifecycle ownership.
        final Widget target;
        /// Optional logical sub-part within {@link #target}.
        final @Nullable PartId part;
        /// Z-order priority (lower paints first).
        final int priority;
        /// Visibility suppression rule.
        final AdornerVisibility visibility;
        /// Painter callback invoked during top-level overlay recording.
        final PaintAdorner painter;
        /// Active flag cleared on idempotent close or scope disposal.
        boolean active = true;

        /// Creates a live paint adorner entry.
        PaintEntry(long sequence, Widget target, @Nullable PartId part, int priority,
                   AdornerVisibility visibility, PaintAdorner painter) {
            this.sequence = sequence;
            this.target = target;
            this.part = part;
            this.priority = priority;
            this.visibility = visibility;
            this.painter = painter;
        }
    }

    /// Deterministic z-order comparator.
    private static final Comparator<PaintEntry> PAINT_ORDER =
            Comparator.comparingInt((PaintEntry e) -> e.priority).thenComparingLong(e -> e.sequence);

    /// Owning single-writer UI runtime.
    private final UIRuntime runtime;
    /// Active paint adorner entries kept sorted in draw order.
    private final ArrayList<PaintEntry> paintEntries = new ArrayList<>();
    /// Post-commit geometry sync callbacks registered by mounted interactive adorner hosts.
    private final ArrayList<BiConsumer<HitTestSnapshot, @Nullable EvaluatedPose>> hostSyncListeners = new ArrayList<>();
    /// Monotonic sequence counter for stable paint ordering.
    private long nextSequence;
    /// True while {@link #paintEntries} requires sorting before painting.
    private boolean orderDirty;

    /// Creates a registry bound to {@code runtime}.
    public AdornerRegistry(UIRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    /// Attaches a zero-node {@link PaintAdorner} bound to {@code target}'s current mount lifetime.
    public AdornerHandle attachPaint(Widget target, PaintAdorner painter) {
        return attachPaint(target, null, 0, AdornerVisibility.WHEN_TARGET_VISIBLE, painter);
    }

    /// Attaches a zero-node {@link PaintAdorner} bound to {@code target}'s current mount lifetime.
    public AdornerHandle attachPaint(Widget target, @Nullable PartId part, int priority,
                                     AdornerVisibility visibility, PaintAdorner painter) {
        Objects.requireNonNull(target, "target");
        if (!target.isMounted()) {
            throw new IllegalStateException("Cannot attach paint adorner to an unmounted widget");
        }
        return attachPaint(target, part, priority, visibility, target.mountScope(), painter);
    }

    /// Attaches a zero-node {@link PaintAdorner} whose lifetime is governed by {@code scope}.
    public AdornerHandle attachPaint(Widget target, @Nullable PartId part, int priority,
                                     AdornerVisibility visibility, EffectScope scope, PaintAdorner painter) {
        runtime.checkThread();
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(visibility, "visibility");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(painter, "painter");
        if (scope.isDisposed()) {
            throw new IllegalStateException("EffectScope is disposed");
        }
        var entry = new PaintEntry(++nextSequence, target, part, priority, visibility, painter);
        paintEntries.add(entry);
        orderDirty = true;
        requestPaintIfAlive();
        Subscription cleanup = scope.onDispose(() -> removePaint(entry));
        return new AdornerHandle() {
            @Override public void close() {
                removePaint(entry);
                cleanup.unsubscribe();
            }

            @Override public void invalidate() {
                runtime.checkThread();
                if (entry.active) requestPaintIfAlive();
            }
        };
    }

    /// Registers a post-commit geometry sync listener for an interactive adorner host.
    public Subscription registerHostSync(EffectScope scope,
                                         BiConsumer<HitTestSnapshot, @Nullable EvaluatedPose> listener) {
        runtime.checkThread();
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(listener, "listener");
        if (scope.isDisposed()) {
            throw new IllegalStateException("EffectScope is disposed");
        }
        hostSyncListeners.add(listener);
        Subscription cleanup = scope.onDispose(() -> hostSyncListeners.remove(listener));
        return () -> {
            hostSyncListeners.remove(listener);
            cleanup.unsubscribe();
        };
    }

    /// Whether any non-interactive paint adorners are currently registered.
    public boolean hasActivePaintAdorners() {
        return !paintEntries.isEmpty();
    }

    /// Whether any interactive adorner host sync listeners are currently registered.
    public boolean hasHostSyncListeners() {
        return !hostSyncListeners.isEmpty();
    }

    /// Computes live world geometry for {@code target} (and optional {@code part}) from {@code hits}.
    public static @Nullable AdornerGeometry computeGeometry(
            HitTestSnapshot hits, Widget target, @Nullable PartId part, @Nullable EvaluatedPose pose) {
        @Nullable Affine localToWorld = hits.visualTransform(target, part, pose);
        @Nullable Rect local = hits.targetLocalBounds(target, part);
        if (localToWorld == null || local == null) return null;
        @Nullable Rect visualWorld = hits.visualBounds(target, part, pose);
        @Nullable Rect clippedWorld = hits.visualClippedBounds(target, part, pose);
        if (visualWorld == null || clippedWorld == null) return null;
        return new AdornerGeometry(local, visualWorld, clippedWorld, localToWorld,
                hits.viewportSize(), hits.scaleFactor());
    }

    /// Builds a combined top-level overlay painter for all eligible {@link PaintAdorner}s,
    /// or {@code null} when none are active.
    public @Nullable Consumer<Canvas> overlayPainter(@Nullable HitTestSnapshot hits, @Nullable EvaluatedPose pose) {
        if (paintEntries.isEmpty() || hits == null) return null;
        if (orderDirty) {
            paintEntries.sort(PAINT_ORDER);
            orderDirty = false;
        }
        var snapshot = List.copyOf(paintEntries);
        return canvas -> {
            for (int i = 0; i < snapshot.size(); i++) {
                var entry = snapshot.get(i);
                if (!entry.active || !entry.target.isMounted() || !entry.target.isSubtreeActive()) continue;
                if (hits.isBlocked(entry.target, entry.part, pose)) continue;
                @Nullable var geometry = computeGeometry(hits, entry.target, entry.part, pose);
                if (geometry == null) continue;
                if (entry.visibility == AdornerVisibility.WHEN_TARGET_VISIBLE && !geometry.isVisibleInClip()) {
                    continue;
                }
                entry.painter.paint(canvas, geometry);
            }
        };
    }

    /// Notifies mounted interactive adorner hosts after a frame commits.
    public void notifyHosts(@Nullable HitTestSnapshot hits, Supplier<EvaluatedPose> poseSupplier) {
        if (hostSyncListeners.isEmpty() || hits == null) return;
        EvaluatedPose pose = poseSupplier.get();
        var snapshot = List.copyOf(hostSyncListeners);
        for (int i = 0; i < snapshot.size(); i++) {
            snapshot.get(i).accept(hits, pose);
        }
    }

    /// Removes a paint entry idempotently and requests repaint.
    private void removePaint(PaintEntry entry) {
        if (!entry.active) return;
        entry.active = false;
        paintEntries.remove(entry);
        requestPaintIfAlive();
    }

    /// Requests a lightweight paint-only commit when outside active commit phases on an open runtime.
    private void requestPaintIfAlive() {
        if (runtime.isClosed() || runtime.root() == null) return;
        CommitPhase phase = runtime.currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            runtime.requestCommit(DirtyDomain.PAINT);
        }
    }
}
