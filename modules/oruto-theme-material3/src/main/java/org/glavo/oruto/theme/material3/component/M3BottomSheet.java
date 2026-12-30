package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.input.DirectionalDragGestureRecognizer;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Gesture-driven Material Design 3 bottom sheet supporting `MODAL`/`STANDARD` modes, `HIDDEN`/`PARTIAL`/`EXPANDED`
/// detents, spring snapping with zero idle wakeups, Escape, and Android Back dismissal.
@NotNullByDefault
public final class M3BottomSheet extends ContainerWidget implements FrameTicker {
    /// Presentation mode.
    @NotNullByDefault
    public enum Mode {
        /// Overlay sheet with scrim barrier, focus trap, tap-outside, Escape, and Back dismissal.
        MODAL,
        /// In-flow sheet docked at the bottom edge.
        STANDARD
    }

    /// Supported vertical detent stops.
    @NotNullByDefault
    public enum Detent {
        /// Dismissed off-screen at the bottom edge.
        HIDDEN(0f),
        /// Half-height resting peek state.
        PARTIAL(0.5f),
        /// Fully expanded height state.
        EXPANDED(0.92f);

        /// Fraction of parent viewport height occupied by the sheet.
        final float fraction;

        /// Stores the height ratio for this detent.
        Detent(float fraction) { this.fraction = fraction; }
    }

    /// Sheet presentation mode.
    private final Mode mode;
    /// Controlled detent state.
    private final ReadableSignal<Detent> detent;
    /// Detent change listener.
    private final Consumer<Detent> onDetentChange;
    /// Scrim layer shown only in `MODAL` mode when visible.
    private final ScrimLayer scrim;
    /// Keeps modal content mounted through the closing transition.
    private final Signal<Boolean> presenting = Signal.of(false);
    /// Modal stage switch or the permanent in-flow panel.
    private final Widget hostSlot;
    /// Mounted modal layout boundary.
    private final ModalStage stage = new ModalStage();
    /// Rounded sheet surface panel containing the interactive handle and user content.
    private final SheetPanel panel;
    /// Interactive `48x48dp` drag handle button toggling between partial and expanded detents.
    private final DragHandle dragHandle;
    /// Whether the drag handle is displayed and focusable.
    private boolean showDragHandle = true;
    /// Analytical spring animating vertical open fraction (`0..1`).
    private @Nullable SpringState spring;
    /// Current animated sheet visibility fraction (`0` hidden, `1` fully expanded).
    private float currentFraction;
    /// Last viewport width seen during layout.
    private float viewportWidth = 640f;
    /// Last viewport height seen during layout.
    private float viewportHeight = 800f;
    /// Whether the user is actively dragging the sheet.
    private boolean dragging;
    /// Whether the spring ticker needs another frame.
    private boolean animating;
    /// Last frame timestamp in nanoseconds.
    private long lastTimeNanos = Long.MIN_VALUE;

