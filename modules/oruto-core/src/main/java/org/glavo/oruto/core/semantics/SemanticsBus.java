package org.glavo.oruto.core.semantics;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.HitTestEntry;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Writer-confined semantic projections with transactional publication and checked actions.
@NotNullByDefault
public final class SemanticsBus implements AutoCloseable {
    /// A subscription starts with a complete tree, then receives incremental patches.
    @NotNullByDefault
    public final class Subscription implements AutoCloseable {
        /// Callback for published patches.
        private final Consumer<SemanticTreePatch> listener;
        /// Whether this consumer has received the initial snapshot.
        private boolean initialized;

        /// Created only by subscribe.
        private Subscription(Consumer<SemanticTreePatch> listener) {
            this.listener = listener;
        }

        /// Stops notifications. The final subscriber releases the retained tree.
        @Override
        public void close() {
            if (closed) return;
            runtime.checkThread();
            subscribers.remove(this);
            if (subscribers.isEmpty()) current = staged = null;
        }
    }

    /// Owning writer.
    private final UIRuntime runtime;
    /// Ordered recipients of committed deltas.
    private final List<Subscription> subscribers = new ArrayList<>();
    /// Commands independent of mounted menus.
    private final CommandRegistry commands = new CommandRegistry();
    /// Most recent accepted projection.
    private @Nullable SemanticProjection current;
    /// Candidate held until atomic publication.
    private @Nullable SemanticProjection staged;
    /// Part identifiers are never reused after removal.
    private long nextPart = -1;
    /// Number of candidate trees actually built.
    private long projections;
    /// Only one notification turn per publication.
    private boolean ready;
    /// Rejects late subscriptions.
    private boolean closed;

