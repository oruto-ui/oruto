package org.glavo.oruto.core.input;

import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/// Arbitrates independent pointer sequences for one input dispatcher on its UI thread.
@NotNullByDefault
public final class GestureArenaManager {
    /// Writer and source of the latest committed geometry for delayed resolutions.
    private final UIRuntime runtime;
    /// Raw capture owner.
    private final InputDispatcher dispatcher;
    /// A handful of simultaneous contacts, indexed without boxing device ids.
    private final ArrayList<PointerArena> arenas = new ArrayList<>();
    /// Inter-tap waits outlive the arena that confirmed the previous release.
    private final ArrayList<SerialTapGestureRecognizer> series = new ArrayList<>();
    /// Visited registrations. True also marks the nearest drag source on a dispatched branch.
    private @Nullable IdentityHashMap<Widget, Boolean> visited;
    /// Whether the current press used the shared traversal buffer.
    private boolean enrolling;
    /// Unique even across simultaneous contacts and reused ids.
    private long nextSequence = 1;

    /// Binds arbitration to the dispatcher's writer.
    GestureArenaManager(UIRuntime runtime, InputDispatcher dispatcher) {
        this.runtime = runtime;
        this.dispatcher = dispatcher;
    }

    /// Whether any sequence is collecting, competing, held or owned.
    public boolean hasAnyActiveArena() {
        return !arenas.isEmpty();
    }

    /// Watches a completed tap for lifecycle cancellation.
    void watchSeries(SerialTapGestureRecognizer recognizer) {
        series.add(recognizer);
    }

    /// Releases a completed or interrupted series.
    void forgetSeries(SerialTapGestureRecognizer recognizer) {
        series.remove(recognizer);
    }

    /// Finds a contact without allocating a map key.
    private @Nullable PointerArena find(int pointerId) {
        for (int i = 0; i < arenas.size(); i++) {
            var arena = arenas.get(i);
            if (arena.pointerId == pointerId) return arena;
        }
        return null;
    }

    /// Visits only registrations along a branch that received the press.
    void enrollBranch(PointerEvent down, Widget target, @Nullable PartId part) {
        boolean seekDrag = down.button() <= 1 && !runtime.dragManager().isDragging().peek();
        for (@Nullable Widget owner = target; owner != null; owner = owner.parent()) {
            boolean drag = seekDrag && owner.dragSource() != null;
            if (seekDrag && (drag || owner.hitTestPolicy() == HitTestPolicy.MODAL_BARRIER)) seekDrag = false;
            if (!owner.hasGestureRecognizers() && !drag) continue;
            enrolling = true;
            if (visited == null) visited = new IdentityHashMap<>();
            // A shared ancestor may be the nearest drag source only on a later branch.
            @Nullable Boolean prior = visited.get(owner);
            if (prior == Boolean.TRUE || prior != null && !drag) continue;
            visited.put(owner, drag);
            if (prior == null) {
                @Nullable PartId ownerPart = owner == target ? part : null;
                for (var recognizer : owner.gestureRecognizers()) {
                    enroll(down, owner, ownerPart, recognizer);
                }
            }
            if (drag) enroll(down, owner, null, runtime.dragManager().arenaRecognizer());
        }
    }

    /// Inserts candidates stably so equal priority preserves route and registration order.
    private void enroll(PointerEvent down, Widget owner, @Nullable PartId part, GestureRecognizer recognizer) {
        if (!recognizer.acceptsPointerDown(down, owner, part)) return;
        @Nullable PointerArena arena = find(down.pointerId());
        if (arena == null) {
            arena = new PointerArena(down);
            arenas.add(arena);
        }
        if (arena.state != GestureArenaState.OPEN) return;
        var entry = new Entry(arena, recognizer, owner, part);
        int index = arena.members.size();
        while (index > 0 && arena.members.get(index - 1).priority < entry.priority) index--;
        arena.members.add(index, entry);
        recognizer.onArenaEnter(entry, down);
    }

    /// Clears per-press traversal state even if a filter or raw listener failed.
    void clearEnrollment() {
        if (enrolling) {
            Objects.requireNonNull(visited).clear();
            enrolling = false;
        }
    }

