package org.glavo.oruto.core;

import java.util.ArrayDeque;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.adorner.AdornerRegistry;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.dnd.DragManager;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.input.AccessKeyManager;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.internal.TransitionCoordinator;
import org.glavo.oruto.core.layout.LayoutEngine;
import org.glavo.oruto.core.scene.SceneProjector;
import org.glavo.oruto.core.semantics.SemanticsBus;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Tracks published scenes, hit-test snapshot history, surface generation, and transactional scene projection.
@NotNullByDefault
final class PublishedFrameState {
    /// Small ring of recent publications accommodating delayed asynchronous presentation.
    private final ArrayDeque<HitTestSnapshot> hitHistory = new ArrayDeque<>(4);
    /// Retained fragments and their transactional projection cache.
    final SceneProjector projector;
    /// Surface replacement does not invalidate persistent component identity.
    long surfaceGeneration = 1;
    /// Last completed logical publication.
    @Nullable CommitSnapshot snapshot;
    /// Most recent published scene.
    @Nullable Scene scene;
    /// Geometry accepted atomically with the latest scene.
    @Nullable HitTestSnapshot hits;
    /// Scene awaiting atomic publication.
    private @Nullable Scene stagedScene;
    /// Hit geometry awaiting publication alongside the staged scene.
    private @Nullable HitTestSnapshot stagedHits;
    /// Counters for the last successful publication.
    CommitMetrics lastMetrics = CommitMetrics.EMPTY;
    /// Most recent failed recovery, cleared on a later successful publish.
    @Nullable Throwable failure;

    /// Creates frame state bound to the runtime's transition coordinator.
    PublishedFrameState(TransitionCoordinator transitions) {
        this.projector = CoreInternalAccess.bindTransitions(new SceneProjector(), transitions);
    }

    /// Last published version, or zero before the first commit.
    long commitVersion() {
        return snapshot == null ? 0 : snapshot.commitVersion();
    }

    /// Advances once per committed scroll change, including absolute virtual list seeks.
    long scrollEpoch() {
        return hits == null ? 0 : hits.scrollEpoch();
    }

    /// Returns retained geometry for causal checks, or null for an expired publication.
    @Nullable HitTestSnapshot hitTestSnapshot(long version) {
        if (hits != null && hits.commitVersion() == version) return hits;
        for (var historical : hitHistory) {
            if (historical.commitVersion() == version) return historical;
        }
        return null;
    }

    /// Projects the scene and builds or reuses its geometric hit-test snapshot with fault isolation.
    boolean projectAndStage(UIRuntime runtime, Size size, float scale, Color background, long compositionTimeNanos,
                            int pending, boolean hitGeometryDirty, LayoutEngine engine,
                            FocusManager focus, AccessKeyManager accessKeys, DragManager drag,
                            AdornerRegistry adorners, SemanticsBus semantics) {
        boolean rebuiltHits;
        while (true) {
            @Nullable Widget activeRoot = runtime.root();
            try {
                var order = CoreInternalAccess.buildPaintOrder(runtime);
                @Nullable Scene candidate = CoreInternalAccess.stageScene(projector, activeRoot,
                        commitVersion() + 1, size, scale, background, null,
                        drag.overlayNode(), drag.overlayOffset(), compositionTimeNanos, order);
                boolean reuseHits = hits != null && !hitGeometryDirty && !projector.transformsChanged()
                        && hits.surfaceGeneration() == surfaceGeneration
                        && (pending & DirtyDomain.STRUCTURE.mask()) == 0
                        && ((pending & DirtyDomain.LAYOUT.mask()) == 0 || engine.unchangedTextGeometry()
                        && hits.viewportSize().equals(size) && hits.scaleFactor() == scale);
                rebuiltHits = !reuseHits;
                HitTestSnapshot geometry = reuseHits
                        ? hits.withVersion(commitVersion() + 1)
                        : CoreInternalAccess.createHitTestSnapshot(commitVersion() + 1, surfaceGeneration,
                                size, scale, activeRoot, hits, order,
                                CoreInternalAccess.projectedTransforms(projector), compositionTimeNanos);
                // Record top-level overlays against the freshly staged snapshot so focus rings, KeyTips,
                // and adorners stay frame-locked without lagging one frame behind scrolls or transforms.
                boolean needsPose = (focus.isFocusVisible() || !focus.activeGroupOverlays().isEmpty()
                        || accessKeys.isActive() || adorners.hasActivePaintAdorners())
                        && !candidate.compositionTracks().isEmpty();
                EvaluatedPose pose = needsPose
                        ? EvaluatedPose.sample(candidate, compositionTimeNanos)
                        : EvaluatedPose.EMPTY;
                var topOverlay = TopLevelOverlayPainters.combine(
                        TopLevelOverlayPainters.combine(
                                TopLevelOverlayPainters.focusOverlay(focus, geometry, pose, size),
                                TopLevelOverlayPainters.keyTipOverlay(accessKeys, geometry, pose)),
                        TopLevelOverlayPainters.combine(
                                drag.overlayPainter(),
                                adorners.overlayPainter(geometry, pose)));
                if (topOverlay != null) {
                    var overlayList = DisplayList.record(topOverlay);
                    if (!overlayList.isEmpty()) {
                        var wrapped = new GroupNode(Long.MAX_VALUE - 1, List.of(candidate.root(),
                                new DisplayListNode(Long.MAX_VALUE, new Point(0, 0), overlayList)));
                        candidate = Scene.of(candidate.commitVersion(), candidate.viewportSize(),
                                candidate.scaleFactor(), candidate.backgroundColor(), wrapped,
                                candidate.compositionTracks());
                    }
                }
                stagedScene = candidate;
                stagedHits = geometry;
                break;
            } catch (HitTestSnapshot.PartFailure failure) {
                projector.rejectProjection();
                runtime.handleFault(failure.owner(), failure.failure());
            } catch (RuntimeException failure) {
                @Nullable Widget owner = projector.failedWidget();
                projector.rejectProjection();
                if (owner == null) throw failure;
                runtime.handleFault(owner, failure);
            }
        }
        if (semantics.isSubscribed()) semantics.stage(stagedHits);
        return rebuiltHits;
    }

    /// Atomically publishes staged scene, hit-test history, metrics, and commit snapshot.
    void accept(long frameTime, int pending,
                int styleResolvedNodes, @Nullable Size size, LayoutEngine engine, boolean rebuiltHits,
                SemanticsBus semantics) {
        lastMetrics = new CommitMetrics(styleResolvedNodes, engine.lastVisitedNodes(), engine.lastMeasuredNodes(),
                engine.lastPlacedNodes(), size == null ? 0 : projector.lastProjectedNodes(),
                size == null ? 0 : projector.lastRecordedDisplayLists(), rebuiltHits);
        projector.acceptProjection();
        scene = stagedScene;
        if (hits != null) {
            hitHistory.addFirst(hits);
            while (hitHistory.size() > 4) hitHistory.removeLast();
        }
        hits = stagedHits;
        semantics.acceptProjection();
        snapshot = new CommitSnapshot(commitVersion() + 1, surfaceGeneration, frameTime, pending);
        failure = null;
    }

    /// Releases temporary references after publication or rollback.
    void clearStaged() {
        stagedScene = null;
        stagedHits = null;
    }

    /// Releases cached scene and hit-test state on shutdown.
    void clear() {
        lastMetrics = CommitMetrics.EMPTY;
        hitHistory.clear();
        hits = null;
        scene = null;
    }
}