    /// Creates a dormant bus with no semantic tree.
    public SemanticsBus(UIRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime);
    }

    /// Activates projection at the next commit, even on an otherwise idle surface.
    public Subscription subscribe(Consumer<SemanticTreePatch> listener) {
        if (closed) throw new IllegalStateException("Closed semantic bus");
        var subscription = new Subscription(Objects.requireNonNull(listener));
        runtime.requestCommit(DirtyDomain.SEMANTICS);
        subscribers.add(subscription);
        return subscription;
    }

    /// Whether phase six should perform any semantic work.
    public boolean isSubscribed() {
        return !subscribers.isEmpty();
    }

    /// Projection attempts, including candidates later rolled back.
    public long projectionCount() {
        return projections;
    }

    /// Discoverable application commands.
    public CommandRegistry commands() {
        return commands;
    }

    /// Explicit host opt-in for agent control.
    public void allowAgentActions(boolean allow) {
        runtime.checkThread();
        commands.allowAgentActions(allow);
    }

    /// Stages only a subscribed tree against the matching hit geometry.
    public void stage(HitTestSnapshot hits) {
        if (!isSubscribed()) return;
        if (runtime.currentPhase() != CommitPhase.SCENE_PROJECTION) throw new IllegalStateException("Outside projection");
        projections++;
        staged = new SemanticProjection(hits, current, nextPart);
    }

    /// Makes the staged tree visible without invoking any user code.
    public void acceptProjection() {
        if (staged == null) return;
        if (runtime.currentPhase() != CommitPhase.ATOMIC_PUBLISH) throw new IllegalStateException("Outside publish");
        current = staged;
        nextPart = staged.nextPart;
        staged = null;
        ready = true;
    }

    /// Keeps the current tree intact after a rejected commit.
    public void rejectProjection() {
        staged = null;
    }

    /// Delivers a fixed recipient snapshot during the post-commit turn.
    public void notifySubscribers() {
        if (!ready || current == null) return;
        if (runtime.currentPhase() != CommitPhase.POST_COMMIT_EFFECTS) throw new IllegalStateException("Outside effects");
        ready = false;
        var accepted = current;
        var patch = accepted.patch;
        for (var sub : List.copyOf(subscribers)) {
            if (!subscribers.contains(sub)) continue;
            if (sub.initialized) sub.listener.accept(patch);
            else {
                sub.initialized = true;
                sub.listener.accept(new SemanticTreePatch(patch.commitVersion(), patch.rootId(), accepted.nodes, List.of()));
            }
        }
    }

    /// Accepted merged nodes in document order.
    public @Unmodifiable List<SemanticNode> nodes() {
        runtime.checkThread();
        return current == null ? List.of() : current.nodes;
    }

    /// Accepted unmerged raw structural nodes in document order.
    public @Unmodifiable List<SemanticNode> unmergedNodes() {
        runtime.checkThread();
        return current == null ? List.of() : current.unmergedNodes;
    }

    /// Finds a published target by its semantic identity in the merged tree.
    public @Nullable SemanticNode node(long id) {
        runtime.checkThread();
        if (current == null) return null;
        @Nullable SemanticProjection.Target target = current.targets.get(id);
        return target == null ? null : current.byTarget.get(target);
    }

    /// Finds a published target by its semantic identity in the unmerged raw tree.
    public @Nullable SemanticNode unmergedNode(long id) {
        runtime.checkThread();
        if (current == null) return null;
        @Nullable SemanticProjection.Target target = current.unmergedTargets.get(id);
        return target == null ? null : current.unmergedByTarget.get(target);
    }

    /// Dispatches a custom semantic action identified by {@code customActionId}.
    public ActionDispatchStatus dispatchCustomAction(
            long targetSemanticId,
            MountId expectedMountId,
            String customActionId,
            CallerRole caller
    ) {
        return dispatch(new SemanticActionRequest(
                targetSemanticId, expectedMountId, SemanticAction.CUSTOM,
                new SemanticCustomActionRequest(customActionId, null), caller));
    }

    /// Finds a widget or one of its parts in the accepted projection.
    public @Nullable SemanticNode node(Widget widget, @Nullable PartId part) {
        runtime.checkThread();
        return current == null ? null : current.byTarget.get(new SemanticProjection.Target(widget, part));
    }

    /// Bounds for a native query, using only a matching presentation of the same mount.
    public Rect visualBounds(SemanticNode node, HitTestSnapshot frame, EvaluatedPose pose) {
        runtime.checkThread();
        @Nullable var target = current == null ? null : current.targets.get(node.semanticId());
        if (target == null) return node.bounds();
        @Nullable var entry = frame.entry(target.widget(), target.part());
        if (entry == null || !entry.mountId().equals(node.mountId())) return node.bounds();
        return Objects.requireNonNull(frame.visualClippedBounds(target.widget(), target.part(), pose));
    }

    /// Resolves a virtual row against the currently published list and mounted slots.
    public @Nullable SemanticNode virtualItem(long listId, int index) {
        runtime.checkThread();
        if (current == null) return null;
        @Nullable var target = current.targets.get(listId);
        if (target == null || !(target.widget() instanceof VirtualListWidget<?> list)) return null;
        @Nullable Widget row = list.realizedItem(index);
        return row == null ? null : node(row, null);
    }

    /// Invokes an action in a single event batch, rechecking the binding after batch entry.
    public ActionDispatchStatus dispatch(SemanticActionRequest request) {
        runtime.checkThread();
        if (!commands.allows(request.caller())) return ActionDispatchStatus.DENIED_PERMISSION;
        if (runtime.currentPhase() == CommitPhase.EVENT_BATCH) return execute(request);
        var result = new ActionDispatchStatus[1];
        runtime.runEventBatch(() -> result[0] = execute(request));
        return result[0];
    }

    /// Resolves the live target rather than trusting an old node's flags.
    private ActionDispatchStatus execute(SemanticActionRequest request) {
        if (!commands.allows(request.caller())) return ActionDispatchStatus.DENIED_PERMISSION;
        @Nullable HitTestSnapshot hits = runtime.lastHitTestSnapshot();
        @Nullable SemanticNode node = node(request.targetSemanticId());
        if (current == null || hits == null || node == null || !node.mountId().equals(request.expectedMountId())) {
            return ActionDispatchStatus.REJECTED_STALE_TARGET;
        }
        var widget = current.targets.get(node.semanticId()).widget();
        if (!widget.isMounted() || !widget.mountId().equals(node.mountId())
                || hits.surfaceGeneration() != runtime.surfaceGeneration()) {
            return ActionDispatchStatus.REJECTED_STALE_TARGET;
        }
        if (widget.isDisabled() || hits.isBlocked(widget, node.partId(), runtime.visualPose())) {
            return ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED;
        }
        if (!node.actions().contains(request.action())) return ActionDispatchStatus.UNSUPPORTED_ACTION;
        if (request.action() == SemanticAction.CUSTOM) {
            if (node.partId() != null) return ActionDispatchStatus.UNSUPPORTED_ACTION;
            @Nullable String customId = switch (request.argument()) {
                case SemanticCustomActionRequest req -> req.id();
                case String s -> s;
                case null, default -> null;
            };
            if (customId == null) return ActionDispatchStatus.UNSUPPORTED_ACTION;
            @Nullable var entry = widget.semanticProperties().customActions().get(customId);
            if (entry == null || !entry.isEnabled()) return ActionDispatchStatus.UNSUPPORTED_ACTION;
            entry.handler().run();
            return ActionDispatchStatus.EXECUTED;
        }
        if (node.partId() == null) {
            @Nullable SemanticActionHandler customHandler = widget.semanticProperties().actions().get(request.action());
            if (customHandler != null) {
                return customHandler.perform(null, request.argument())
                        ? ActionDispatchStatus.EXECUTED
                        : ActionDispatchStatus.UNSUPPORTED_ACTION;
            }
        }
        boolean success = switch (request.action()) {
            case FOCUS -> runtime.focusManager().requestFocus(new FocusTarget(widget, node.partId()), FocusOrigin.ACCESSIBILITY);
            case REALIZE_ITEM -> widget instanceof VirtualListWidget<?> list && request.argument() instanceof Integer index
                    && list.realizeItem(index);
            case SCROLL_INTO_VIEW -> reveal(hits, widget, node.bounds());
            default -> widget instanceof Control<?, ?> control
                    && control.performAction(node.partId(), request.action(), request.argument());
        };
        return success ? ActionDispatchStatus.EXECUTED : ActionDispatchStatus.UNSUPPORTED_ACTION;
    }

    /// Reveals the target's leading edge when it lies outside the nearest viewport.
    private static boolean reveal(HitTestSnapshot hits, Widget widget, Rect bounds) {
        @Nullable Widget parent = SemanticProjection.viewport(widget);
        if (parent == null) return false;
        @Nullable HitTestEntry entry = hits.entry(parent, null);
        if (entry == null) return false;
        var box = entry.worldBounds();
        float dx = bounds.x() < box.x() ? bounds.x() - box.x() : Math.max(0, bounds.maxX() - box.maxX());
        float dy = bounds.y() < box.y() ? bounds.y() - box.y() : Math.max(0, bounds.maxY() - box.maxY());
        if (parent instanceof ScrollableViewport viewport) viewport.scrollByClamped(dx, dy);
        return true;
    }

    /// Releases all subscriptions, mounts and command callbacks.
    @Override
    public void close() {
        subscribers.clear();
        current = staged = null;
        commands.clear();
        closed = true;
    }
}