    /// Honors capture decisions before considering any claims made during enrollment.
    void closeEnrollment(int pointerId, @Nullable Widget exclusiveOwner, boolean interruptible) {
        @Nullable var arena = find(pointerId);
        if (arena == null) return;
        arena.interruptible = interruptible;
        if (exclusiveOwner != null) onExclusiveCaptureAcquired(pointerId, exclusiveOwner);
        if (arena.state != GestureArenaState.OPEN) return;
        arena.state = GestureArenaState.PENDING;
        arena.validate();
        // Raw DOWN decisions must be final before an older winner can be displaced.
        if (exclusiveOwner == null) {
            for (int i = 0; i < arena.members.size() && arena.state == GestureArenaState.PENDING; i++) {
                var entry = arena.members.get(i);
                if (entry.isActive() && entry.recognizer instanceof ScaleGestureRecognizer scale) {
                    scale.tryUpgrade(entry, this);
                }
            }
        }
        arena.settle();
    }

    /// Checks identity as well as the physical contact, which may already have been reused.
    private boolean claimable(Entry entry) {
        var arena = entry.arena;
        return entry.isActive() && !arena.up && !arena.cancelling && !runtime.isClosed()
                && find(arena.pointerId) == arena && arena.surfaceGeneration == runtime.surfaceGeneration()
                && (arena.state == GestureArenaState.PENDING || arena.state == GestureArenaState.ACTIVE)
                && !entry.invalid();
    }

    /// Reserves a whole group before any rejection, capture or acceptance callback runs.
    boolean tryClaimAll(List<GestureArenaEntry> entries) {
        runtime.checkThread();
        if (entries.isEmpty()) return false;
        var first = (Entry) entries.getFirst();
        var pending = new ArrayList<Entry>(entries.size());
        boolean committed = false;
        try {
            for (var handle : entries) {
                var entry = (Entry) handle;
                if (entry.owner != first.owner || entry.recognizer != first.recognizer || !claimable(entry)) return false;
                if (entry.arena.state == GestureArenaState.PENDING) pending.add(entry);
            }
            for (var entry : pending) entry.arena.reserve(entry);
            for (var entry : pending) {
                if (!claimable(entry)) return false;
                entry.arena.publish(entry);
            }
            for (var handle : entries) {
                if (!claimable((Entry) handle)) return false;
            }
            committed = true;
            return true;
        } finally {
            if (!committed) {
                for (var handle : entries) {
                    var entry = (Entry) handle;
                    if (entry.state() == GestureArenaState.ACTIVE) entry.arena.end();
                    else if (entry.isActive()) entry.resolve(GestureDisposition.REJECTED);
                }
            }
        }
    }

    /// Only an explicitly cooperative descendant on the same surface can yield.
    private boolean mayUpgrade(Entry arriving, PointerArena arena) {
        @Nullable var winner = arena.winner;
        if (winner == null || winner.recognizer == arriving.recognizer || !claimable(winner)
                || arena.surfaceGeneration != arriving.surfaceGeneration()
                || arena.last.action() == PointerAction.UP || !winner.recognizer.allowsMultiPointerTakeover()) return false;
        for (@Nullable Widget w = winner.owner; w != null; w = w.parent()) {
            if (w == arriving.owner) return true;
        }
        return false;
    }

    /// Finds the latest eligible contact without retaining rejected scale entries.
    @Nullable PointerEvent upgradeCandidate(GestureArenaEntry arrivingEntry) {
        var arriving = (Entry) arrivingEntry;
        for (int i = arenas.size() - 1; i >= 0; i--) {
            var arena = arenas.get(i);
            if (mayUpgrade(arriving, arena)
                    && arriving.recognizer.acceptsPointerDown(arena.down, arriving.owner, arriving.part)) {
                return arena.last;
            }
        }
        return null;
    }

