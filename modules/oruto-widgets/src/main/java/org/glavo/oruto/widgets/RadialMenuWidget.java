package org.glavo.oruto.widgets;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.GamepadAxisEvent;
import org.glavo.oruto.core.input.HitShape;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Overlay annular pie menu supporting 2..8 sectors, Blender-style hold-flick-release selection
/// with infinite ray tracking, submenu drill-down, viewport clamping, keyboard/gamepad routing,
/// and zero-idle spring entrance transitions.
@NotNullByDefault
public final class RadialMenuWidget extends Component {
    /// Default center cancel dead-zone radius in logical pixels.
    public static final float DEFAULT_INNER_RADIUS = 28f;
    /// Default outer sector radius in logical pixels.
    public static final float DEFAULT_OUTER_RADIUS = 108f;
    /// Default center angle for index 0 in degrees (12 o'clock / North).
    public static final float DEFAULT_START_ANGLE_DEGREES = -90f;
    /// Default angular gap between neighboring sectors in degrees.
    public static final float DEFAULT_SECTOR_GAP_DEGREES = 3f;
    /// Default safe edge margin in logical pixels when clamping the pie center inside the viewport.
    public static final float DEFAULT_VIEWPORT_MARGIN = 12f;
    /// Minimum number of sectors supported in a pie menu ring.
    public static final int MIN_ITEMS = 2;
    /// Maximum number of sectors supported in a pie menu ring.
    public static final int MAX_ITEMS = 8;
    /// Minimum analog stick magnitude required to highlight a directional sector.
    private static final float STICK_DEADZONE = 0.25f;
    /// Full circle in radians.
    private static final double TWO_PI = Math.PI * 2.0;
    /// Minimum visual scale applied at the start of the spring entrance animation.
    private static final float ENTRANCE_START_SCALE = 0.88f;
    /// Stable subpart identifiers for the 8 maximum radial sectors.
    private static final @Unmodifiable List<PartId> SECTOR_PARTS = List.of(
            PartId.of("radial.sector.0"),
            PartId.of("radial.sector.1"),
            PartId.of("radial.sector.2"),
            PartId.of("radial.sector.3"),
            PartId.of("radial.sector.4"),
            PartId.of("radial.sector.5"),
            PartId.of("radial.sector.6"),
            PartId.of("radial.sector.7"));

    /// Optional imperative controller driving open state, anchor, and hover readout.
    private final @Nullable RadialMenuController controller;
    /// Authoritative visibility signal.
    private final ReadableBooleanSignal visible;
    /// Dismiss callback invoked when closing controlled menus.
    private final Runnable onDismiss;
    /// Static anchor used in controlled mode.
    private final @Nullable Point staticAnchor;
    /// Immutable root ring items.
    private final @Unmodifiable List<RadialMenuItem> rootItems;
    /// Currently displayed ring items (root or active submenu).
    private @Unmodifiable List<RadialMenuItem> activeItems;
    /// Parent ring stack pushed during submenu drill-down.
    private final Deque<@Unmodifiable List<RadialMenuItem>> submenuStack = new ArrayDeque<>();
    /// Hovered sector index in {@link #activeItems}, or {@code -1} inside dead zone / none.
    private int hoveredIndex = -1;
    /// Center cancel dead-zone radius in logical pixels.
    private float innerRadius = DEFAULT_INNER_RADIUS;
    /// Outer annular sector radius in logical pixels.
    private float outerRadius = DEFAULT_OUTER_RADIUS;
    /// Center angle of index 0 in degrees ({@code -90} = North).
    private float startAngleDegrees = DEFAULT_START_ANGLE_DEGREES;
    /// Angular gap between adjacent sectors in degrees.
    private float sectorGapDegrees = DEFAULT_SECTOR_GAP_DEGREES;
    /// Safe margin in logical pixels when clamping the center inside the viewport.
    private float viewportMargin = DEFAULT_VIEWPORT_MARGIN;
    /// Whether to paint a subtle center pointer arrow rotating toward the hovered sector.
    private boolean showDirectionArrow = true;
    /// Trigger mode used when operating in controlled mode (without a controller).
    private RadialMenuTriggerMode controlledTriggerMode = RadialMenuTriggerMode.CLICK;
    /// Last measured overlay viewport width in logical pixels.
    private float viewportWidth;
    /// Last measured overlay viewport height in logical pixels.
    private float viewportHeight;
    /// Focus held before opening the menu.
    private final OverlayFocusRestorer focusRestorer = new OverlayFocusRestorer();
    /// Zero-idle scalar spring animating entrance scale and opacity ({@code 0 -> 1}).
    private final SpringDriver entranceSpring = new SpringDriver(DirtyDomain.PAINT);
    /// Active controller mount token for safe detachment.
    private @Nullable MountId controllerMountId;
    /// Escape-cancel subscription held only while the pie menu is open.
    private @Nullable Subscription escapeSubscription;
    /// Active pie rendering/interaction control while open.
    private @Nullable PieSurface pieSurface;
    /// Previous observed open state to trigger transitions cleanly once.
    private boolean wasOpen;