    /// Constructs a bottom sheet with controlled [detent] state.
    public M3BottomSheet(Mode mode, Widget content, ReadableSignal<Detent> detent,
                         Consumer<Detent> onDetentChange) {
        this.mode = Objects.requireNonNull(mode);
        this.detent = Objects.requireNonNull(detent);
        this.onDetentChange = Objects.requireNonNull(onDetentChange);
        this.currentFraction = fractionFor(detent.peek());

        scrim = new ScrimLayer();
        scrim.hitTestPolicy(HitTestPolicy.OPAQUE);
        scrim.onPointer(EventPhase.AT_TARGET, cx -> {
            if (mode == Mode.MODAL && currentFraction > 0f && cx.event().action() == PointerAction.DOWN) {
                requestDetent(Detent.HIDDEN);
                cx.stopPropagation();
            }
        });

        dragHandle = new DragHandle();
        panel = new SheetPanel(dragHandle, Objects.requireNonNull(content));
        panel.hitTestPolicy(HitTestPolicy.OPAQUE);
        if (mode == Mode.MODAL) {
            panel.focusScope(FocusScopeConfig.trap());
        }
        panel.onKey(EventPhase.BUBBLING, cx -> {
            if (mode == Mode.MODAL && detent.peek() != Detent.HIDDEN
                    && cx.event().action() == KeyAction.DOWN
                    && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                cx.preventDefault();
                requestDetent(Detent.HIDDEN);
            }
        });
        panel.addGestureRecognizer(DirectionalDragGestureRecognizer.vertical()
                .onStart(ignored -> {
                    dragging = true;
                    animating = false;
                })
                .onUpdate(update -> {
                    float deltaFraction = -update.deltaY() / Math.max(120f, viewportHeight);
                    float maxFraction = expandedFraction();
                    float raw = currentFraction + deltaFraction;
                    // Rubber-band resistance when dragged upward above EXPANDED.
                    currentFraction = Math.max(0f, org.glavo.oruto.widgets.PresentationDetent.applyRubberBand(
                            raw, 0f, maxFraction, false, true));
                    invalidatePosition();
                    markDirty(DirtyDomain.PAINT);
                })
                .onEnd(end -> {
                    dragging = false;
                    Detent next = resolveDetent(currentFraction, end.velocityY());
                    requestDetent(next);
                })
                .build());

        if (mode == Mode.MODAL) {
            var visible = Signal.computed(() -> detent.get() != Detent.HIDDEN || presenting.get());
            stage.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            stage.children(scrim, panel);
            hostSlot = SwitchWidget.of(visible, show -> show ? stage : new ContainerWidget());
        } else {
            hostSlot = panel;
        }
        children(hostSlot);
        semanticName("Bottom sheet");
    }

    /// Creates a modal bottom sheet controlled by [detent].
    public static M3BottomSheet modal(Widget content, ReadableSignal<Detent> detent,
                                      Consumer<Detent> onDetentChange) {
        return new M3BottomSheet(Mode.MODAL, content, detent, onDetentChange);
    }

    /// Creates a standard in-flow bottom sheet controlled by [detent].
    public static M3BottomSheet standard(Widget content, ReadableSignal<Detent> detent,
                                         Consumer<Detent> onDetentChange) {
        return new M3BottomSheet(Mode.STANDARD, content, detent, onDetentChange);
    }

    /// Shows or hides the interactive `48x48dp` drag handle header (enabled by default).
    public M3BottomSheet showDragHandle(boolean show) {
        showDragHandle = show;
        dragHandle.focusable(show);
        panel.frame.markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Computes the viewport-aware `EXPANDED` fraction leaving `56dp` (`> 640dp` wide) or `72dp` at the top.
    private float expandedFraction() {
        float topMargin = viewportWidth > 640f ? 56f : 72f;
        return Math.clamp((viewportHeight - topMargin) / Math.max(120f, viewportHeight), Detent.PARTIAL.fraction, 1f);
    }

    /// Maps [target] to its current fractional viewport height.
    private float fractionFor(Detent target) {
        return switch (target) {
            case HIDDEN -> 0f;
            case PARTIAL -> Detent.PARTIAL.fraction;
            case EXPANDED -> expandedFraction();
        };
    }

    /// Toggles between `PARTIAL` and `EXPANDED` detents when the drag handle is activated.
    private void toggleHandleDetent() {
        requestDetent(detent.peek() == Detent.EXPANDED ? Detent.PARTIAL : Detent.EXPANDED);
    }

    /// Programmatically snaps the sheet toward [target] and notifies the owner callback.
    public void requestDetent(Detent target) {
        onDetentChange.accept(target);
        startSpring(fractionFor(target));
    }

    /// Dismisses the sheet on system Back navigation when open in `MODAL` mode.
    public boolean handleBack() {
        if (mode == Mode.MODAL && detent.peek() != Detent.HIDDEN) {
            requestDetent(Detent.HIDDEN);
            return true;
        }
        return false;
    }

    /// Current animated fractional height (`0.0` hidden .. `0.92` expanded).
    public float currentFraction() { return currentFraction; }

    /// Chooses the target detent from release position and vertical velocity (`px/s`, positive downward).
    private static Detent resolveDetent(float fraction, float velocityY) {
        if (velocityY > 400f) {
            return fraction > 0.65f ? Detent.PARTIAL : Detent.HIDDEN;
        }
        if (velocityY < -400f) {
            return fraction < 0.25f ? Detent.PARTIAL : Detent.EXPANDED;
        }
        if (fraction < 0.25f) return Detent.HIDDEN;
        if (fraction < 0.71f) return Detent.PARTIAL;
        return Detent.EXPANDED;
    }

    /// Updates the moving layout within a fixed-size modal stage.
    private void invalidatePosition() {
        if (stage.isMounted()) stage.markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.LAYOUT);
    }

