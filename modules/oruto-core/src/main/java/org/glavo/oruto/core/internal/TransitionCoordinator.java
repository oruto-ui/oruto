package org.glavo.oruto.core.internal;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.animation.*;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.scene.SceneProjector;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.style.TransitionSpec;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.scene.tree.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/// Coordinates one writer's departures, arrivals and resource-bearing overlays across atomic publications.
@NotNullByDefault
public final class TransitionCoordinator {
    /// A live decorator. A shared source is drawn through the very same transform as the destination.
    @NotNullByDefault
    public record Arrival(CompositionBinding binding, @Nullable SceneNode companion,
                          @Nullable MotionOpacityTrack fadeOut, boolean elevated, boolean shared, long expiry) {}

    /// A frozen scene never retains a component, subscription, or mutable painting callback.
    @NotNullByDefault
    private record Ghost(SceneNode node, CompositionBinding binding, long expiry) {}

    /// Physical position and extent derivatives in viewport units per second.
    @NotNullByDefault
    private record Velocity(float x, float y, float width, float height) {}

    /// Source information is scoped to one commit, including projection retries.
    @NotNullByDefault
    private record Departure(Rect bounds, @Nullable Velocity velocity, @Nullable SharedElementSpec spec,
                             @Nullable TransitionSpec timing, @Nullable SceneNode snapshot, @Nullable Ghost fallback) {}

    /// Writer owning the one-shot cleanup alarm.
    private final UiRuntime ui;
    /// Independent node identities for every frozen generation.
    private final GhostSnapshot snapshots = new GhostSnapshot();
    /// Accepted exit snapshots.
    private ArrayList<Ghost> ghosts = new ArrayList<>();
    /// Candidate exits, swapped into place only after publication.
    private ArrayList<Ghost> staged = new ArrayList<>();
    /// Ordinary exits staged before their widgets lose mount ownership.
    private final ArrayList<Ghost> exits = new ArrayList<>();
    /// Keyed sources removed in the current commit.
    private final Map<SharedElementKey, Departure> departures = new HashMap<>();
    /// Unmatched sources in the current projection attempt.
    private final Map<SharedElementKey, Departure> unmatched = new HashMap<>();
    /// Live transfers keep their original mount identity.
    private final Map<MountId, Departure> moves = new HashMap<>();
    /// Live elements temporarily removed from their normal stacking contexts.
    private final ArrayList<SceneNode> elevated = new ArrayList<>();
    /// Shared sample for all captures in one commit.
    private @Nullable EvaluatedPose sample;
    /// Prior sample for legacy tracks or movement inherited from a transformed ancestor.
    private @Nullable EvaluatedPose priorSample;
    /// Earliest candidate expiry.
    private long earliest = Long.MAX_VALUE;
    /// Sole pending cleanup alarm.
    private @Nullable DeadlineHandle alarm;
    /// Timestamp of the last armed alarm.
    private long armed = Long.MAX_VALUE;

    /// Binds the coordinator to one runtime.
    public TransitionCoordinator(UiRuntime ui) { this.ui = ui; }

    /// Captures immutable scene data before disposal or reparenting changes the retained path.
    public void capture(Widget widget, @Nullable AnimationTransaction transaction, HitTestSnapshot hits,
                        Scene scene, SceneProjector projector, long now, boolean moving) {
        if (widget.environment().get(Environment.REDUCED_MOTION)
                || transaction != null && transaction.disablesAnimation()) return;
        @Nullable var spec = widget.sharedElement();
        if (moving && spec == null && !widget.children().isEmpty()) spec = widget.children().getFirst().sharedElement();
        @Nullable var timing = transaction == null ? null : transaction.spec();
        if (moving && spec == null && timing == null) return;
        @Nullable var node = projector.lastNode(widget);
        @Nullable var entry = hits.entry(widget, null);
        if (node == null || entry == null || !entry.mountId().equals(widget.mountId())) return;
        if (sample == null) sample = EvaluatedPose.sample(scene.compositionTracks(), now);
        @Nullable var bounds = hits.visualBounds(widget, null, sample);
        if (bounds == null) return;
        @Nullable Velocity velocity = null;
        if (moving || spec != null) {
            velocity = velocity(projector.lastMotion(widget), projector.lastBounds(widget), now);
            if (velocity == null && scene.compositionTracks().hasActiveTracks(now)) {
                // A legacy transform or enclosing motion has no local scalar channels to query.
                long interval = 100_000L;
                if (priorSample == null) priorSample = EvaluatedPose.sample(scene.compositionTracks(), now - interval);
                @Nullable var prior = hits.visualBounds(widget, null, priorSample);
                if (prior != null && !prior.equals(bounds)) {
                    float rate = 1_000_000_000f / interval;
                    velocity = new Velocity((bounds.x() - prior.x()) * rate, (bounds.y() - prior.y()) * rate,
                            (bounds.width() - prior.width()) * rate, (bounds.height() - prior.height()) * rate);
                }
            }
        }
        if (moving) {
            moves.putIfAbsent(widget.mountId(), new Departure(bounds, velocity, spec, timing, null, null));
            return;
        }
        @Nullable Ghost exit = null;
        @Nullable var descriptor = widget.exitTransition();
        if (descriptor != null && descriptor != PresenceTransition.NONE) {
            var clock = TransitionTiming.of(descriptor.transition() == null ? timing : descriptor.transition(), now);
            var binding = clock.presence(descriptor, projector.lastBounds(widget), false);
            long duration = TransitionTiming.duration(binding);
            if (duration > 0) {
                @Nullable var frozen = snapshots.capture(scene.root(), node, sample, binding);
                if (frozen != null) exit = new Ghost(frozen, binding, expiry(now, duration));
            }
        }
        if (spec != null && spec.mode() == SharedElementMode.SNAPSHOT_CROSSFADE && !bounds.isEmpty()) {
            @Nullable var frozen = snapshots.capture(scene.root(), node, sample, null);
            if (frozen != null && departures.putIfAbsent(spec.key(),
                    new Departure(bounds, velocity, spec, timing, frozen, exit)) == null) return;
        }
        if (exit != null) exits.add(exit);
    }