    /// Constructs a radial menu widget backed by either a controller or controlled signals.
    private RadialMenuWidget(
            @Nullable RadialMenuController controller,
            ReadableBooleanSignal visible,
            Runnable onDismiss,
            @Nullable Point staticAnchor,
            List<RadialMenuItem> items
    ) {
        this.controller = controller;
        this.visible = Objects.requireNonNull(visible, "visible");
        this.onDismiss = Objects.requireNonNull(onDismiss, "onDismiss");
        this.staticAnchor = staticAnchor;
        this.rootItems = validateItems(items);
        this.activeItems = this.rootItems;
        semanticName("Radial menu");
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        focusedValue(FocusedValues.GAMEPAD_HINTS, List.of(
                GamepadHint.of(UINavigationAction.CONFIRM, "Select"),
                GamepadHint.of(UINavigationAction.CANCEL, "Close")));
    }

    /// Creates a radial menu widget bound to {@code controller}.
    public static RadialMenuWidget of(RadialMenuController controller, List<RadialMenuItem> items) {
        Objects.requireNonNull(controller, "controller");
        return new RadialMenuWidget(controller, controller.isOpenSignal(), controller::close, null, items);
    }

    /// Creates a controlled radial menu widget driven by {@code open}, {@code onDismiss}, and {@code anchor}.
    public static RadialMenuWidget controlled(ReadableBooleanSignal open, Runnable onDismiss, Point anchor,
                                              List<RadialMenuItem> items) {
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(onDismiss, "onDismiss");
        Objects.requireNonNull(anchor, "anchor");
        return new RadialMenuWidget(null, open, onDismiss, anchor, items);
    }

    /// Validates item count in {@code [2, 8]} and returns an immutable defensive copy.
    static @Unmodifiable List<RadialMenuItem> validateItems(List<RadialMenuItem> items) {
        Objects.requireNonNull(items, "items");
        List<RadialMenuItem> copy = List.copyOf(items);
        if (copy.size() < MIN_ITEMS || copy.size() > MAX_ITEMS) {
            throw new IllegalArgumentException(
                    "RadialMenu requires " + MIN_ITEMS + ".." + MAX_ITEMS + " items, got " + copy.size());
        }
        return copy;
    }

    /// Validates {@code 0 <= innerRadius < outerRadius} with finite positive dimensions.
    static void validateRadii(float inner, float outer) {
        if (!Float.isFinite(inner) || !Float.isFinite(outer) || inner < 0f || outer <= inner) {
            throw new IllegalArgumentException(
                    "Invalid radial menu radii (inner=" + inner + ", outer=" + outer + ")");
        }
    }

    /// Sets the center cancel dead-zone radius in logical pixels.
    public RadialMenuWidget innerRadius(float radius) {
        checkMutation();
        validateRadii(radius, outerRadius);
        innerRadius = radius;
        invalidatePieGeometry();
        return this;
    }

    /// Returns the center cancel dead-zone radius in logical pixels.
    public float innerRadius() {
        return innerRadius;
    }

    /// Sets the outer annular sector radius in logical pixels.
    public RadialMenuWidget outerRadius(float radius) {
        checkMutation();
        validateRadii(innerRadius, radius);
        outerRadius = radius;
        invalidatePieGeometry();
        return this;
    }

    /// Returns the outer annular sector radius in logical pixels.
    public float outerRadius() {
        return outerRadius;
    }

    /// Sets the center angle of sector 0 in degrees ({@code -90} places index 0 at 12 o'clock / North).
    public RadialMenuWidget startAngleDegrees(float degrees) {
        checkMutation();
        if (!Float.isFinite(degrees)) throw new IllegalArgumentException("startAngleDegrees must be finite");
        startAngleDegrees = degrees;
        invalidatePieGeometry();
        return this;
    }

    /// Returns the center angle of sector 0 in degrees.
    public float startAngleDegrees() {
        return startAngleDegrees;
    }

    /// Sets the angular gap between adjacent sectors in degrees.
    public RadialMenuWidget sectorGapDegrees(float degrees) {
        checkMutation();
        if (!Float.isFinite(degrees) || degrees < 0f || degrees >= 45f) {
            throw new IllegalArgumentException("sectorGapDegrees must be in [0, 45)");
        }
        sectorGapDegrees = degrees;
        invalidatePieGeometry();
        return this;
    }

    /// Returns the angular gap between adjacent sectors in degrees.
    public float sectorGapDegrees() {
        return sectorGapDegrees;
    }

    /// Sets whether a subtle directional arrow inside the hub points toward the active sector.
    public RadialMenuWidget showDirectionArrow(boolean enabled) {
        checkMutation();
        showDirectionArrow = enabled;
        repaintPie();
        return this;
    }

    /// Reports whether the center directional arrow is enabled.
    public boolean showsDirectionArrow() {
        return showDirectionArrow;
    }

    /// Sets the trigger mode used in controlled mode (without a {@link RadialMenuController}).
    public RadialMenuWidget triggerMode(RadialMenuTriggerMode mode) {
        checkMutation();
        controlledTriggerMode = Objects.requireNonNull(mode, "mode");
        return this;
    }