    /// Replaces a consenting winner without reopening the stream to ordinary recognizers.
    @Nullable GestureArenaEntry tryUpgradeActivePointer(GestureArenaEntry arrivingEntry, int activePointerId) {
        runtime.checkThread();
        var arriving = (Entry) arrivingEntry;
        @Nullable var arena = find(activePointerId);
        if (arena == null || !claimable(arriving) || !mayUpgrade(arriving, arena)) return null;
        var old = Objects.requireNonNull(arena.winner);
        var replacement = new Entry(arena, arriving.recognizer, arriving.owner, arriving.part);
        arena.reserve(replacement);
        @Nullable var capture = dispatcher.capturedTarget(activePointerId);
        if (capture != null && capture.widget() == old.owner) dispatcher.releasePointerCapture(activePointerId);
        try {
            old.recognizer.onEnded(old);
        } catch (RuntimeException | Error failure) {
            arena.end();
            throw failure;
        }
        if (claimable(replacement) && claimable(arriving)) return replacement;
        arena.end();
        return null;
    }

    /// Only the exclusive receiver's own recognizers may remain.
    void onExclusiveCaptureAcquired(int pointerId, Widget owner) {
        @Nullable var arena = find(pointerId);
        if (arena == null) return;
        arena.interruptible = false;
        var drag = runtime.dragManager().arenaRecognizer();
        arena.rejectMatching(entry -> entry.owner != owner || entry.recognizer == drag);
    }

    /// Delivers a sample once, returning true if a winner owned it at any point.
    boolean dispatch(PointerEvent event) {
        @Nullable var arena = find(event.pointerId());
        if (arena == null) return false;
        if (event.surfaceGeneration() != arena.surfaceGeneration) {
            arena.end();
            return false;
        }
        if (arena.up) return false;
        arena.last = event;
        arena.cancelling = event.action() == PointerAction.CANCEL;
        arena.validate();
        if (arena.winner != null) {
            var winner = arena.winner;
            if (winner.isActive()) winner.recognizer.onPointerEvent(winner, event);
            if (dispatcher.isTracing()) {
                dispatcher.emitPreRouted(EventRouteKind.GESTURE, event.timestampNanos(),
                        "Gesture " + winner.recognizer.getClass().getSimpleName() + " " + event.action(),
                        winner.owner, winner.part, "gestureWinner", winner.owner, EventPhase.AT_TARGET, true);
            }
            return true;
        }
        for (int i = 0; i < arena.members.size() && arena.winner == null; i++) {
            var entry = arena.members.get(i);
            if (entry.isActive()) entry.recognizer.onPointerEvent(entry, event);
        }
        if (arena.winner != null && dispatcher.isTracing()) {
            var winner = arena.winner;
            dispatcher.emitPreRouted(EventRouteKind.GESTURE, event.timestampNanos(),
                    "Gesture " + winner.recognizer.getClass().getSimpleName() + " accepted " + event.action(),
                    winner.owner, winner.part, "gestureAccepted", winner.owner, EventPhase.AT_TARGET, true);
        }
        return arena.winner != null;
    }

    /// Completes release after raw controls have had a chance to click.
    void finishUp(int pointerId) {
        @Nullable var arena = find(pointerId);
        if (arena == null) return;
        arena.up = true;
        if (arena.winner != null) arena.end();
        else arena.settle();
    }

    /// Rechecks ownership after publication, including held entries without future samples.
    public void validateEntries() {
        runtime.checkThread();
        for (int i = series.size() - 1; i >= 0; i--) {
            var recognizer = series.get(i);
            if (!recognizer.pendingValid()) recognizer.cancelPending();
        }
        for (int i = arenas.size() - 1; i >= 0; i--) {
            if (i < arenas.size()) arenas.get(i).validate();
        }
    }

    /// Retires entries before the same instance can acquire another mount.
    void onUnmount(Widget widget) {
        for (int i = series.size() - 1; i >= 0; i--) series.get(i).onUnmount(widget);
        for (int i = arenas.size() - 1; i >= 0; i--) {
            if (i >= arenas.size()) continue;
            var arena = arenas.get(i);
            arena.rejectMatching(entry -> entry.owner == widget);
        }
    }

    /// Cancels the current sequence, including holds, for a single pointer.
    public void cancelPointer(int pointerId) {
        runtime.checkThread();
        @Nullable var arena = find(pointerId);
        if (arena != null) arena.end();
    }

