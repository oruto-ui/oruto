package org.glavo.oruto.core;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.internal.GhostSnapshot;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.scene.SceneProjector;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Captures standalone subtree snapshots and dispatches sparse {@link EffectiveViewport} notifications.
@NotNullByDefault
final class SubtreeSnapshotter {
    /// Tracks the last delivered visibility snapshot for one subscribed widget.
    @NotNullByDefault
    private static final class EffectiveViewportState {
        /// Last snapshot delivered to the owning widget.
        @Nullable EffectiveViewport last;
    }

    /// Opt-in effective-viewport observer map; empty when no widget subscribes.
    private final IdentityHashMap<Widget, EffectiveViewportState> observers = new IdentityHashMap<>();

    /// Registers or removes a widget from opt-in effective-viewport tracking.
    void syncObserver(Widget widget) {
        if (widget.isMounted() && widget.hasEffectiveViewportObserver()) {
            observers.computeIfAbsent(widget, ignored -> new EffectiveViewportState());
        } else {
            observers.remove(widget);
        }
    }

    /// Removes a widget during unmount teardown.
    void remove(Widget widget) {
        observers.remove(widget);
    }

    /// Returns the number of currently registered observers.
    int observerCount() {
        return observers.size();
    }

    /// Clears all registered observers on shutdown.
    void clear() {
        observers.clear();
    }

    /// Computes and delivers visibility updates only for explicitly subscribed mounted widgets.
    void notifyEffectiveViewports(@Nullable HitTestSnapshot snapshot, java.util.function.Supplier<EvaluatedPose> poseSupplier) {
        if (observers.isEmpty() || snapshot == null) return;
        @Nullable EvaluatedPose pose = snapshot.hasVisualTransforms() ? poseSupplier.get() : null;
        var entries = List.copyOf(observers.entrySet());
        for (var mapEntry : entries) {
            Widget widget = mapEntry.getKey();
            EffectiveViewportState state = mapEntry.getValue();
            if (!widget.isMounted() || !widget.hasEffectiveViewportObserver()) {
                observers.remove(widget);
                continue;
            }
            @Nullable var hit = snapshot.entry(widget, null);
            EffectiveViewport next;
            if (hit == null) {
                next = EffectiveViewport.EMPTY;
            } else {
                Rect world = pose != null ? snapshot.visualBounds(widget, null, pose) : hit.worldBounds();
                if (world == null) world = hit.worldBounds();
                Rect localBounds = new Rect(0f, 0f, hit.worldBounds().width(), hit.worldBounds().height());
                next = EffectiveViewport.fromBounds(localBounds, world, hit.clipBounds());
            }
            if (state.last != null && state.last.approximatelyEquals(next)) continue;
            state.last = next;
            @Nullable Signal<EffectiveViewport> signal = widget.localEffectiveViewportSignal();
            if (signal != null) signal.set(next);
            @Nullable Consumer<EffectiveViewport> listener = widget.effectiveViewportListener();
            if (listener != null) listener.accept(next);
        }
    }

    /// Captures a standalone, origin-shifted, pose-frozen vector snapshot of {@code target}.
    static WidgetSnapshot capture(@Nullable Widget root, @Nullable Scene currentScene,
                                  SceneProjector projector, long commitVersion, float defaultScale,
                                  long compositionTimeNanos, Widget target,
                                  @Nullable EvaluatedPose pose, SubtreeSnapshotOptions options) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(options, "options");
        if (!target.isMounted()) {
            throw new IllegalArgumentException("Target widget is not mounted");
        }
        @Nullable Widget walk = target;
        while (walk != null && walk.parent() != null) {
            walk = walk.parent();
        }
        if (walk != root) {
            throw new IllegalArgumentException("Target widget belongs to a different UIRuntime");
        }
        if (currentScene == null) {
            throw new IllegalStateException("Target widget has no committed scene node; commit the runtime first");
        }
        @Nullable SceneNode source = projector.lastNode(target);
        if (source == null) {
            throw new IllegalStateException("Target widget has no committed scene node; commit the runtime first");
        }
        EvaluatedPose effectivePose = pose != null ? pose
                : currentScene.hasCompositionTracks()
                        ? EvaluatedPose.sample(currentScene.compositionTracks(), compositionTimeNanos)
                        : EvaluatedPose.EMPTY;
        SceneNode frozen = GhostSnapshot.freezeSubtree(source, effectivePose);
        Rect sourceBounds = projector.lastBounds(target);
        Rect rawBounds = options.includeVisualOverflow()
                ? sourceBounds.union(frozen.localBounds())
                : sourceBounds;
        Rect captureBounds = rawBounds.isEmpty()
                ? Rect.EMPTY
                : rawBounds.outset(options.padding(), options.padding());
        float effectiveScale = options.scaleFactor() > 0f ? options.scaleFactor() : defaultScale;
        SceneNode shiftedRoot = captureBounds.isEmpty()
                ? new GroupNode(Long.MIN_VALUE, List.of())
                : new TransformNode(Long.MIN_VALUE,
                        Affine.translate(-captureBounds.x(), -captureBounds.y()), frozen);
        Scene snapshotScene = Scene.of(commitVersion, captureBounds.size(), effectiveScale,
                options.backgroundColor(), shiftedRoot);
        return new WidgetSnapshot(snapshotScene, sourceBounds, captureBounds, effectiveScale);
    }
}