    /// Preserves the incoming translation and scale velocity when reversing before the next presentation.
    private static @Nullable Velocity velocity(@Nullable MotionTransformTrack track, Rect box, long now) {
        if (track == null || !track.isActiveAt(now)) return null;
        float sx = track.scaleX().velocityAt(now), sy = track.scaleY().velocityAt(now);
        return new Velocity(track.translateX().velocityAt(now) + sx * (box.x() - track.pivotX()),
                track.translateY().velocityAt(now) + sy * (box.y() - track.pivotY()),
                sx * box.width(), sy * box.height());
    }

    /// Starts a new attempt without consuming captures or mutating the accepted overlays.
    public void begin(long now, boolean reduced) {
        staged.clear();
        elevated.clear();
        unmatched.clear();
        earliest = Long.MAX_VALUE;
        if (reduced) return;
        if (!departures.isEmpty()) unmatched.putAll(departures);
        for (int i = 0; i < ghosts.size(); i++) {
            var ghost = ghosts.get(i);
            if (ghost.expiry > now) staged.add(ghost);
        }
        if (!exits.isEmpty()) staged.addAll(exits);
    }

    /// Chooses a paired flight before considering an ordinary entrance.
    public @Nullable Arrival arrival(Widget widget, Rect bounds, long now, boolean fresh, @Nullable Arrival previous) {
        @Nullable var move = moves.isEmpty() ? null : moves.get(widget.mountId());
        if (move == null && previous == null
                && (!fresh || widget.enterTransition() == null && widget.sharedElement() == null)) return null;
        @Nullable var tx = widget.effectiveTransaction();
        if (widget.environment().get(Environment.REDUCED_MOTION) || tx != null && tx.disablesAnimation()) return null;
        @Nullable var implicit = tx == null ? null : tx.spec();
        if (move != null) return flight(widget, bounds, now, move, move.spec, implicit);
        if (!fresh) return previous != null && previous.expiry > now ? previous : null;
        @Nullable var shared = widget.sharedElement();
        if (shared != null && shared.mode() == SharedElementMode.SNAPSHOT_CROSSFADE && !bounds.isEmpty()) {
            @Nullable var source = unmatched.remove(shared.key());
            if (source != null) return flight(widget, bounds, now, source, shared, implicit);
        }
        @Nullable var enter = widget.enterTransition();
        if (enter == null || enter == PresenceTransition.NONE || ui.commitVersion() == 0 && implicit == null) return null;
        var clock = TransitionTiming.of(enter.transition() == null ? implicit : enter.transition(), now);
        var binding = clock.presence(enter, bounds, true);
        long duration = TransitionTiming.duration(binding);
        return duration == 0 ? null : new Arrival(binding, null, null, false, false, expiry(now, duration));
    }

    /// Offset of the enclosing scroll space in logical viewport coordinates.
    private static Affine origin(Widget widget) {
        double x = 0, y = 0;
        for (@Nullable var p = widget.parent(); p != null; p = p.parent()) {
            if (!p.isViewportClipBoundary()) continue;
            var bounds = PaintOrder.bounds(p);
            x += bounds.x();
            y += bounds.y();
            if (p instanceof ScrollableViewport scroll) {
                x -= scroll.scrollTranslationX();
                y -= scroll.scrollTranslationY();
            }
        }
        return Affine.translate((float) x, (float) y);
    }

