package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.DirectionalDragGestureRecognizer;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.AnchoredDragConfig;
import org.glavo.oruto.core.scroll.AnchoredDragState;
import org.glavo.oruto.core.scroll.DraggableAnchors;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Design-system-agnostic bottom sheet with custom {@link PresentationDetent} stops,
/// undimmed background pass-through, dismissal veto with rubber-band snap-back,
/// {@link AnchoredDragState}-driven multi-stop gestures, nested scroll handoff,
/// Escape, and LIFO system Back integration.
@NotNullByDefault
public final class SheetWidget extends ContainerWidget {
    /// Non-null anchor key distinguishing dismissal from concrete {@link PresentationDetent} stops.
    private sealed interface SheetStop permits Dismissed, DetentStop {
        /// Closed stop anchored at height {@code 0f}.
        Dismissed DISMISSED = new Dismissed();
    }

    /// Closed anchor key.
    private record Dismissed() implements SheetStop {}

    /// Open anchor key wrapping a {@link PresentationDetent}.
    private record DetentStop(PresentationDetent detent) implements SheetStop {}

    /// Maps a nullable detent to its non-null anchor stop key.
    private static SheetStop toStop(@Nullable PresentationDetent detent) {
        return detent == null ? SheetStop.DISMISSED : new DetentStop(detent);
    }

    /// Unwraps an anchor stop key back to its nullable detent.
    private static @Nullable PresentationDetent fromStop(SheetStop stop) {
        return stop instanceof DetentStop ds ? ds.detent() : null;
    }

    /// Local detent storage for uncontrolled sheets.
    private final Signal<@Nullable PresentationDetent> localDetent = Signal.of(null);
    /// Authoritative active detent source (`null` means dismissed).
    private final ReadableSignal<@Nullable PresentationDetent> activeDetent;
    /// Callback receiving detent change requests (`null` means dismiss).
    private final Consumer<@Nullable PresentationDetent> onDetentChange;
    /// Sheet body content widget.
    private final Widget content;
    /// Scrim backdrop layer allowing pass-through when below {@link #largestUndimmed}.
    private final Scrim scrim;
    /// Rounded surface panel hosting the drag handle and body content.
    private final Panel panel;
    /// Interactive drag handle pill.
    private final Handle handle;
    /// Shared multi-stop drag and spring-settling engine.
    private final AnchoredDragState<SheetStop> dragState;
    /// Configured ordered detent options.
    private @Unmodifiable List<PresentationDetent> detents = List.of(PresentationDetent.MEDIUM, PresentationDetent.LARGE);
    /// Optional threshold detent at or below which the backdrop remains transparent and translucent.
    private @Nullable PresentationDetent largestUndimmed;
    /// Optional dismissal veto callback.
    private BooleanSupplier allowClose = () -> true;
    /// Whether the drag handle is displayed.
    private boolean showDragHandle = true;
    /// Whether tapping/activating the drag handle toggles between detents.
    private boolean dragHandleTogglesDetents = true;
    /// Last measured viewport height.
    private float viewportHeight = 800f;
    /// Last measured intrinsic/natural content height.
    private float contentHeight = 240f;
    /// Optional top corner radius override, or negative to use {@code theme.metrics().radiusLg()}.
    private float surfaceCornerRadius = -1f;
    /// Focus held before the overlay opened.
    private final OverlayFocusRestorer focusRestorer = new OverlayFocusRestorer();
    /// Last observed open state for edge-triggered focus save/restore.
    private boolean wasOpen;
    /// Removal handle for the active LIFO Back handler registration.
    private @Nullable Runnable unregisterBack;

    /// Constructs a sheet using the provided reactive detent binding.
    private SheetWidget(Widget content, ReadableSignal<@Nullable PresentationDetent> activeDetent,
                        Consumer<@Nullable PresentationDetent> onDetentChange) {
        this.content = Objects.requireNonNull(content, "content");
        this.activeDetent = Objects.requireNonNull(activeDetent, "activeDetent");
        this.onDetentChange = Objects.requireNonNull(onDetentChange, "onDetentChange");
        this.dragState = new AnchoredDragState<>(toStop(activeDetent.peek()),
                AnchoredDragConfig.DEFAULT.withVelocityThreshold(400f));
        scrim = new Scrim();
        handle = new Handle();
        panel = new Panel();
        initInteractions();
    }

    /// Creates an uncontrolled sheet initially closed.
    public static SheetWidget of(Widget content) {
        return new SheetWidget(content);
    }

