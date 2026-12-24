package cloud.oruto.core.focus;

import cloud.oruto.core.widgets.ScrollView;
import cloud.oruto.core.widgets.VirtualList;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.Control;
import cloud.oruto.core.control.PartId;
import cloud.oruto.core.control.SubPart;
import cloud.oruto.core.control.TextInputClient;
import cloud.oruto.core.input.HitTestSnapshot;
import cloud.oruto.core.style.PseudoState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer navigation over the geometry of the latest accepted frame.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FocusManager {
    /// Owning writer.
    private final UiRuntime runtime;
    /// Narrow host permission for an ancestor surviving a guarded teardown.
    private final BiConsumer<Widget, Boolean> restore;
    /// Current widget or subpart.
    private @Nullable FocusTarget focused;
    /// Keyboard modality survives focus restoration.
    private boolean visible;
    /// Optional host hook for native text connections.
    private @Nullable Runnable focusListener;

    /// Replaces the surface listener notified after a focus transition.
    public void setFocusListener(@Nullable Runnable listener) {
        runtime.checkThread();
        focusListener = listener;
    }

    /// Connects a runtime and its internal restoration path.
    public FocusManager(UiRuntime runtime, BiConsumer<Widget, Boolean> restore) {
        this.runtime = Objects.requireNonNull(runtime);
        this.restore = Objects.requireNonNull(restore);
    }

    /// Current logical focus, absent after the focused mount retires.
    public @Nullable FocusTarget currentFocus() {
        runtime.checkThread();
        return focused;
    }

    /// Includes the ancestor itself.
    private static boolean within(Widget widget, Widget ancestor) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w == ancestor) return true;
        }
        return false;
    }

    /// The topmost unblocked trap governs traversal, falling back to an enclosing trap on focus.
    private @Nullable Widget trap(HitTestSnapshot snapshot) {
        return trap(snapshot, null);
    }

    /// Resolves the active trap, optionally ignoring a branch that is currently unmounting.
    private @Nullable Widget trap(HitTestSnapshot snapshot, @Nullable Widget ignoredBranch) {
        var entries = snapshot.entries();
        for (int i = entries.size() - 1; i >= 0; i--) {
            var e = entries.get(i);
            if (ignoredBranch != null && within(e.widget(), ignoredBranch)) continue;
            if (e.partId() == null && e.widget().focusScope().trapFocus()
                    && !(ignoredBranch == null ? snapshot.isBlocked(e.widget(), null)
                            : snapshot.isBlockedIgnoring(e.widget(), null, ignoredBranch))) {
                return e.widget();
            }
        }
        if (focused != null && (ignoredBranch == null || !within(focused.widget(), ignoredBranch))
                && !(ignoredBranch == null ? snapshot.isBlocked(focused.widget(), focused.partId())
                        : snapshot.isBlockedIgnoring(focused.widget(), focused.partId(), ignoredBranch))) {
            for (@Nullable Widget w = focused.widget(); w != null; w = w.parent()) {
                if (w.focusScope().trapFocus()) return w;
            }
        }
        return null;
    }

    /// Tests the part's own focus policy, independently of the host's.
    private boolean enabled(HitTestSnapshot snapshot, Widget widget, @Nullable PartId part) {
        if (part == null) return widget.isFocusable();
        @Nullable SubPart descriptor = snapshot.part(widget, part);
        return descriptor != null && descriptor.focusable();
    }

    /// Applies modality to a single focus target.
    private static void flags(FocusTarget target, boolean active, boolean keyboard) {
        Widget widget = target.widget();
        @Nullable PartId part = target.partId();
        if (part != null && widget instanceof Control<?, ?> control) {
            control.setPartPseudoState(part, PseudoState.FOCUSED, active);
            control.setPartPseudoState(part, PseudoState.FOCUS_VISIBLE, active && keyboard);
        } else {
            widget.setPseudoState(PseudoState.FOCUSED, active);
            widget.setPseudoState(PseudoState.FOCUS_VISIBLE, active && keyboard);
        }
        widget.markDirty(DirtyDomain.SEMANTICS);
    }

    /// Rejects stale targets, disabled ancestors and attempts to escape a focus trap.
    public boolean requestFocus(FocusTarget target, boolean keyboardOrigin) {
        Objects.requireNonNull(target);
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        Widget widget = target.widget();
        if (snapshot == null || snapshot.isBlocked(widget, target.partId())
                || !enabled(snapshot, widget, target.partId())) {
            return false;
        }
        @Nullable Widget scope = trap(snapshot);
        if (scope != null && !within(widget, scope)) return false;
        if (target.equals(focused) && keyboardOrigin == visible) return true;
        @Nullable FocusTarget old = focused;
        if (old != null && !old.equals(target)) {
            flags(old, false, false);
            focused = null;
            visible = false;
            if (old.widget() instanceof TextInputClient field) field.focusLost();
        }
        flags(target, true, keyboardOrigin);
        focused = target;
        visible = keyboardOrigin;
        if (focusListener != null) focusListener.run();
        return true;
    }

    /// Ends any associated composition and removes both focus flags.
    public void clearFocus() {
        runtime.checkThread();
        @Nullable FocusTarget old = focused;
        if (old == null) return;
        flags(old, false, false);
        focused = null;
        visible = false;
        if (old.widget() instanceof TextInputClient field) field.focusLost();
        if (focusListener != null) focusListener.run();
    }

    /// Drops focus when the published tree no longer accepts the existing target.
    public void validateFocus() {
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot != null) validateFocus(snapshot);
    }

    /// Drops focus against a candidate or published hit snapshot.
    public void validateFocus(HitTestSnapshot snapshot) {
        if (focused == null) return;
        var widget = focused.widget();
        @Nullable Widget scope = trap(snapshot);
        if (snapshot.isBlocked(widget, focused.partId()) || !enabled(snapshot, widget, focused.partId())
                || scope != null && !within(widget, scope)) {
            clearFocus();
        }
    }

    /// Retires an entire branch at once so focus cannot briefly land on another dying ancestor.
    public void onUnmount(Widget branch) {
        runtime.checkThread();
        if (focused == null || !within(focused.widget(), branch)) return;
        @Nullable FocusTarget old = focused;
        focused = null;
        if (old.widget() instanceof TextInputClient field) field.focusLost();
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        @Nullable Widget scope = snapshot == null ? null : trap(snapshot, branch);
        for (@Nullable Widget parent = branch.parent(); parent != null; parent = parent.parent()) {
            if (!parent.isFocusable() || !parent.isMounted()) continue;
            if (scope != null && !within(parent, scope)) continue;
            if (snapshot != null && snapshot.entry(parent, null) != null
                    && snapshot.isBlockedIgnoring(parent, null, branch)) continue;
            boolean disabled = false;
            for (@Nullable Widget p = parent; p != null; p = p.parent()) disabled |= p.isDisabled();
            if (disabled) continue;
            restore.accept(parent, visible);
            focused = new FocusTarget(parent);
            if (focusListener != null) focusListener.run();
            return;
        }
        visible = false;
        if (focusListener != null) focusListener.run();
    }

    /// Selects live, visible targets in the active scope.
    private List<FocusTarget> candidates(HitTestSnapshot snapshot, boolean sequential) {
        @Nullable Widget scope = trap(snapshot);
        var result = new ArrayList<FocusTarget>();
        for (var e : snapshot.entries()) {
            Widget w = e.widget();
            if (scope != null && !within(w, scope) || sequential && (w.focusScope().tabIndex() < 0 || !w.isTabStop(e.partId()))) continue;
            if (!e.worldBounds().isEmpty() && enabled(snapshot, w, e.partId()) && !snapshot.isBlocked(w, e.partId())
                    && (e.worldBounds().intersects(e.clipBounds()) || scrollable(w))) {
                result.add(new FocusTarget(w, e.partId()));
            }
        }
        return result;
    }

    /// Positive tab indices precede the default document order.
    private static long rank(FocusTarget target) {
        int index = target.widget().focusScope().tabIndex();
        return index == 0 ? Long.MAX_VALUE : index;
    }

    /// Moves forward in stable tab order.
    public boolean moveFocusNext() {
        return move(1);
    }

    /// Moves backward in stable tab order.
    public boolean moveFocusPrevious() {
        return move(-1);
    }

    /// Wraps within the innermost trap or the entire window.
    private boolean move(int delta) {
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null) return false;
        var targets = candidates(snapshot, true);
        if (targets.isEmpty()) return false;
        targets.sort(Comparator.comparingLong(FocusManager::rank));
        int index = targets.indexOf(focused);
        if (index < 0 && delta < 0) index = 0;
        return moveTo(snapshot, targets.get(Math.floorMod(index + delta, targets.size())));
    }

    /// Chooses a forward candidate, penalizing perpendicular distance to the navigation axis.
    public boolean moveFocusDirection(FocusDirection direction) {
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null || focused == null) return moveFocusNext();
        @Nullable var current = snapshot.entry(focused.widget(), focused.partId());
        if (current == null || snapshot.isBlocked(focused.widget(), focused.partId())) return moveFocusNext();
        var origin = current.worldBounds();
        double best = Double.POSITIVE_INFINITY;
        @Nullable FocusTarget chosen = null;
        for (var candidate : candidates(snapshot, false)) {
            var r = Objects.requireNonNull(snapshot.entry(candidate.widget(), candidate.partId())).worldBounds();
            double dx = r.centerX() - origin.centerX(), dy = r.centerY() - origin.centerY();
            double forward = switch (direction) {
                case LEFT -> -dx;
                case RIGHT -> dx;
                case UP -> -dy;
                case DOWN -> dy;
            };
            if (forward <= 0) continue;
            double side = direction == FocusDirection.UP || direction == FocusDirection.DOWN ? dx : dy;
            double score = forward * forward + 4 * side * side;
            if (score < best) {
                best = score;
                chosen = candidate;
            }
        }
        return chosen != null && moveTo(snapshot, chosen);
    }

    /// Only traversal scrolls. Programmatic restoration preserves explicit offsets.
    private boolean moveTo(HitTestSnapshot snapshot, FocusTarget target) {
        if (!requestFocus(target, true)) return false;
        reveal(snapshot, target);
        return true;
    }

    /// Routes unfocused intents to the active trap before the application root.
    public @Nullable Widget navigationRoot(HitTestSnapshot snapshot) {
        @Nullable var scope = trap(snapshot);
        return scope == null ? runtime.root() : scope;
    }

    /// Offscreen mounted descendants can be revealed by focus traversal.
    private static boolean scrollable(Widget widget) {
        for (@Nullable var p = widget.parent(); p != null; p = p.parent()) {
            if (p instanceof ScrollView || p instanceof VirtualList<?>) return true;
        }
        return false;
    }

    /// Scrolls nested viewports from inside out.
    private static void reveal(HitTestSnapshot snapshot, FocusTarget target) {
        @Nullable var entry = snapshot.entry(target.widget(), target.partId());
        if (entry == null) return;
        var r = entry.worldBounds();
        double x = r.x(), y = r.y();
        for (@Nullable var p = target.widget().parent(); p != null; p = p.parent()) {
            if (!(p instanceof ScrollView || p instanceof VirtualList<?>)) continue;
            @Nullable var viewport = snapshot.entry(p, null);
            if (viewport == null) continue;
            var v = viewport.worldBounds();
            double dx = shift(x, r.width(), v.x(), v.width());
            double dy = shift(y, r.height(), v.y(), v.height());
            if (p instanceof ScrollView scroll) {
                dx = Math.max(-scroll.scrollX(), dx);
                dy = Math.max(-scroll.scrollY(), dy);
                scroll.scrollBy(dx, dy);
                x -= dx;
            } else if (p instanceof VirtualList<?> list) {
                dy = Math.max(-list.scrollOffset(), dy);
                if (dy != 0) list.scrollBy(dy);
            }
            y -= dy;
        }
    }

    /// Minimizes movement with up to four logical pixels of padding.
    private static double shift(double start, double size, double origin, double extent) {
        double margin = Math.clamp((extent - size) / 2, 0, 4);
        double offset = start - origin;
        return offset < margin ? offset - margin : Math.max(0, offset + size + margin - extent);
    }
}
