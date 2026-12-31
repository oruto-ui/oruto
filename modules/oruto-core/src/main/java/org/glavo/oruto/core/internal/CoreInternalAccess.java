package org.glavo.oruto.core.internal;

import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetHost;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.scene.SceneProjector;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;

/// Reflection-free bridge allowing {@code UIRuntime} to call package-internal hooks on exported classes
/// without exposing {@code org.glavo.oruto.core.internal} types in public or protected signatures.
@NotNullByDefault
public final class CoreInternalAccess {
    /// Hook extracting a ranked paint order from {@link WidgetHost}.
    @FunctionalInterface
    @NotNullByDefault
    public interface WidgetHostAccess {
        /// Builds the paint order for the host's current root.
        PaintOrder buildPaintOrder(WidgetHost host);
    }

    /// Hook allowing framework-owned reactive property slots to update mounted widgets during propagation.
    @FunctionalInterface
    @NotNullByDefault
    public interface ReactivePropApplier {
        /// Executes {@code action} against {@code target}'s host under reactive-prop permission.
        void apply(Widget target, Runnable action);
    }

    /// Hook attaching transitions to a {@link SceneProjector}.
    @FunctionalInterface
    @NotNullByDefault
    public interface SceneProjectorBinder {
        /// Attaches the transition coordinator and returns the projector.
        SceneProjector bind(SceneProjector projector, @Nullable TransitionCoordinator transitions);
    }

    /// Hook reading the candidate visual transform map from a {@link SceneProjector}.
    @FunctionalInterface
    @NotNullByDefault
    public interface ProjectedTransformsAccess {
        /// Returns an unmodifiable view of staged or accepted projected transforms.
        @UnmodifiableView Map<Widget, ProjectedComposition> projectedTransforms(SceneProjector projector);
    }

    /// Hook staging a scene using a precomputed paint order.
    @FunctionalInterface
    @NotNullByDefault
    public interface SceneStageAccess {
        /// Stages the next immutable scene snapshot.
        Scene stage(SceneProjector projector, @Nullable Widget root, long version, Size viewport, float scale,
                    Color background, @Nullable Consumer<Canvas> topOverlay,
                    @Nullable SceneNode overlayNode, @Nullable Point overlayOffset,
                    long frameTimeNanos, @Nullable PaintOrder precomputedOrder);
    }

    /// Hook constructing a {@link HitTestSnapshot} with precomputed order and visual transforms.
    @FunctionalInterface
    @NotNullByDefault
    public interface HitTestSnapshotFactory {
        /// Creates a snapshot sharing the staged scene's ordering and transforms.
        HitTestSnapshot create(long commitVersion, long surfaceGeneration, Size viewportSize, float scaleFactor,
                               @Nullable Widget root, @Nullable HitTestSnapshot previous,
                               @Nullable PaintOrder precomputedOrder,
                               @Nullable Map<Widget, ProjectedComposition> transforms, long nowNanos);
    }

    /// Hook allowing internal core components to update an {@code ActivityWidget}'s mode during reconciliation.
    @FunctionalInterface
    @NotNullByDefault
    public interface ActivityModeSetter {
        /// Applies {@code visible} mode to {@code activity} without external mutation phase checks.
        void setVisible(Widget activity, boolean visible);
    }

    /// Registered {@link WidgetHost} hook.
    private static volatile @Nullable WidgetHostAccess widgetHost;
    /// Registered reactive-prop applier.
    private static volatile @Nullable ReactivePropApplier propApplier;
    /// Registered {@code ActivityWidget} mode setter.
    private static volatile @Nullable ActivityModeSetter activityModeSetter;
    /// Registered {@link SceneProjector} transition binder.
    private static volatile @Nullable SceneProjectorBinder projectorBinder;
    /// Registered {@link SceneProjector} transform reader.
    private static volatile @Nullable ProjectedTransformsAccess projectedTransforms;
    /// Registered {@link SceneProjector} staging hook.
    private static volatile @Nullable SceneStageAccess sceneStage;
    /// Registered {@link HitTestSnapshot} factory.
    private static volatile @Nullable HitTestSnapshotFactory hitTestFactory;

    /// Utility holder only.
    private CoreInternalAccess() {}

    /// Registers {@link WidgetHost}'s internal paint-order hook.
    public static void registerWidgetHost(WidgetHostAccess access) {
        widgetHost = Objects.requireNonNull(access);
    }