    /// Internal constructor for uncontrolled sheets using {@link #localDetent}.
    private SheetWidget(Widget content) {
        this.content = Objects.requireNonNull(content, "content");
        this.activeDetent = localDetent;
        this.onDetentChange = localDetent::set;
        this.dragState = new AnchoredDragState<>(SheetStop.DISMISSED,
                AnchoredDragConfig.DEFAULT.withVelocityThreshold(400f));
        scrim = new Scrim();
        handle = new Handle();
        panel = new Panel();
        initInteractions();
    }

    /// Wires scrim dismissal, keyboard Escape, anchored drag, and nested scroll handoff.
    private void initInteractions() {
        dragState.confirmValueChange(stop -> stop != SheetStop.DISMISSED || allowClose.getAsBoolean());
        dragState.onTargetCommit(stop -> commitDetent(fromStop(stop)));
        scrim.onPointer(EventPhase.AT_TARGET, cx -> {
            if (!isUndimmed() && currentHeight() > 0.5f && cx.event().action() == PointerAction.DOWN) {
                attemptClose();
                cx.stopPropagation();
            }
        });
        panel.hitTestPolicy(HitTestPolicy.OPAQUE);
        panel.nestedScrollConnection(dragState.nestedScrollConnection(ScrollAxis.VERTICAL, 1f, true));
        panel.children(handle, content);
        scrim.children(panel);
        panel.onKey(EventPhase.BUBBLING, cx -> {
            if (isOpen() && cx.event().action() == KeyAction.DOWN
                    && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                cx.preventDefault();
                cx.stopPropagation();
                attemptClose();
            }
        });
        panel.addGestureRecognizer(DirectionalDragGestureRecognizer.vertical()
                .onStart(_ -> dragState.dragStart())
                .onUpdate(update -> dragState.dispatchRawDelta(-update.deltaY()))
                .onEnd(end -> {
                    if (end.cancelled()) dragState.cancelDrag();
                    else dragState.settle(-end.velocityY());
                })
                .build());
        children(scrim);
        semanticName("Sheet");
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Creates a controlled sheet whose open/detent state is owned externally.
    public static SheetWidget controlled(Widget content,
                                         ReadableSignal<@Nullable PresentationDetent> activeDetent,
                                         Consumer<@Nullable PresentationDetent> onDetentChange) {
        return new SheetWidget(content, activeDetent, onDetentChange);
    }

    /// Configures the allowed resting detents (must be non-empty).
    public SheetWidget detents(List<PresentationDetent> values) {
        checkMutation();
        Objects.requireNonNull(values, "detents");
        if (values.isEmpty()) throw new IllegalArgumentException("Sheet requires at least one detent");
        detents = List.copyOf(values);
        rebuildAnchors();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Configures the allowed resting detents (must be non-empty).
    public SheetWidget detents(PresentationDetent... values) {
        return detents(List.of(values));
    }

    /// Sets the largest detent at or below which the backdrop remains transparent and pass-through.
    public SheetWidget largestUndimmedDetent(@Nullable PresentationDetent threshold) {
        checkMutation();
        largestUndimmed = threshold;
        updateBarrierPolicy();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Installs a veto callback consulted before dismissing the sheet.
    public SheetWidget onCloseRequest(BooleanSupplier allow) {
        checkMutation();
        allowClose = Objects.requireNonNull(allow, "allow");
        return this;
    }

    /// Shows or hides the drag handle pill.
    public SheetWidget showDragHandle(boolean enabled) {
        checkMutation();
        showDragHandle = enabled;
        handle.focusable(enabled);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Controls whether tapping or activating the drag handle cycles between configured detents.
    public SheetWidget dragHandleTogglesDetents(boolean enabled) {
        checkMutation();
        dragHandleTogglesDetents = enabled;
        return this;
    }

    /// Sets the spring physics used for detent transitions.
    public SheetWidget spring(SpringSpec spec) {
        checkMutation();
        dragState.config(dragState.config().withSpring(Objects.requireNonNull(spec, "spec")));
        return this;
    }

    /// Overrides the panel's top corner radius, or passes a negative value to use the theme default.
    public SheetWidget surfaceCornerRadius(float radius) {
        checkMutation();
        surfaceCornerRadius = radius;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the reactive active detent signal (`null` when dismissed).
    public ReadableSignal<@Nullable PresentationDetent> activeDetentSignal() {
        return activeDetent;
    }

    /// Reports whether the sheet is currently open.
    public boolean isOpen() {
        return activeDetent.peek() != null;
    }

    /// Opens the sheet at its first (lowest) configured detent.
    public void open() {
        open(sortedDetents().getFirst());
    }

    /// Opens or snaps the sheet to the requested detent.
    public void open(PresentationDetent detent) {
        Objects.requireNonNull(detent, "detent");
        requestDetent(detent);
    }

    /// Attempts to dismiss the sheet, returning {@code false} if vetoed or already closed.
    public boolean close() {
        return attemptClose();
    }

    /// Attempts dismissal through {@link #allowClose}.
    private boolean attemptClose() {
        if (!isOpen() || !allowClose.getAsBoolean()) {
            if (isOpen()) dragState.animateTo(toStop(activeDetent.peek()));
            return false;
        }
        requestDetent(null);
        return true;
    }

    /// Current animated logical height of the sheet panel.
    public float currentHeight() {
        float offset = dragState.peekOffset();
        return Math.max(0f, Float.isFinite(offset) ? offset : resolveHeight(activeDetent.peek()));
    }

    /// Recomputes {@link DraggableAnchors} from the current viewport and content heights.
    private void rebuildAnchors() {
        var builder = DraggableAnchors.<SheetStop>builder()
                .at(SheetStop.DISMISSED, 0f);
        for (var detent : sortedDetents()) {
            builder.at(new DetentStop(detent), detent.resolveHeight(viewportHeight, contentHeight));
        }
        dragState.updateAnchors(builder.build());
    }

    /// Sorts configured detents by their resolved logical height ascending.
    private @Unmodifiable List<PresentationDetent> sortedDetents() {
        var sorted = new ArrayList<>(detents);
        sorted.sort(Comparator.comparingDouble(d -> d.resolveHeight(viewportHeight, contentHeight)));
        return List.copyOf(sorted);
    }

    /// Resolves a detent (or `null` -> `0f`) to logical height.
    private float resolveHeight(@Nullable PresentationDetent target) {
        return target == null ? 0f : target.resolveHeight(viewportHeight, contentHeight);
    }

    /// Reports whether the current active detent or height qualifies as undimmed pass-through.
    public boolean isUndimmed() {
        if (largestUndimmed == null) return false;
        float threshold = largestUndimmed.resolveHeight(viewportHeight, contentHeight);
        @Nullable var active = activeDetent.peek();
        if (active != null && active.resolveHeight(viewportHeight, contentHeight) <= threshold + 0.5f) {
            return true;
        }
        return currentHeight() <= threshold + 0.5f && active == null;
    }

    /// Synchronizes scrim pass-through and focus-trap policy with the active detent.
    private void updateBarrierPolicy() {
        boolean open = isOpen();
        boolean undimmed = isUndimmed();
        scrim.hitTestPolicy(!open || undimmed ? HitTestPolicy.PASSTHROUGH : HitTestPolicy.MODAL_BARRIER);
        panel.focusScope(open && !undimmed ? FocusScopeConfig.trap() : FocusScopeConfig.DEFAULT);
    }

    /// Updates external detent state and overlay chrome without restarting an active drag-state spring.
    private void commitDetent(@Nullable PresentationDetent target) {
        if (isMounted() && target != null && !wasOpen) {
            float targetH = resolveHeight(target);
            boolean targetUndimmed = largestUndimmed != null
                    && targetH <= largestUndimmed.resolveHeight(viewportHeight, contentHeight) + 0.5f;
            if (!targetUndimmed) focusRestorer.capture(this);
        }
        onDetentChange.accept(target);
        updateBarrierPolicy();
        syncBackRegistration();
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Emits a detent transition request and animates {@link #dragState} toward the target stop.
    private void requestDetent(@Nullable PresentationDetent target) {
        rebuildAnchors();
        commitDetent(target);
        dragState.animateTo(toStop(target));
    }

    /// Registers or releases the LIFO window Back handler matching open state.
    private void syncBackRegistration() {
        boolean open = isMounted() && isOpen();
        if (open && unregisterBack == null) {
            @Nullable var session = environment().get(WindowHostSession.CURRENT);
            if (session != null) {
                unregisterBack = session.pushBackHandler(this::attemptClose);
            }
        } else if (!open && unregisterBack != null) {
            unregisterBack.run();
            unregisterBack = null;
        }
    }

    /// Attaches {@link #dragState} and subscribes to external detent changes.
    @Override
    protected void onMount() {
        super.onMount();
        // Invalidate scrim directly so its tight full-viewport relayout boundary re-measures panel height.
        dragState.attach(this, scrim, DirtyDomain.LAYOUT);
        rebuildAnchors();
        dragState.snapTo(toStop(activeDetent.peek()));
        updateBarrierPolicy();
        syncBackRegistration();
        // Ensure layout runs in the same commit that activeDetent changes so activeChildren()
        // never exposes unlaid-out scrim/panel nodes during SceneProjector traversal.
        watchLayout(activeDetent::get);
        mountScope().effect(() -> {
            @Nullable var next = activeDetent.get();
            var nextStop = toStop(next);
            boolean open = next != null;
            boolean shouldAnimate = !dragState.peekDragging() && !nextStop.equals(dragState.peekTargetValue());
            var guard = mountGuard();
            Runnable apply = () -> {
                if (!guard.isAlive()) return;
                updateBarrierPolicy();
                syncBackRegistration();
                markDirty(DirtyDomain.SEMANTICS);
                if (shouldAnimate) {
                    rebuildAnchors();
                    dragState.animateTo(nextStop);
                }
                syncFocusTransition(open, guard, shouldAnimate);
            };
            if (runtime().currentPhase() == CommitPhase.IDLE) apply.run();
            else runtime().scheduleAfterCommit(apply);
        });
    }

    /// Saves and restores focus across modal open/close transitions.
    private void syncFocusTransition(boolean open, MountGuard sheetGuard, boolean layoutPending) {
        var focus = focusManager();
        if (open && !wasOpen) {
            wasOpen = true;
            if (!isUndimmed()) {
                if (focusRestorer.snapshot() == null) focusRestorer.capture(this);
                Runnable moveFocus = () -> {
                    if (sheetGuard.isAlive() && isOpen() && !isUndimmed()) {
                        focus.focusInitial(panel, focus.initialOverlayFocusOrigin());
                    }
                };
                if (layoutPending) runtime().scheduleAfterCommit(moveFocus);
                else moveFocus.run();
            }
        } else if (!open && wasOpen) {
            wasOpen = false;
            focusRestorer.restore(this, false);
        }
    }

    /// Releases any registered Back handler, restores saved focus, and detaches drag state on unmount.
    @Override
    protected void onUnmount() {
        if (unregisterBack != null) {
            unregisterBack.run();
            unregisterBack = null;
        }
        if (wasOpen) focusRestorer.restoreAfterCommit(this, () -> !isMounted());
        else focusRestorer.clear();
        wasOpen = false;
        dragState.detach();
        super.onUnmount();
    }

    /// Reports whether the detent spring is currently animating.
    public boolean isActive() {
        return dragState.peekSettling();
    }

    /// Reports overlay membership while open or animating closed.
    @Override
    public boolean isOverlay() {
        return currentHeight() > 0.5f || isOpen();
    }

    /// Lets the sheet's LIFO Back handler run directly before Escape synthesis.
    @Override
    public boolean isEscapeOnBackEnabled() {
        return !isUndimmed();
    }

    /// Exposes `DIALOG` role when modal and `REGION` when undimmed.
    @Override
    public SemanticRole semanticRole() {
        return isUndimmed() ? SemanticRole.REGION : SemanticRole.DIALOG;
    }

    /// Sets the `MODAL` semantic flag when dimmed.
    @Override
    public int semanticFlags(@Nullable PartId part) {
        return !isUndimmed() && currentHeight() > 0.5f ? SemanticFlag.MODAL.mask() : 0;
    }

    /// Excludes scrim and panel when fully closed.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        if (currentHeight() <= 0.5f && !isOpen()) return List.of();
        return List.of(scrim);
    }

    /// Measures scrim and bottom-anchored panel against viewport dimensions.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
        float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 800f;
        viewportHeight = Math.max(1f, h);

        if (currentHeight() <= 0.5f && !isOpen()) {
            return LayoutMetrics.of(w, h);
        }

        float sheetW = w > 720f ? Math.min(640f, w) : w;
        scrim.panelWidth = sheetW;
        cx.layout(scrim, new BoxConstraints(w, w, h, h), false);
        cx.place(scrim, 0f, 0f);
        return LayoutMetrics.of(w, h);
    }

    /// Scrim overlay hosting {@link Panel} so modal barriers never occlude their own sheet content.
    @NotNullByDefault
    private final class Scrim extends ContainerWidget implements OverlayPainter {
        /// Effective opacity (`0` when undimmed).
        float alpha;
        /// Resolved panel width for this layout pass.
        float panelWidth;

        /// Fills assigned constraints, updates detent anchors, and anchors the panel at bottom center.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 0f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 0f;
            contentHeight = cx.intrinsic(panel, IntrinsicKind.MAX_BLOCK, panelWidth);
            rebuildAnchors();
            float sheetH = Math.max(0f, Math.min(h, currentHeight()));
            boolean undimmed = isUndimmed();
            alpha = undimmed ? 0f : Math.clamp(sheetH / Math.max(1f, h * 0.5f), 0f, 1f) * 0.36f;
            cx.layout(panel, new BoxConstraints(panelWidth, panelWidth, sheetH, sheetH), false);
            cx.place(panel, (w - panelWidth) / 2f, h - sheetH);
            return LayoutMetrics.of(w, h);
        }

        /// Paints the theme overlay scrim.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty() || alpha <= 0.001f) return;
            var base = Theme.from(environment()).palette().overlayScrim();
            canvas.fillRect(bounds, Brush.solid(Color.of(base.space(), base.c0(), base.c1(), base.c2(), alpha)));
        }
    }

    /// Interactive drag handle toggling between configured detents when enabled.
    @NotNullByDefault
    private final class Handle extends ContainerWidget implements OverlayPainter {
        /// Configures button role and tap/key toggle.
        Handle() {
            focusable(true);
            semanticName("Sheet drag handle");
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (showDragHandle && dragHandleTogglesDetents && cx.event().action() == PointerAction.UP
                        && !dragState.peekDragging()) {
                    toggleDetent();
                    cx.stopPropagation();
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                if (showDragHandle && dragHandleTogglesDetents && cx.event().action() == KeyAction.DOWN
                        && (cx.event().physicalKey() == PhysicalKey.ENTER || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                    cx.preventDefault();
                    toggleDetent();
                }
            });
        }

        /// Cycles to the next detent (wrapping back to the first).
        private void toggleDetent() {
            var sorted = sortedDetents();
            if (sorted.size() <= 1) return;
            @Nullable var active = activeDetent.peek();
            int idx = active == null ? -1 : sorted.indexOf(active);
            requestDetent(sorted.get((idx + 1) % sorted.size()));
        }

        /// Exposes `BUTTON` semantic role.
        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.BUTTON;
        }

        /// Fixed handle touch target.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            return LayoutMetrics.of(showDragHandle ? Math.min(48f, limits.maxWidth()) : 0f,
                    showDragHandle ? Math.min(36f, limits.maxHeight()) : 0f);
        }

        /// Paints a centered pill indicator.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (!showDragHandle || bounds.isEmpty()) return;
            var pill = RoundedRect.of(new Rect(bounds.centerX() - 16f, bounds.centerY() - 2f, 32f, 4f),
                    CornerRadii.all(2f));
            canvas.fillRoundedRect(pill, Brush.solid(Theme.from(environment()).palette().borderStrong()));
        }
    }

    /// Rounded theme-styled sheet surface panel.
    @NotNullByDefault
    private final class Panel extends ContainerWidget implements OverlayPainter {
        /// Places handle and content within safe-area bounds.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = limits.maxWidth();
            float h = limits.maxHeight();
            float handleH = showDragHandle ? 36f : 0f;
            float bottomInset = Math.max(0f, environment().get(Environment.SAFE_INSETS).height());
            if (showDragHandle) {
                cx.layout(handle, new BoxConstraints(0f, w, handleH, handleH), false);
                cx.place(handle, (w - 48f) / 2f, 0f);
            } else {
                cx.layout(handle, BoxConstraints.tightFor(0f, 0f), false);
                cx.place(handle, 0f, 0f);
            }
            float availBody = Math.max(0f, h - handleH - bottomInset);
            cx.layout(content, new BoxConstraints(0f, w, 0f, availBody), false);
            cx.place(content, 0f, handleH);
            return LayoutMetrics.of(w, h);
        }

        /// Computes natural sheet panel height including the drag handle and safe-area inset.
        @Override
        public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
            float handleH = showDragHandle ? 36f : 0f;
            float bottomInset = Math.max(0f, environment().get(Environment.SAFE_INSETS).height());
            if (kind == IntrinsicKind.MIN_BLOCK || kind == IntrinsicKind.MAX_BLOCK) {
                return cx.intrinsic(content) + handleH + bottomInset;
            }
            return cx.intrinsic(content);
        }

        /// Paints rounded top corners and border from the active theme.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var theme = Theme.from(environment());
            float r = surfaceCornerRadius >= 0f ? surfaceCornerRadius : theme.metrics().radiusLg();
            var shape = RoundedRect.of(bounds, new CornerRadii(r, r, 0f, 0f));
            canvas.drawShadow(shape, theme.metrics().elevationLg());
            canvas.fillRoundedRect(shape, Brush.solid(theme.palette().surfaceElevated()));
            canvas.strokeRoundedRect(shape, 1f, Brush.solid(theme.palette().borderSubtle()));
        }
    }
}