    /// Retires all contacts even when a recognizer's cleanup fails.
    public void cancelAll() {
        runtime.checkThread();
        while (!series.isEmpty()) series.getLast().cancelPending();
        @Nullable Throwable failure = null;
        while (!arenas.isEmpty()) {
            try {
                arenas.getLast().end();
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        rethrow(failure);
    }

    /// Propagates callback failures after peer notifications.
    private static void rethrow(@Nullable Throwable failure) {
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// All claims and holds for one press.
    @NotNullByDefault
    private final class PointerArena {
        /// Device contact.
        final int pointerId;
        /// Distinguishes later uses of the same contact.
        final long sequence = nextSequence++;
        /// Presentation lifetime at press time.
        final long surfaceGeneration;
        /// Original sample for device filtering during a cooperative upgrade.
        final PointerEvent down;
        /// Most recent contact coordinates, including movement since the first victory.
        PointerEvent last;
        /// Stable slots allow callbacks to withdraw themselves or peers during delivery.
        final ArrayList<Entry> members = new ArrayList<>();
        /// Shared phase of live entries.
        GestureArenaState state = GestureArenaState.OPEN;
        /// Retained through termination so the winning sample cannot fall through to raw routing.
        @Nullable Entry winner;
        /// Whether a cancelable press competes with automatic resolution.
        boolean interruptible;
        /// Release has already been delivered.
        boolean up;
        /// Cancellation samples cannot produce new winners.
        boolean cancelling;

        /// Starts enrollment for a single contact.
        PointerArena(PointerEvent down) {
            this.down = last = down;
            pointerId = down.pointerId();
            surfaceGeneration = down.surfaceGeneration();
        }

        /// Rejects stale mounts, disabled branches and targets behind a modal barrier.
        void validate() {
            @Nullable var frame = runtime.lastHitTestSnapshot();
            if (frame == null || runtime.surfaceGeneration() != surfaceGeneration
                    || frame.surfaceGeneration() != surfaceGeneration) {
                end();
                return;
            }
            rejectMatching(Entry::invalid);
        }

        /// Retires all affected entries before a callback can claim ownership for a peer.
        void rejectMatching(Predicate<Entry> affected) {
            if (winner != null) {
                if (affected.test(winner)) end();
                return;
            }
            boolean changed = false;
            for (int i = 0; i < members.size(); i++) {
                var entry = members.get(i);
                if (entry.isActive() && affected.test(entry)) {
                    entry.rejected = true;
                    changed = true;
                }
            }
            if (changed) {
                try {
                    notifyRejected();
                } finally {
                    settle();
                }
            }
        }

        /// Resolves deferred claims first, then applies sole-survivor and release rules.
        void settle() {
            if (state != GestureArenaState.PENDING || cancelling) return;
            @Nullable Entry first = null;
            boolean multiple = false;
            boolean held = false;
            for (int i = 0; i < members.size(); i++) {
                var entry = members.get(i);
                if (!entry.isActive()) continue;
                if (entry.claimed) {
                    accept(entry);
                    return;
                }
                if (first == null) first = entry;
                else multiple = true;
                held |= entry.holding;
            }
            if (first == null) {
                end();
            } else if (!held && up) {
                if (interruptible) end();
                else accept(first);
            } else if (!held && !interruptible && !multiple && first.recognizer.acceptsSoleSurvivorOnClose()) {
                accept(first);
            }
        }

        /// Commits ownership before callbacks so no peer can win reentrantly.
        void accept(Entry entry) {
            if (state != GestureArenaState.PENDING || cancelling || !entry.isActive()) return;
            if (runtime.isClosed()) {
                end();
                return;
            }
            if (entry.invalid()) {
                rejectMatching(Entry::invalid);
                return;
            }
            reserve(entry);
            publish(entry);
        }

        /// Makes competing handles inert without calling user code.
        void reserve(Entry entry) {
            winner = entry;
            state = GestureArenaState.ACTIVE;
        }

        /// Completes delivery after every participating arena has reserved its winner.
        void publish(Entry entry) {
            try {
                try {
                    notifyRejected();
                } finally {
                    members.clear();
                    if (entry.isActive()) dispatcher.onArenaWinnerAccepted(pointerId);
                    if (entry.isActive()) entry.recognizer.onAccepted(entry);
                }
            } finally {
                if (up) end();
            }
        }

        /// Notifies every remaining loser even if one callback throws.
        void notifyRejected() {
            @Nullable Throwable failure = null;
            for (int i = 0; i < members.size(); i++) {
                var entry = members.get(i);
                if (entry == winner || entry.notified || entry.isActive()) continue;
                entry.notified = true;
                try {
                    entry.recognizer.onRejected(entry);
                } catch (RuntimeException | Error ex) {
                    if (failure == null) failure = ex;
                    else if (failure != ex) failure.addSuppressed(ex);
                }
            }
            rethrow(failure);
        }

        /// Detaches the sequence before callbacks so obsolete handles stay inert.
        void end() {
            if (state == GestureArenaState.ENDED) return;
            state = GestureArenaState.ENDED;
            arenas.remove(this);
            try {
                notifyRejected();
            } finally {
                members.clear();
                if (winner != null) winner.recognizer.onEnded(winner);
            }
        }
    }

    /// One registration in one pointer sequence.
    @NotNullByDefault
    private final class Entry implements GestureArenaEntry {
        /// Sequence shared with competing recognizers.
        final PointerArena arena;
        /// Recipient of this entry's callbacks.
        final GestureRecognizer recognizer;
        /// Registration site.
        final Widget owner;
        /// Original widget lifetime.
        final MountId mount;
        /// Owner's hit part, if any.
        final @Nullable PartId part;
        /// Priority frozen at enrollment.
        final int priority;
        /// Explicit claim deferred until enrollment closes.
        boolean claimed;
        /// Withdrawal or lifecycle rejection before a winner was selected.
        boolean rejected;
        /// Rejection has been delivered, including during nested cleanup.
        boolean notified;
        /// Prevents automatic resolution.
        boolean holding;

        /// Binds the entry to the press route.
        Entry(PointerArena arena, GestureRecognizer recognizer, Widget owner, @Nullable PartId part) {
            this.arena = arena;
            this.recognizer = recognizer;
            this.owner = owner;
            this.mount = owner.mountId();
            this.part = part;
            priority = recognizer.priority();
        }

        /// Checks live mount, disabled state and modal coverage against the published route.
        boolean invalid() {
            @Nullable var frame = runtime.lastHitTestSnapshot();
            return frame == null || !owner.isMounted() || !mount.equals(owner.mountId())
                    || frame.isBlocked(owner, part, runtime.visualPose());
        }

        /// Device contact.
        @Override public int pointerId() { return arena.pointerId; }

        /// Unique press number.
        @Override public long gestureSequence() { return arena.sequence; }

        /// Registration site.
        @Override public Widget owner() { return owner; }

        /// Original mount.
        @Override public MountId mountId() { return mount; }

        /// Original hit part.
        @Override public @Nullable PartId partId() { return part; }

        /// Original surface lifetime.
        @Override public long surfaceGeneration() { return arena.surfaceGeneration; }

        /// Losers are terminal before any callback can claim a second victory.
        @Override public GestureArenaState state() {
            return rejected || arena.winner != null && arena.winner != this ? GestureArenaState.ENDED : arena.state;
        }

        /// Whether this entry can still participate.
        @Override public boolean isActive() { return state() != GestureArenaState.ENDED; }

        /// Resolves once, checking current geometry for asynchronous claims.
        @Override public void resolve(GestureDisposition disposition) {
            if (!isActive()) return;
            runtime.checkThread();
            Objects.requireNonNull(disposition);
            if (disposition == GestureDisposition.REJECTED) {
                rejected = true;
                notified = true;
                try {
                    recognizer.onRejected(this);
                } finally {
                    if (arena.winner == this) arena.end();
                    else arena.settle();
                }
            } else if (arena.state == GestureArenaState.OPEN) {
                claimed = true;
            } else if (arena.state == GestureArenaState.PENDING) {
                arena.validate();
                arena.accept(this);
            }
        }

        /// Holds are independent across entries.
        @Override public void hold() {
            if (!isActive()) return;
            runtime.checkThread();
            if (arena.winner == null) holding = true;
        }

        /// The final release resumes a deferred decision.
        @Override public void release() {
            if (!holding || !isActive()) return;
            runtime.checkThread();
            holding = false;
            arena.validate();
            arena.settle();
        }
    }
}