    /// Returns the active trigger mode for the current opening.
    public RadialMenuTriggerMode triggerMode() {
        return controller != null ? controller.triggerModeSignal().peek() : controlledTriggerMode;
    }

    /// Sets the viewport edge safety margin in logical pixels used when clamping the center.
    public RadialMenuWidget viewportMargin(float margin) {
        checkMutation();
        if (!Float.isFinite(margin) || margin < 0f) {
            throw new IllegalArgumentException("viewportMargin must be finite and >= 0");
        }
        viewportMargin = margin;
        invalidatePieGeometry();
        return this;
    }

    /// Returns the viewport edge safety margin in logical pixels.
    public float viewportMargin() {
        return viewportMargin;
    }

    /// Reports whether the pie menu is currently open.
    public boolean isOpen() {
        return visible.peek();
    }

    /// Marks this overlay as active only while open.
    @Override public boolean isOverlay() {
        return isOpen();
    }

    /// Exposes the menu's semantic role to accessibility bridges.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.MENU;
    }

    /// Reports whether the menu is currently displaying a nested submenu.
    public boolean isInSubmenu() {
        return !submenuStack.isEmpty();
    }

    /// Returns the immutable list of items in the currently displayed ring.
    public @Unmodifiable List<RadialMenuItem> activeItems() {
        return activeItems;
    }

    /// Returns the currently hovered enabled item index, or {@code -1} when none/dead-zone.
    public int hoveredIndex() {
        return hoveredIndex;
    }

    /// Returns the currently hovered enabled item id, or {@code null} when none/dead-zone.
    public @Nullable String hoveredItemId() {
        return hoveredIndex >= 0 && hoveredIndex < activeItems.size()
                ? activeItems.get(hoveredIndex).id()
                : null;
    }

    /// Returns the current entrance animation progress in {@code [0, 1]}.
    public float entranceProgress() {
        return isOpen() ? Math.clamp(entranceSpring.value(), 0f, 1f) : 0f;
    }

    /// Computes the viewport-clamped center for raw anchor coordinates inside {@code viewportW x viewportH}.
    public Point clampedCenter(float rawX, float rawY, float viewportW, float viewportH) {
        float x = Float.isFinite(rawX) ? rawX : viewportW * 0.5f;
        float y = Float.isFinite(rawY) ? rawY : viewportH * 0.5f;
        float pad = outerRadius + viewportMargin;
        float minX = Math.min(pad, viewportW * 0.5f);
        float maxX = Math.max(viewportW - pad, viewportW * 0.5f);
        float minY = Math.min(pad, viewportH * 0.5f);
        float maxY = Math.max(viewportH - pad, viewportH * 0.5f);
        return new Point(Math.clamp(x, minX, maxX), Math.clamp(y, minY, maxY));
    }

    /// Returns the current clamped center in overlay-local viewport coordinates.
    public Point resolvedCenter() {
        @Nullable Point raw = controller != null ? controller.anchorSignal().peek() : staticAnchor;
        if (raw == null) {
            return clampedCenter(viewportWidth * 0.5f, viewportHeight * 0.5f, viewportWidth, viewportHeight);
        }
        return clampedCenter(raw.x(), raw.y(), viewportWidth, viewportHeight);
    }

    /// Computes the {@link HitShape.Annulus} sector mask centered at {@code (cx, cy)} for {@code index}.
    public HitShape.Annulus sectorHitShape(int index, float cx, float cy) {
        int count = activeItems.size();
        if (index < 0 || index >= count) {
            throw new IndexOutOfBoundsException("Sector index out of range: " + index);
        }
        double sectorSpanRad = TWO_PI / count;
        double gapRad = Math.min(sectorSpanRad * 0.5, Math.toRadians(sectorGapDegrees));
        double sweepRad = Math.max(0.05, sectorSpanRad - gapRad);
        double centerRad = Math.toRadians(startAngleDegrees) + index * sectorSpanRad;
        double startRad = centerRad - sweepRad * 0.5;
        return new HitShape.Annulus(cx, cy, innerRadius, outerRadius, (float) startRad, (float) sweepRad);
    }

    /// Maps a directional vector {@code (dx, dy)} to its nearest sector index, or {@code -1} if zero.
    public int sectorIndexForVector(float dx, float dy) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy) || (dx == 0f && dy == 0f)) {
            return -1;
        }
        int count = activeItems.size();
        double sectorSpanRad = TWO_PI / count;
        double originRad = Math.toRadians(startAngleDegrees) - sectorSpanRad * 0.5;
        double angle = Math.atan2(dy, dx);
        double norm = ((angle - originRad) % TWO_PI + TWO_PI) % TWO_PI;
        return (int) Math.floor(norm / sectorSpanRad) % count;
    }

    /// Evaluates pointer hit-testing and updates hover (using infinite ray in {@link RadialMenuTriggerMode#HOLD_RELEASE}).
    public @Nullable String updateHoverForPointer(float localX, float localY) {
        Point center = resolvedCenter();
        float dx = localX - center.x();
        float dy = localY - center.y();
        float distSq = dx * dx + dy * dy;
        if (distSq < innerRadius * innerRadius) {
            setHoveredIndex(-1);
            return null;
        }
        int candidate;
        if (triggerMode() == RadialMenuTriggerMode.HOLD_RELEASE) {
            // Blender flick mode: keep tracking polar angle along an infinite ray beyond outerRadius.
            candidate = sectorIndexForVector(dx, dy);
        } else {
            candidate = -1;
            int count = activeItems.size();
            for (int i = 0; i < count; i++) {
                if (sectorHitShape(i, center.x(), center.y()).contains(localX, localY, viewportWidth, viewportHeight)) {
                    candidate = i;
                    break;
                }
            }
        }
        if (candidate >= 0 && activeItems.get(candidate).disabled()) {
            candidate = -1;
        }
        setHoveredIndex(candidate);
        return hoveredItemId();
    }

    /// Applies analog stick coordinates using {@link #STICK_DEADZONE} to highlight a directional sector.
    public @Nullable String handleStickInput(float stickX, float stickY) {
        float magSq = stickX * stickX + stickY * stickY;
        if (magSq <= STICK_DEADZONE * STICK_DEADZONE) {
            setHoveredIndex(-1);
            return null;
        }
        int idx = sectorIndexForVector(stickX, stickY);
        if (idx >= 0 && activeItems.get(idx).disabled()) {
            idx = -1;
        }
        setHoveredIndex(idx);
        return hoveredItemId();
    }

    /// Activates the currently hovered sector (or drills into a submenu), returning whether an item fired.
    public boolean confirmSelection() {
        if (!isOpen() || hoveredIndex < 0 || hoveredIndex >= activeItems.size()) return false;
        return activateIndex(hoveredIndex);
    }

    /// Completes a {@link RadialMenuTriggerMode#HOLD_RELEASE} gesture, activating the hovered item
    /// or closing cleanly when inside the dead zone.
    public boolean releaseTrigger() {
        if (!isOpen()) return false;
        if (hoveredIndex >= 0 && hoveredIndex < activeItems.size()) {
            return activateIndex(hoveredIndex);
        }
        dismissMenu();
        return false;
    }

    /// Returns to the parent ring if inside a submenu; otherwise closes the menu.
    public boolean goBackOrClose() {
        if (!isOpen()) return false;
        if (!submenuStack.isEmpty()) {
            activeItems = submenuStack.pop();
            setHoveredIndex(-1);
            invalidatePieGeometry();
            return true;
        }
        dismissMenu();
        return true;
    }

    /// Closes this menu when a modal outside press is reported.
    @Override public void onOutsidePress() {
        if (isOpen()) dismissMenu();
    }

    /// Activates the item at {@code index} if enabled (drilling into submenus or invoking {@code onSelect}).
    private boolean activateIndex(int index) {
        if (index < 0 || index >= activeItems.size()) return false;
        RadialMenuItem item = activeItems.get(index);
        if (item.disabled()) return false;
        if (item.hasSubmenu()) {
            submenuStack.push(activeItems);
            activeItems = validateItems(item.submenu());
            setHoveredIndex(-1);
            invalidatePieGeometry();
            return true;
        }
        @Nullable Runnable action = item.onSelect();
        dismissMenu();
        if (action != null) action.run();
        return true;
    }

    /// Moves hover clockwise ({@code +1}) or counter-clockwise ({@code -1}) skipping disabled items.
    private void stepHover(int direction) {
        int count = activeItems.size();
        if (count == 0) return;
        int start = hoveredIndex < 0 ? (direction > 0 ? -1 : 0) : hoveredIndex;
        for (int step = 1; step <= count; step++) {
            int candidate = ((start + direction * step) % count + count) % count;
            if (!activeItems.get(candidate).disabled()) {
                setHoveredIndex(candidate);
                return;
            }
        }
        setHoveredIndex(-1);
    }

    /// Updates hovered index, controller signal, and repaints the pie surface.
    private void setHoveredIndex(int index) {
        if (hoveredIndex == index) return;
        hoveredIndex = index;
        if (controller != null) {
            controller.updateHoveredItemId(hoveredItemId());
        }
        repaintPie();
    }

    /// Triggers dismissal through the controller or controlled callback.
    private void dismissMenu() {
        if (isOpen()) {
            onDismiss.run();
        }
    }

    /// Invalidates the mounted pie surface for repaint when hover or appearance changes.
    private void repaintPie() {
        if (pieSurface != null && pieSurface.isMounted()) {
            pieSurface.markDirty(DirtyDomain.PAINT);
        }
    }

    /// Invalidates paint, hit geometry, and semantics on the mounted pie surface when sectors or geometry change.
    private void invalidatePieGeometry() {
        if (pieSurface != null && pieSurface.isMounted()) {
            pieSurface.invalidateGeometry();
        }
    }

    /// Handles {@code Escape} via the dispatcher's escape-cancel stack even if focus stayed elsewhere.
    private boolean handleEscapeCancel() {
        if (!isOpen()) return false;
        return goBackOrClose();
    }

    /// Initializes controller binding, visibility transitions, and focus/escape handling for this mount.
    private void initMount() {
        if (controller != null) {
            controllerMountId = controller.attach(this);
        }
        watchLayout(visible::get);
        var mount = mountGuard();
        mountScope().onDispose(this::cleanupMount);
        mountScope().effect(() -> {
            boolean open = visible.get();
            if (open == wasOpen) return;
            wasOpen = open;
            if (open) {
                submenuStack.clear();
                activeItems = rootItems;
                hoveredIndex = -1;
                focusRestorer.capture(this);
                escapeSubscription = runtime().inputDispatcher().subscribeEscapeCancel(
                        mountScope(), this::handleEscapeCancel);
                runtime().scheduleAfterCommit(() -> {
                    if (!mount.isAlive() || !isOpen()) return;
                    if (controller != null) controller.updateHoveredItemId(hoveredItemId());
                    if (pieSurface != null && pieSurface.isMounted()) {
                        focusManager().requestFocus(new FocusTarget(pieSurface), FocusOrigin.PROGRAMMATIC);
                    }
                });
            } else {
                closeEscapeSubscription();
                entranceSpring.snap(0f);
                submenuStack.clear();
                activeItems = rootItems;
                hoveredIndex = -1;
                if (controller != null) {
                    var ctrl = controller;
                    runtime().scheduleAfterCommit(() -> ctrl.updateHoveredItemId(hoveredItemId()));
                }
                focusRestorer.restoreAfterCommit(this, () -> mount.isAlive() && !isOpen());
            }
        });
    }

    /// Cleans up escape subscriptions, spring ticker, submenu stack, and controller binding on unmount.
    private void cleanupMount() {
        closeEscapeSubscription();
        entranceSpring.snap(0f);
        wasOpen = false;
        submenuStack.clear();
        activeItems = rootItems;
        hoveredIndex = -1;
        if (controller != null && controllerMountId != null) {
            controller.updateHoveredItemId(null);
            controller.detach(controllerMountId);
            controllerMountId = null;
        }
        focusRestorer.clear();
    }

    /// Releases the escape-cancel registration when closing or unmounting.
    private void closeEscapeSubscription() {
        if (escapeSubscription != null) {
            var sub = escapeSubscription;
            escapeSubscription = null;
            sub.close();
        }
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (!isOpen()) {
            viewportWidth = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : viewportWidth;
            viewportHeight = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : viewportHeight;
            var child = children().getFirst();
            cx.layout(child, BoxConstraints.tight(new org.glavo.oruto.base.geometry.Size(0f, 0f)), false);
            cx.place(child, 0f, 0f);
            var resolved = limits.constrain(new org.glavo.oruto.base.geometry.Size(0f, 0f));
            return LayoutMetrics.of(resolved.width(), resolved.height());
        }
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 0f;
        float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 0f;
        viewportWidth = w;
        viewportHeight = h;
        return super.measure(cx, BoxConstraints.tightFor(w, h));
    }

    @Override protected Widget build(BuildContext cx) {
        initMount();
        return ShowWidget.when(visible::get, () -> {
            var surface = new PieSurface(this);
            pieSurface = surface;
            return surface;
        });
    }

    /// Maps physical keys {@code DIGIT_1..DIGIT_8} to zero-based sector indices, or {@code -1}.
    private static int digitKeyIndex(PhysicalKey key) {
        return switch (key) {
            case DIGIT_1 -> 0;
            case DIGIT_2 -> 1;
            case DIGIT_3 -> 2;
            case DIGIT_4 -> 3;
            case DIGIT_5 -> 4;
            case DIGIT_6 -> 5;
            case DIGIT_7 -> 6;
            case DIGIT_8 -> 7;
            default -> -1;
        };
    }

    /// Builds a closed annular arc-sector vector path centered at {@code (cx, cy)}.
    private static Path buildSectorPath(float cx, float cy, float innerR, float outerR,
                                        double startRad, double sweepRad) {
        int steps = Math.max(8, (int) Math.ceil(Math.abs(sweepRad) * 24.0 / TWO_PI));
        var path = Path.builder();
        path.moveTo(cx + (float) Math.cos(startRad) * outerR, cy + (float) Math.sin(startRad) * outerR);
        for (int i = 1; i <= steps; i++) {
            double theta = startRad + (sweepRad * i) / steps;
            path.lineTo(cx + (float) Math.cos(theta) * outerR, cy + (float) Math.sin(theta) * outerR);
        }
        for (int i = steps; i >= 0; i--) {
            double theta = startRad + (sweepRad * i) / steps;
            path.lineTo(cx + (float) Math.cos(theta) * innerR, cy + (float) Math.sin(theta) * innerR);
        }
        path.closePath();
        return path.build();
    }

    /// Mounted overlay control handling annular sub-parts, input routing, spring animation, and vector painting.
    @NotNullByDefault
    private static final class PieSurface extends ThemedControl<PieSurface> {
        /// Owning radial menu widget.
        private final RadialMenuWidget owner;

        /// Creates the pie surface control bound to {@code owner}.
        PieSurface(RadialMenuWidget owner) {
            super(new PieBehavior(), new PieSkin());
            this.owner = owner;
            semanticName("Radial menu");
            touchSlopEnabled(false);
            hitTestPolicy(HitTestPolicy.OPAQUE);
            onGamepadAxis(EventPhase.AT_TARGET, this::handleGamepadAxis);
            onNavigation(EventPhase.AT_TARGET, this::handleNavigation);
            style(s -> s.cursor(CursorShape.DEFAULT));
        }

        @Override public SemanticRole semanticRole() {
            return SemanticRole.MENU;
        }

        @Override protected void onMount() {
            super.onMount();
            owner.entranceSpring.snap(0f);
            owner.entranceSpring.animateTo(this, 1f, SpringSpec.SNAPPY);
        }

        /// Marks paint, semantics, and hit-test geometry dirty after active items, radii, or angles change.
        void invalidateGeometry() {
            markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.SEMANTICS);
            markHitGeometryDirty();
        }

        @Override protected void onUnmount() {
            owner.entranceSpring.snap(0f);
            if (owner.pieSurface == this) owner.pieSurface = null;
            super.onUnmount();
        }

        @Override public boolean isPartDisabled(PartId part) {
            int idx = SECTOR_PARTS.indexOf(part);
            return idx >= 0 && idx < owner.activeItems.size() && owner.activeItems.get(idx).disabled();
        }

        /// Routes analog left-stick deflection directly to sector angle mapping.
        private void handleGamepadAxis(RoutedEventContext<GamepadAxisEvent> cx) {
            if (!owner.isOpen()) return;
            var state = cx.event().state();
            owner.handleStickInput(state.leftX(), state.leftY());
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Routes D-pad / confirm / cancel controller navigation events.
        private void handleNavigation(RoutedEventContext<UINavigationEvent> cx) {
            if (!owner.isOpen() || !cx.event().isPressedOrRepeat()) return;
            UINavigationAction action = cx.event().action();
            boolean handled = true;
            switch (action) {
                case CONFIRM -> owner.confirmSelection();
                case CANCEL -> owner.goBackOrClose();
                case UP -> selectDirection(0f, -1f, -1);
                case RIGHT -> selectDirection(1f, 0f, 1);
                case DOWN -> selectDirection(0f, 1f, 1);
                case LEFT -> selectDirection(-1f, 0f, -1);
                case STEP_NEXT -> owner.stepHover(1);
                case STEP_PREV -> owner.stepHover(-1);
                default -> handled = false;
            }
            if (handled) {
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Maps a cardinal D-pad direction directly when enabled, else steps skipping disabled items.
        private void selectDirection(float dx, float dy, int fallbackStep) {
            int idx = owner.sectorIndexForVector(dx, dy);
            if (idx >= 0 && !owner.activeItems.get(idx).disabled()) {
                owner.setHoveredIndex(idx);
            } else {
                owner.stepHover(fallbackStep);
            }
        }
    }

    /// Pointer, keyboard, and semantic action behavior for {@link PieSurface}.
    @NotNullByDefault
    private static final class PieBehavior implements ControlBehavior<PieSurface> {
        @Override public void pointer(PieSurface c, RoutedEventContext<PointerEvent> cx) {
            var owner = c.owner;
            if (!owner.isOpen()) return;
            var event = cx.event();
            var action = event.action();
            float lx = cx.localX();
            float ly = cx.localY();
            if (action == PointerAction.MOVE || action == PointerAction.ENTER) {
                owner.updateHoverForPointer(lx, ly);
                cx.stopPropagation();
                return;
            }
            if (action == PointerAction.DOWN) {
                if (event.button() == 2) {
                    owner.goBackOrClose();
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                if (event.button() <= 1) {
                    Point center = owner.resolvedCenter();
                    float dx = lx - center.x();
                    float dy = ly - center.y();
                    float distSq = dx * dx + dy * dy;
                    if (distSq < owner.innerRadius * owner.innerRadius) {
                        owner.goBackOrClose();
                        cx.preventDefault();
                        cx.stopPropagation();
                        return;
                    }
                    owner.updateHoverForPointer(lx, ly);
                    if (owner.hoveredIndex >= 0) {
                        owner.activateIndex(owner.hoveredIndex);
                    } else if (owner.triggerMode() == RadialMenuTriggerMode.CLICK) {
                        owner.dismissMenu();
                    }
                    cx.preventDefault();
                    cx.stopPropagation();
                }
                return;
            }
            if (action == PointerAction.UP && event.button() <= 1
                    && owner.triggerMode() == RadialMenuTriggerMode.HOLD_RELEASE) {
                owner.updateHoverForPointer(lx, ly);
                owner.releaseTrigger();
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        @Override public void key(PieSurface c, RoutedEventContext<KeyEvent> cx) {
            var owner = c.owner;
            if (!owner.isOpen()) return;
            var event = cx.event();
            if (event.action() == KeyAction.UP) return;
            var key = event.physicalKey();
            int digit = digitKeyIndex(key);
            if (digit >= 0) {
                if (digit < owner.activeItems.size() && !owner.activeItems.get(digit).disabled()) {
                    owner.setHoveredIndex(digit);
                    owner.activateIndex(digit);
                }
                cx.preventDefault();
                cx.stopPropagation();
                return;
            }
            switch (key) {
                case RIGHT, DOWN -> owner.stepHover(1);
                case LEFT, UP -> owner.stepHover(-1);
                case ENTER, SPACE -> {
                    if (owner.hoveredIndex >= 0) {
                        owner.activateIndex(owner.hoveredIndex);
                    } else {
                        owner.dismissMenu();
                    }
                }
                case ESCAPE -> owner.goBackOrClose();
                default -> { return; }
            }
            cx.preventDefault();
            cx.stopPropagation();
        }

        @Override public boolean perform(PieSurface c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            if (action != SemanticAction.CLICK || !c.owner.isOpen()) return false;
            int idx = part == null ? c.owner.hoveredIndex : SECTOR_PARTS.indexOf(part);
            if (idx < 0 || idx >= c.owner.activeItems.size()) return false;
            return c.owner.activateIndex(idx);
        }
    }

    /// Vector annular pie menu skin adapting cleanly to active theme palettes, typography, and shadows.
    @NotNullByDefault
    private static final class PieSkin implements ControlSkin<PieSurface> {
        @Override public LayoutMetrics measure(PieSurface c, LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : c.owner.viewportWidth;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : c.owner.viewportHeight;
            c.owner.viewportWidth = w;
            c.owner.viewportHeight = h;
            return LayoutMetrics.of(w, h);
        }

        @Override public @Unmodifiable List<SubPart> subParts(PieSurface c, Rect bounds) {
            var owner = c.owner;
            if (!owner.isOpen() || bounds.isEmpty()) return List.of();
            Point center = owner.clampedCenter(
                    owner.resolvedCenter().x(), owner.resolvedCenter().y(), bounds.width(), bounds.height());
            int count = owner.activeItems.size();
            var list = new ArrayList<SubPart>(count);
            for (int i = 0; i < count; i++) {
                RadialMenuItem item = owner.activeItems.get(i);
                HitShape.Annulus mask = owner.sectorHitShape(i, center.x(), center.y());
                list.add(new SubPart(
                        SECTOR_PARTS.get(i),
                        bounds,
                        false,
                        false,
                        SemanticRole.MENU_ITEM,
                        item.label(),
                        null,
                        null,
                        null,
                        mask,
                        null));
            }
            return List.copyOf(list);
        }

        @Override public void paint(PieSurface c, Canvas canvas, Rect box, float scale) {
            var owner = c.owner;
            if (!owner.isOpen() || box.isEmpty()) return;
            Theme theme = c.theme();
            var p = theme.palette();
            float progress = owner.entranceProgress();
            float visualScale = ENTRANCE_START_SCALE + (1f - ENTRANCE_START_SCALE) * progress;
            Point center = owner.clampedCenter(
                    owner.resolvedCenter().x(), owner.resolvedCenter().y(), box.width(), box.height());
            float cx = center.x();
            float cy = center.y();

            // Subtle backdrop scrim only in click mode so flicks remain visually immediate.
            if (owner.triggerMode() == RadialMenuTriggerMode.CLICK) {
                Color scrim = Color.of(p.textPrimary().space(), 0f, 0f, 0f, 0.14f * progress);
                canvas.fillRect(box, Brush.solid(scrim));
            }

            Affine transform = Affine.translate(cx, cy)
                    .multiply(Affine.scale(visualScale, visualScale))
                    .multiply(Affine.translate(-cx, -cy));
            canvas.withOpacity(progress, faded -> faded.withTransform(transform, target -> {
                paintPie(c, owner, target, theme, cx, cy);
            }));
        }

        /// Paints ambient shadow, annular sectors, icons/labels/shortcut badges, center hub, and direction arrow.
        private void paintPie(PieSurface c, RadialMenuWidget owner, Canvas canvas, Theme theme, float cx, float cy) {
            var p = theme.palette();
            float innerR = owner.innerRadius;
            float outerR = owner.outerRadius;
            float midR = (innerR + outerR) * 0.5f;
            int count = owner.activeItems.size();
            double sectorSpanRad = TWO_PI / count;
            double gapRad = Math.min(sectorSpanRad * 0.5, Math.toRadians(owner.sectorGapDegrees));
            double sweepRad = Math.max(0.05, sectorSpanRad - gapRad);
            double startRadBase = Math.toRadians(owner.startAngleDegrees);

            Shadow shadow = theme.metrics().elevationMd();
            canvas.drawShadow(
                    RoundedRect.of(cx - outerR, cy - outerR, outerR * 2f, outerR * 2f, outerR),
                    shadow);

            for (int i = 0; i < count; i++) {
                RadialMenuItem item = owner.activeItems.get(i);
                boolean hovered = i == owner.hoveredIndex && !item.disabled();
                double centerRad = startRadBase + i * sectorSpanRad;
                double sectorStart = centerRad - sweepRad * 0.5;
                Path sector = buildSectorPath(cx, cy, innerR, outerR, sectorStart, sweepRad);

                Color fill = item.disabled() ? p.surfaceSubtle()
                        : hovered ? p.accent()
                        : p.surfaceElevated();
                Color border = item.disabled() ? p.borderSubtle()
                        : hovered ? p.accent()
                        : p.borderStrong();
                canvas.fillPath(sector, org.glavo.oruto.scene.FillRule.NON_ZERO, Brush.solid(fill));
                canvas.strokePath(sector, Stroke.width(hovered ? 1.5f : 1f).joinRound(), Brush.solid(border));

                Color ink = item.disabled() ? p.textDisabled()
                        : hovered ? p.onAccent()
                        : p.textPrimary();
                float lx = cx + (float) Math.cos(centerRad) * midR;
                float ly = cy + (float) Math.sin(centerRad) * midR;
                paintSectorContent(c, canvas, item, i + 1, lx, ly, ink, hovered ? p.onAccent() : p.textSecondary(), theme);
            }

            // Center hub circle (cancel dead zone or Back affordance for submenus).
            float hubR = Math.max(8f, innerR - 2f);
            canvas.fillCircle(cx, cy, hubR, Brush.solid(p.surface()));
            canvas.strokeCircle(cx, cy, hubR, 1f, Brush.solid(p.borderSubtle()));

            boolean submenu = owner.isInSubmenu();
            float iconSize = Math.min(14f, hubR * 1.1f);
            var hubRect = new Rect(cx - iconSize * 0.5f, cy - iconSize * 0.5f, iconSize, iconSize);
            VectorIcons.paint(canvas, submenu ? StandardIcon.CHEVRON_LEFT : StandardIcon.CLOSE,
                    hubRect, submenu ? p.accent() : p.textSecondary(), 1.5f);

            if (owner.showDirectionArrow && owner.hoveredIndex >= 0 && owner.hoveredIndex < count) {
                double arrowAngle = startRadBase + owner.hoveredIndex * sectorSpanRad;
                float tipR = innerR + 5f;
                float baseR = hubR + 0.5f;
                float halfSpread = 0.24f;
                var arrow = Path.builder();
                arrow.moveTo(cx + (float) Math.cos(arrowAngle) * tipR,
                        cy + (float) Math.sin(arrowAngle) * tipR);
                arrow.lineTo(cx + (float) Math.cos(arrowAngle - halfSpread) * baseR,
                        cy + (float) Math.sin(arrowAngle - halfSpread) * baseR);
                arrow.lineTo(cx + (float) Math.cos(arrowAngle + halfSpread) * baseR,
                        cy + (float) Math.sin(arrowAngle + halfSpread) * baseR);
                arrow.closePath();
                canvas.fillPath(arrow.build(), org.glavo.oruto.scene.FillRule.NON_ZERO, Brush.solid(p.accent()));
            }
        }

        /// Paints icon, compact label, and shortcut/index hint centered inside one sector wedge.
        private void paintSectorContent(PieSurface c, Canvas canvas, RadialMenuItem item, int mnemonic,
                                        float cx, float cy, Color ink, Color subtleInk, Theme theme) {
            boolean hasIcon = item.icon() != null;
            float iconEdge = 14f;
            float labelFont = theme.fontSize(ControlSize.XS);
            @Nullable TextLayoutResult labelLayout = c.shapeText(item.label(), 600, WritingMode.HORIZONTAL_TB, labelFont);
            @Nullable String badgeText = item.shortcutHint() != null && !item.shortcutHint().isEmpty()
                    ? item.shortcutHint()
                    : Integer.toString(mnemonic);
            @Nullable TextLayoutResult badgeLayout = c.shapeText(badgeText, 500, WritingMode.HORIZONTAL_TB,
                    Math.max(9f, labelFont - 1.5f));

            float contentH = (hasIcon ? iconEdge + 2f : 0f)
                    + (labelLayout != null ? labelLayout.extent().height() : 0f)
                    + (badgeLayout != null ? badgeLayout.extent().height() + 1f : 0f);
            float y = cy - contentH * 0.5f;

            if (item.icon() != null) {
                VectorIcons.paint(canvas, item.icon(),
                        new Rect(cx - iconEdge * 0.5f, y, iconEdge, iconEdge), ink, 1.4f);
                y += iconEdge + 2f;
            }
            if (labelLayout != null) {
                canvas.drawGlyphRuns(labelLayout.glyphRuns(),
                        cx - labelLayout.extent().width() * 0.5f, y, Brush.solid(ink));
                y += labelLayout.extent().height() + 1f;
            }
            if (badgeLayout != null) {
                Color badgeColor = Color.of(subtleInk.space(),
                        subtleInk.c0(), subtleInk.c1(), subtleInk.c2(), subtleInk.alpha() * 0.8f);
                canvas.drawGlyphRuns(badgeLayout.glyphRuns(),
                        cx - badgeLayout.extent().width() * 0.5f, y, Brush.solid(badgeColor));
            }
        }
    }
}