    /// Starts or snaps the spring toward `targetFraction`.
    private void startSpring(float targetFraction) {
        if (!isMounted() || Material3Tokens.from(environment()).motion() == Material3MotionScheme.REDUCED) {
            currentFraction = targetFraction;
            animating = false;
            spring = null;
            lastTimeNanos = Long.MIN_VALUE;
            if (isMounted()) {
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) {
                        presenting.set(currentFraction > 0f);
                        invalidatePosition();
                    }
                });
            }
            return;
        }
        var spec = Material3Tokens.from(environment()).motion().defaultSpatial();
        spring = new SpringState(spec, currentFraction, 0f, targetFraction);
        animating = true;
        lastTimeNanos = Long.MIN_VALUE;
        runtime().notifyTickerActive();
    }

    /// Registers reactive detent tracking and the zero-idle spring ticker.
    @Override
    protected void onMount() {
        super.onMount();
        currentFraction = fractionFor(detent.peek());
        animating = dragging = false;
        spring = null;
        runtime().addTicker(mountScope(), this);
        mountScope().effect(() -> {
            float target = fractionFor(detent.get());
            if (!dragging && (spring != null ? Math.abs(spring.target() - target) > 0.001f
                    : Math.abs(currentFraction - target) > 0.001f)) {
                startSpring(target);
            }
        });
    }

    /// Stops ticking once spring settles.
    @Override
    public boolean isActive() { return animating && spring != null && isMounted(); }

    /// Advances the detent spring and defers layout invalidation safely past `REACTIVE_PROPAGATION`.
    @Override
    public void tick(long frameTimeNanos) {
        @Nullable var activeSpring = spring;
        if (!animating || activeSpring == null || !isMounted()) {
            animating = false;
            return;
        }
        long dtNanos = lastTimeNanos == Long.MIN_VALUE ? 16_666_667L : Math.max(0L, frameTimeNanos - lastTimeNanos);
        lastTimeNanos = frameTimeNanos;
        float seconds = Math.min(0.05f, dtNanos / 1_000_000_000f);
        currentFraction = Math.max(0f, activeSpring.advance(seconds));
        if (activeSpring.isAtRest() || Material3Tokens.from(environment()).motion() == Material3MotionScheme.REDUCED) {
            currentFraction = activeSpring.target();
            animating = false;
            spring = null;
            lastTimeNanos = Long.MIN_VALUE;
        }
        var guard = mountGuard();
        runtime().scheduleAfterCommit(() -> {
            if (guard.isAlive()) {
                if (mode == Mode.MODAL) presenting.set(currentFraction > 0f);
                invalidatePosition();
                markDirty(DirtyDomain.PAINT);
            }
        });
    }

    /// Exposes `DIALOG` role in `MODAL` mode and `REGION` in `STANDARD` mode.
    @Override
    public SemanticRole semanticRole() {
        return mode == Mode.MODAL ? SemanticRole.DIALOG : SemanticRole.REGION;
    }

    /// Marks modal bottom sheets as modal while visible.
    @Override
    public int semanticFlags(@Nullable PartId part) {
        return mode == Mode.MODAL && currentFraction > 0.01f ? SemanticFlag.MODAL.mask() : 0;
    }

    /// Reports overlay behavior for modal sheets when visible.
    @Override
    public boolean isOverlay() { return mode == Mode.MODAL && currentFraction > 0.01f; }

    /// Measures and places scrim and `<= 640dp`-wide sheet panel anchored to the bottom edge.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
        float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 600f;
        if (mode == Mode.MODAL) {
            cx.layout(hostSlot, new BoxConstraints(w, w, h, h), false);
            cx.place(hostSlot, 0, 0);
        } else {
            layoutSheet(cx, w, h);
        }
        var size = limits.constrain(new Size(w, h));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// The barrier must be an ancestor so the panel paints and receives input above the scrim.
    @NotNullByDefault
    private final class ModalStage extends ContainerWidget {
        /// Tracks detent changes even when the viewport dimensions stay fixed.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            layoutSheet(cx, limits.maxWidth(), limits.maxHeight());
            return LayoutMetrics.of(limits.maxWidth(), limits.maxHeight());
        }
    }

    /// Positions sheet content within the current viewport using MD3 width and top-margin rules.
    private void layoutSheet(LayoutContext cx, float w, float h) {
        viewportWidth = Math.max(1f, w);
        viewportHeight = Math.max(120f, h);
        if (detent.peek() == Detent.EXPANDED && !dragging && !animating) {
            currentFraction = expandedFraction();
        }
        float bottomInset = Math.max(0f, environment().get(Environment.SAFE_INSETS).height());
        float sheetW = w > 640f ? Math.min(640f, Math.max(0f, w - 112f)) : w;
        float sheetH = Math.max(0f, Math.min(h, viewportHeight * currentFraction));

        if (mode == Mode.MODAL) {
            boolean visible = currentFraction > 0.005f;
            scrim.alpha = 0.32f * Math.clamp(currentFraction / Detent.PARTIAL.fraction, 0f, 1f);
            cx.layout(scrim, visible ? new BoxConstraints(w, w, h, h) : new BoxConstraints(0f, 0f, 0f, 0f), false);
            cx.place(scrim, 0f, 0f);
        }

        if (sheetH > 0.5f) {
            panel.bottomInset = bottomInset;
            cx.layout(panel, new BoxConstraints(sheetW, sheetW, sheetH, sheetH), false);
            cx.place(panel, (w - sheetW) / 2f, h - sheetH);
        } else {
            cx.layout(panel, new BoxConstraints(0f, 0f, 0f, 0f), false);
            cx.place(panel, (w - sheetW) / 2f, h);
        }
    }

    /// Scrim backdrop layer painted above its empty bounds without style mutations during measure.
    @NotNullByDefault
    private static final class ScrimLayer extends ContainerWidget implements OverlayPainter {
        /// Current scrim opacity (`0.0..0.32`).
        float alpha;

        /// Fills its assigned bounds directly from the requested constraints.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            return LayoutMetrics.of(
                    Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 0f,
                    Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 0f);
        }

        /// Paints the modal scrim overlay when visible.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty() || alpha <= 0.001f) return;
            var scrimColor = Material3Tokens.from(environment()).colors().scrim();
            canvas.fillRect(bounds, Brush.solid(M3StateLayer.overlayColor(scrimColor, alpha)));
        }
    }

    /// Interactive `48x48dp` drag handle button rendering a centered `32x4dp` pill and toggling detents on tap.
    @NotNullByDefault
    private final class DragHandle extends Component implements OverlayPainter {
        /// Whether a pointer press began on the handle.
        private boolean pointerDown;
        /// Local pointer-down X coordinate for distinguishing taps from drags.
        private float downX;
        /// Local pointer-down Y coordinate for distinguishing taps from drags.
        private float downY;

        /// Configures focusability, semantics, and tap/keyboard toggling without blocking vertical drags.
        DragHandle() {
            semanticName("Drag handle");
            focusable(true);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (!showDragHandle) return;
                var event = cx.event();
                switch (event.action()) {
                    case DOWN -> {
                        if (event.button() <= 1) {
                            pointerDown = true;
                            downX = cx.localX();
                            downY = cx.localY();
                        }
                    }
                    case UP -> {
                        if (pointerDown) {
                            pointerDown = false;
                            if (!dragging && Math.hypot(cx.localX() - downX, cx.localY() - downY) < 8f) {
                                toggleHandleDetent();
                                cx.stopPropagation();
                            }
                        }
                    }
                    case CANCEL -> pointerDown = false;
                    default -> {}
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                if (!showDragHandle) return;
                var event = cx.event();
                if (event.action() == KeyAction.DOWN
                        && (event.physicalKey() == PhysicalKey.ENTER || event.physicalKey() == PhysicalKey.SPACE)) {
                    cx.preventDefault();
                    toggleHandleDetent();
                }
            });
        }

        /// Exposes `BUTTON` semantic role for assistive technologies.
        @Override
        public SemanticRole semanticRole() { return SemanticRole.BUTTON; }

        /// Supplies the fixed `48x48dp` touch target box.
        @Override
        protected Widget build(BuildContext cx) {
            return BoxWidget.create().size(48f, 48f);
        }

        /// Paints the centered `32x4dp` pill (`22dp` vertical padding) and outer focus ring.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty() || !showDragHandle) return;
            var colors = Material3Tokens.from(environment()).colors();
            var handleRect = new Rect(bounds.centerX() - 16f, bounds.y() + 22f, 32f, 4f);
            canvas.fillRoundedRect(RoundedRect.of(handleRect, CornerRadii.all(2f)),
                    Brush.solid(M3StateLayer.overlayColor(colors.onSurfaceVariant(), 0.40f)));
            M3Typography.outerFocusRing(this, canvas, bounds.outset(5f, 5f), bounds, CornerRadii.all(24f));
        }
    }

    /// Rounded `28dp` top-cornered MD3 sheet surface with Level 1 elevation and optional drag handle.
    @NotNullByDefault
    private final class SheetPanel extends Component implements UnderlayPainter {
        /// Retained content frame shared by successive openings.
        final SheetContentFrame frame = new SheetContentFrame();
        /// Interactive drag handle button.
        private final DragHandle handle;
        /// Sheet body content.
        private final Widget content;
        /// Bottom safe-area inset applied beneath content.
        float bottomInset;

        /// Wraps [content] below [handle].
        SheetPanel(DragHandle handle, Widget content) {
            this.handle = handle;
            this.content = content;
            frame.children(handle, content);
            style(s -> s
                    .bind(StyleKey.CORNER_RADII, () -> {
                        float r = Material3Tokens.from(environment()).shapes().extraLarge();
                        return new CornerRadii(r, r, 0f, 0f);
                    })
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(
                            Material3Tokens.from(environment()).colors().surfaceContainerLow())));
        }

        /// Paints the MD3 Level 1 shadow outside the panel, below its surface and children.
        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            Material3Elevation.drawElevation(canvas, RoundedRect.of(bounds, presented(StyleKey.CORNER_RADII)),
                    Material3Tokens.from(environment()).colors(), Material3Elevation.LEVEL_1, 1f);
        }

        /// Opts into sheet surface decoration painted by `SceneProjector`.
        @Override
        public boolean paintsDecoration() { return true; }

        /// Builds the padded layout placing content beneath the optional drag handle header.
        @Override
        protected Widget build(BuildContext cx) {
            return frame;
        }

        /// Places the optional drag handle and sheet body within the safe-area frame.
        @NotNullByDefault
        private final class SheetContentFrame extends ContainerWidget {
            /// Lays out the drag handle (`48dp` or collapsed) and sheet body.
            @Override
            public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                float handleSpace = showDragHandle ? 48f : 16f;
                var bodyLimits = limits.deflate(32f, handleSpace + bottomInset);
                var m = cx.layout(content, bodyLimits, false);
                var size = limits.constrain(new Size(
                        Math.max(m.width() + 32f, limits.minWidth()),
                        Math.max(m.height() + handleSpace + bottomInset, limits.minHeight())));
                if (showDragHandle) {
                    cx.layout(handle, new BoxConstraints(48f, 48f, 48f, 48f), false);
                    cx.place(handle, (size.width() - 48f) / 2f, 0f);
                } else {
                    cx.layout(handle, new BoxConstraints(0f, 0f, 0f, 0f), false);
                    cx.place(handle, 0f, 0f);
                }
                cx.place(content, 16f, handleSpace);
                return LayoutMetrics.of(size.width(), size.height());
            }
        }
    }
}