    /// Re-expresses the source rectangle in the destination's enclosing scroll coordinates.
    private @Nullable Arrival flight(Widget widget, Rect target, long now, Departure from,
                                     @Nullable SharedElementSpec spec, @Nullable TransitionSpec implicit) {
        var source = from.bounds;
        if (target.isEmpty() || source.isEmpty()) return null;
        @Nullable var timing = spec == null ? null : spec.transition();
        if (timing == null && from.spec != null) timing = from.spec.transition();
        if (timing == null) timing = implicit != null ? implicit : from.timing;
        var clock = TransitionTiming.of(timing, now);
        var offset = origin(widget);
        float x = source.x() - (target.x() + offset.m02()), y = source.y() - (target.y() + offset.m12());
        float sx = source.width() / target.width(), sy = source.height() / target.height();
        @Nullable var v = from.velocity;
        var transform = new MotionTransformTrack(CompositionSlot.allocate().id(),
                v == null ? clock.motion(x, 0) : clock.motion(x, 0, v.x),
                v == null ? clock.motion(y, 0) : clock.motion(y, 0, v.y),
                v == null ? clock.motion(sx, 1) : clock.motion(sx, 1, v.width / target.width()),
                v == null ? clock.motion(sy, 1) : clock.motion(sy, 1, v.height / target.height()),
                new ScalarMotion.Constant(0), target.x(), target.y());
        @Nullable MotionOpacityTrack fadeIn = null, fadeOut = null;
        @Nullable SceneNode companion = null;
        if (from.snapshot != null) {
            fadeIn = new MotionOpacityTrack(CompositionSlot.allocate().id(), clock.motion(0, 1));
            fadeOut = new MotionOpacityTrack(CompositionSlot.allocate().id(), clock.motion(1, 0));
            var align = Affine.translate(target.x(), target.y()).multiply(Affine.scale(1 / sx, 1 / sy))
                    .multiply(Affine.translate(-source.x(), -source.y()));
            companion = new TransformNode(snapshots.id(), align, from.snapshot);
        }
        var binding = new CompositionBinding(transform, fadeIn);
        long duration = Math.max(TransitionTiming.duration(binding), TransitionTiming.duration(fadeOut));
        return duration == 0 ? null : new Arrival(binding, companion, fadeOut,
                spec == null || spec.elevateDuringFlight(), true, expiry(now, duration));
    }

    /// Reserves the scheduler's empty-queue sentinel.
    private static long expiry(long now, long duration) {
        return now >= Long.MAX_VALUE - duration ? Long.MAX_VALUE - 1 : now + duration;
    }

    /// Isolates shared content from intermediate ancestor clips until the exact settlement commit.
    public void place(Widget widget, Arrival arrival, SceneNode node) {
        if (arrival.elevated) elevated.add(new TransformNode((22L << 56) | widget.nodeId(), origin(widget), node));
        if (arrival.elevated || arrival.companion != null) earliest = Math.min(earliest, arrival.expiry);
    }

    /// Includes every ghost in normal scene resource discovery before the drag preview is added.
    public SceneNode overlay(SceneNode root, CompositionTrackTable.Builder tracks) {
        if (!unmatched.isEmpty()) {
            for (var source : unmatched.values()) if (source.fallback != null) staged.add(source.fallback);
        }
        if (staged.isEmpty() && elevated.isEmpty()) return root;
        var nodes = new ArrayList<SceneNode>(1 + staged.size() + elevated.size());
        nodes.add(root);
        for (var ghost : staged) {
            var binding = ghost.binding;
            if (binding.transformTrack() != null) tracks.add(binding.transformTrack());
            if (binding.opacityTrack() != null) tracks.add(binding.opacityTrack());
            if (binding.clipTrack() != null) tracks.add(binding.clipTrack());
            earliest = Math.min(earliest, ghost.expiry);
            nodes.add(ghost.node);
        }
        nodes.addAll(elevated);
        return new GroupNode(Long.MAX_VALUE - 2, nodes);
    }

    /// Commits the candidate overlays and maintains one alarm for the earliest retirement.
    public void accept() {
        var previous = ghosts;
        ghosts = staged;
        staged = previous;
        reject();
        if (earliest == armed) return;
        if (alarm != null) alarm.cancel();
        armed = earliest;
        alarm = armed == Long.MAX_VALUE ? null : ui.deadlines().scheduleAt(armed, this::prune);
    }

    /// A paint publication drops expired nodes and their resource dependencies together.
    private void prune() {
        alarm = null;
        armed = Long.MAX_VALUE;
        ui.requestCommit(DirtyDomain.PAINT);
    }

    /// Abandons tentative captures without modifying any previously accepted snapshot.
    public void reject() {
        sample = priorSample = null;
        moves.clear();
        exits.clear();
        departures.clear();
        unmatched.clear();
        staged.clear();
        elevated.clear();
    }

    /// Releases all frozen content and the cleanup alarm when the writer closes.
    public void close() {
        if (alarm != null) alarm.cancel();
        alarm = null;
        ghosts.clear();
        reject();
    }
}