    /// Registers the framework-owned reactive-prop applier.
    public static void registerReactivePropApplier(ReactivePropApplier applier) {
        propApplier = Objects.requireNonNull(applier);
    }

    /// Registers {@code ActivityWidget}'s internal mode setter.
    public static void registerActivityModeSetter(ActivityModeSetter setter) {
        activityModeSetter = Objects.requireNonNull(setter);
    }

    /// Updates an {@code ActivityWidget}'s visibility mode during internal reconciliation.
    public static void setActivityVisible(Widget activity, boolean visible) {
        Objects.requireNonNull(activityModeSetter, "ActivityModeSetter not initialized")
                .setVisible(activity, visible);
    }

    /// Executes a framework-owned reactive property setter on {@code target}.
    public static void applyReactiveProp(Widget target, Runnable action) {
        var applier = propApplier;
        if (applier != null && target.isMounted()) {
            applier.apply(target, action);
        } else {
            action.run();
        }
    }

    /// Registers {@link SceneProjector}'s internal hooks.
    public static void registerSceneProjector(SceneProjectorBinder binder,
                                              ProjectedTransformsAccess transforms,
                                              SceneStageAccess stage) {
        projectorBinder = Objects.requireNonNull(binder);
        projectedTransforms = Objects.requireNonNull(transforms);
        sceneStage = Objects.requireNonNull(stage);
    }

    /// Registers {@link HitTestSnapshot}'s internal factory hook.
    public static void registerHitTestSnapshot(HitTestSnapshotFactory factory) {
        hitTestFactory = Objects.requireNonNull(factory);
    }

    /// Builds the ranked paint order for {@code host}.
    public static PaintOrder buildPaintOrder(WidgetHost host) {
        return Objects.requireNonNull(widgetHost, "WidgetHost access not initialized").buildPaintOrder(host);
    }

    /// Attaches a transition coordinator to {@code projector}.
    public static SceneProjector bindTransitions(SceneProjector projector,
                                                 @Nullable TransitionCoordinator transitions) {
        return Objects.requireNonNull(projectorBinder, "SceneProjector access not initialized")
                .bind(projector, transitions);
    }

    /// Reads the staged or accepted projected transforms from {@code projector}.
    public static @UnmodifiableView Map<Widget, ProjectedComposition> projectedTransforms(SceneProjector projector) {
        return Objects.requireNonNull(projectedTransforms, "SceneProjector access not initialized")
                .projectedTransforms(projector);
    }

    /// Stages a scene snapshot with an optional precomputed paint order.
    public static Scene stageScene(SceneProjector projector, @Nullable Widget root, long version, Size viewport,
                                   float scale, Color background, @Nullable Consumer<Canvas> topOverlay,
                                   long frameTimeNanos, @Nullable PaintOrder precomputedOrder) {
        return stageScene(projector, root, version, viewport, scale, background, topOverlay,
                null, null, frameTimeNanos, precomputedOrder);
    }

    /// Stages a scene snapshot with an optional frozen subtree overlay node and precomputed paint order.
    public static Scene stageScene(SceneProjector projector, @Nullable Widget root, long version, Size viewport,
                                   float scale, Color background, @Nullable Consumer<Canvas> topOverlay,
                                   @Nullable SceneNode overlayNode, @Nullable Point overlayOffset,
                                   long frameTimeNanos, @Nullable PaintOrder precomputedOrder) {
        return Objects.requireNonNull(sceneStage, "SceneProjector access not initialized")
                .stage(projector, root, version, viewport, scale, background, topOverlay,
                        overlayNode, overlayOffset, frameTimeNanos, precomputedOrder);
    }

    /// Constructs a hit-test snapshot sharing precomputed ordering, visual transforms, and timestamp.
    public static HitTestSnapshot createHitTestSnapshot(long commitVersion, long surfaceGeneration,
                                                        Size viewportSize, float scaleFactor, @Nullable Widget root,
                                                        @Nullable HitTestSnapshot previous,
                                                        @Nullable PaintOrder precomputedOrder,
                                                        @Nullable Map<Widget, ProjectedComposition> transforms,
                                                        long nowNanos) {
        return Objects.requireNonNull(hitTestFactory, "HitTestSnapshot access not initialized")
                .create(commitVersion, surfaceGeneration, viewportSize, scaleFactor, root, previous,
                        precomputedOrder, transforms, nowNanos);
    }
}
