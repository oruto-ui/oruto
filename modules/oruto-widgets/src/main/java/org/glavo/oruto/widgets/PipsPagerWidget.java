package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.IntConsumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Compact dot/pip page indicator and navigator with shrinking overflow edge pips, optional
/// previous/next chevron buttons, horizontal or vertical layout, RTL mirroring, and
/// {@link SemanticRole#TAB_LIST} accessibility.
@NotNullByDefault
public final class PipsPagerWidget extends ThemedControl<PipsPagerWidget> {
    /// Logical square extent reserved for an optional chevron navigation button.
    public static final float NAV_BUTTON_SIZE = 20f;
    /// Logical pitch between neighboring pip centers.
    public static final float PIP_PITCH = 14f;
    /// Reactive total page count signal.
    private final ReadableIntSignal pageCount;
    /// Reactive zero-based selected page signal.
    private final ReadableIntSignal selectedPage;
    /// Selection request callback.
    private IntConsumer onPageSelected;
    /// Maximum number of pips visible simultaneously in the sliding window.
    private int maxVisiblePips = 5;
    /// Axis along which pips and buttons are arranged.
    private ScrollAxis orientation = ScrollAxis.HORIZONTAL;
    /// Whether previous/next chevron buttons are drawn.
    private boolean showNavigationButtons;

    /// Constructs a pager driven by reactive page count and selection signals.
    private PipsPagerWidget(ReadableIntSignal pageCount, ReadableIntSignal selectedPage, IntConsumer onPageSelected) {
        super(new Behavior(), new DefaultSkin());
        this.pageCount = Objects.requireNonNull(pageCount, "pageCount");
        this.selectedPage = Objects.requireNonNull(selectedPage, "selectedPage");
        this.onPageSelected = Objects.requireNonNull(onPageSelected, "onPageSelected");
        focusable(true);
        style(s -> s.cursor(CursorShape.POINTER));
    }

    /// Creates a pager with a fixed {@code pageCount}.
    public static PipsPagerWidget of(int pageCount, ReadableIntSignal selectedPage, IntConsumer onPageSelected) {
        if (pageCount < 0) throw new IllegalArgumentException("pageCount must be >= 0: " + pageCount);
        return new PipsPagerWidget(Signal.ofInt(pageCount), selectedPage, onPageSelected);
    }

    /// Creates a pager with a reactive {@code pageCount}.
    public static PipsPagerWidget of(ReadableIntSignal pageCount, ReadableIntSignal selectedPage,
                                     IntConsumer onPageSelected) {
        return new PipsPagerWidget(pageCount, selectedPage, onPageSelected);
    }

    /// Invalidates layout, paint, and semantics after property changes.
    private void invalidateAll() {
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Sets the maximum number of simultaneously visible pips (`>= 1`, default `5`).
    public PipsPagerWidget maxVisiblePips(int count) {
        checkMutation();
        if (count < 1) throw new IllegalArgumentException("maxVisiblePips must be >= 1: " + count);
        maxVisiblePips = count;
        invalidateAll();
        return this;
    }

    /// Sets horizontal or vertical orientation.
    public PipsPagerWidget orientation(ScrollAxis axis) {
        checkMutation();
        orientation = Objects.requireNonNull(axis, "axis");
        invalidateAll();
        return this;
    }

    /// Shows or hides optional leading/trailing previous/next chevron buttons.
    public PipsPagerWidget showNavigationButtons(boolean show) {
        checkMutation();
        showNavigationButtons = show;
        invalidateAll();
        return this;
    }

    /// Replaces the page selection callback.
    public PipsPagerWidget onPageSelected(IntConsumer listener) {
        checkMutation();
        onPageSelected = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Returns the total page count (`>= 0`).
    public int pageCount() {
        return Math.max(0, pageCount.peek());
    }

    /// Returns the clamped zero-based selected page index.
    public int selectedPage() {
        int count = pageCount();
        return count == 0 ? 0 : Math.clamp(selectedPage.peek(), 0, count - 1);
    }

    /// Returns the maximum number of visible pips.
    public int maxVisiblePips() {
        return maxVisiblePips;
    }

    /// Returns the layout orientation.
    public ScrollAxis orientation() {
        return orientation;
    }

    /// Returns whether previous/next chevron buttons are visible.
    public boolean showsNavigationButtons() {
        return showNavigationButtons;
    }

    /// Returns the number of pips rendered in the active window.
    public int visibleCount() {
        return Math.min(pageCount(), maxVisiblePips);
    }

    /// Returns the first page index included in the sliding visible window.
    public int windowStart() {
        int count = pageCount();
        int visible = visibleCount();
        if (count <= visible) return 0;
        int cur = selectedPage();
        return Math.clamp(cur - visible / 2, 0, count - visible);
    }

    /// Computes a smooth size multiplier (`0.55..1.0`) shrinking overflow edge pips.
    public float pipScaleFor(int pageIndex) {
        int count = pageCount();
        int visible = visibleCount();
        if (count <= visible) return 1f;
        int start = windowStart();
        int end = start + visible - 1;
        if (pageIndex == selectedPage()) return 1f;
        if (start > 0 && pageIndex == start) return 0.55f;
        if (end < count - 1 && pageIndex == end) return 0.55f;
        if (start > 0 && visible >= 4 && pageIndex == start + 1) return 0.78f;
        if (end < count - 1 && visible >= 4 && pageIndex == end - 1) return 0.78f;
        return 1f;
    }

    /// Requests switching to {@code index} clamped to valid page bounds.
    public void selectPage(int index) {
        int count = pageCount();
        if (count == 0 || isEffectivelyDisabled()) return;
        int clamped = Math.clamp(index, 0, count - 1);
        onPageSelected.accept(clamped);
    }

    /// Shared pip-row painting helper reused by Default/Spectrum 2, Fluent 2, and Material 3 skins.
    public static void paintPips(PipsPagerWidget c, Canvas canvas, Rect box,
                                 Color activeColor, Color inactiveColor, Color navColor,
                                 Color navDisabledColor, float baseDiameter, float activeLongExtent,
                                 @Nullable Color focusRingColor) {
        if (box.isEmpty()) return;
        int count = c.pageCount();
        if (count == 0) return;
        int visible = c.visibleCount();
        int start = c.windowStart();
        int selected = c.selectedPage();
        boolean horiz = c.orientation() == ScrollAxis.HORIZONTAL;
        boolean rtl = horiz && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float navPad = c.showsNavigationButtons() ? NAV_BUTTON_SIZE + 4f : 0f;
        float extraActive = Math.max(0f, activeLongExtent - baseDiameter);
        float pipsSpan = visible * PIP_PITCH + extraActive;
        float totalSpan = pipsSpan + navPad * 2f;
        float origin = horiz
                ? (box.centerX() - totalSpan * 0.5f)
                : (box.centerY() - totalSpan * 0.5f);

        if (c.showsNavigationButtons()) {
            boolean canPrev = selected > 0 && !c.isEffectivelyDisabled();
            boolean canNext = selected < count - 1 && !c.isEffectivelyDisabled();
            StandardIcon prevIcon = horiz ? (rtl ? StandardIcon.CHEVRON_RIGHT : StandardIcon.CHEVRON_LEFT) : StandardIcon.CHEVRON_UP;
            StandardIcon nextIcon = horiz ? (rtl ? StandardIcon.CHEVRON_LEFT : StandardIcon.CHEVRON_RIGHT) : StandardIcon.CHEVRON_DOWN;
            Rect prevRect = horiz
                    ? new Rect(rtl ? origin + totalSpan - NAV_BUTTON_SIZE : origin, box.centerY() - 6f, 12f, 12f)
                    : new Rect(box.centerX() - 6f, origin + 4f, 12f, 12f);
            Rect nextRect = horiz
                    ? new Rect(rtl ? origin + 8f : origin + totalSpan - 12f, box.centerY() - 6f, 12f, 12f)
                    : new Rect(box.centerX() - 6f, origin + totalSpan - 16f, 12f, 12f);
            VectorIcons.paint(canvas, prevIcon, prevRect, canPrev ? navColor : navDisabledColor, 1.5f);
            VectorIcons.paint(canvas, nextIcon, nextRect, canNext ? navColor : navDisabledColor, 1.5f);
        }

        float cursor = origin + navPad;
        for (int i = 0; i < visible; i++) {
            int slot = rtl ? (visible - 1 - i) : i;
            int pageIdx = start + slot;
            boolean active = pageIdx == selected;
            float scale = c.pipScaleFor(pageIdx);
            float d = baseDiameter * scale;
            float step = active ? PIP_PITCH + extraActive : PIP_PITCH;
            float centerMain = cursor + step * 0.5f;
            float w = horiz ? (active ? activeLongExtent : d) : d;
            float h = horiz ? d : (active ? activeLongExtent : d);
            float x = horiz ? centerMain - w * 0.5f : box.centerX() - w * 0.5f;
            float y = horiz ? box.centerY() - h * 0.5f : centerMain - h * 0.5f;
            var rr = RoundedRect.of(x, y, w, h, Math.min(w, h) * 0.5f);
            canvas.fillRoundedRect(rr, Brush.solid(active ? activeColor : inactiveColor));
            cursor += step;
        }

        if (focusRingColor != null && (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
            canvas.strokeRoundedRect(RoundedRect.of(box.inset(0.5f, 0.5f), CornerRadii.all(6f)),
                    2f, Brush.solid(focusRingColor));
        }
    }

    /// Maps a local pointer coordinate to `-1` (prev button), `-2` (next button), or a zero-based page index.
    private int hitTarget(float localX, float localY, float boxW, float boxH) {
        int count = pageCount();
        int visible = visibleCount();
        if (count == 0) return -3;
        boolean horiz = orientation == ScrollAxis.HORIZONTAL;
        boolean rtl = horiz && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float pos = horiz ? localX : localY;
        float span = horiz ? boxW : boxH;
        float navPad = showNavigationButtons ? NAV_BUTTON_SIZE + 4f : 0f;
        float pipsSpan = visible * PIP_PITCH;
        float totalSpan = pipsSpan + navPad * 2f;
        float start = (span - totalSpan) * 0.5f;
        if (showNavigationButtons) {
            if (pos < start + navPad) return rtl ? -2 : -1;
            if (pos > start + totalSpan - navPad) return rtl ? -1 : -2;
        }
        float rel = pos - (start + navPad);
        int slot = Math.clamp((int) (rel / (pipsSpan / visible)), 0, visible - 1);
        int pageOffset = rtl ? (visible - 1 - slot) : slot;
        return windowStart() + pageOffset;
    }

    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            pageCount.get();
            selectedPage.get();
        });
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.TAB_LIST;
    }

    @Override
    public @Nullable String semanticName() {
        @Nullable String explicit = super.semanticName();
        return explicit != null ? explicit : "Page indicator";
    }

    @Override
    public Double semanticValueMin() {
        return 0.0;
    }

    @Override
    public Double semanticValueMax() {
        return (double) Math.max(0, pageCount() - 1);
    }

    @Override
    public Double semanticValueNow() {
        return (double) selectedPage();
    }

    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Click, keyboard arrow/Home/End, and semantic page navigation behavior.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<PipsPagerWidget> {
        @Override
        public void pointer(PipsPagerWidget c, RoutedEventContext<PointerEvent> cx) {
            if (c.isEffectivelyDisabled() || c.pageCount() == 0) return;
            var e = cx.event();
            if (e.button() > 1) return;
            if (e.action() == PointerAction.DOWN) {
                c.focusManager().requestFocus(new FocusTarget(c), FocusOrigin.POINTER);
            } else if (e.action() == PointerAction.UP) {
                @Nullable var geom = c.layoutGeometry();
                float lx = geom == null ? e.x() : e.x() - geom.logicalBounds().x();
                float ly = geom == null ? e.y() : e.y() - geom.logicalBounds().y();
                float w = geom == null ? 100f : geom.logicalBounds().width();
                float h = geom == null ? 24f : geom.logicalBounds().height();
                int target = c.hitTarget(lx, ly, w, h);
                if (target == -1) c.selectPage(c.selectedPage() - 1);
                else if (target == -2) c.selectPage(c.selectedPage() + 1);
                else if (target >= 0) c.selectPage(target);
                cx.preventDefault();
            }
        }

        @Override
        public void key(PipsPagerWidget c, RoutedEventContext<KeyEvent> cx) {
            if (c.isEffectivelyDisabled() || c.pageCount() == 0) return;
            var e = cx.event();
            if (e.action() != KeyAction.DOWN && e.action() != KeyAction.REPEAT) return;
            boolean horiz = c.orientation == ScrollAxis.HORIZONTAL;
            boolean rtl = horiz && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            PhysicalKey key = e.physicalKey();
            if (horiz && key == PhysicalKey.RIGHT) {
                c.selectPage(c.selectedPage() + (rtl ? -1 : 1));
                cx.preventDefault();
            } else if (horiz && key == PhysicalKey.LEFT) {
                c.selectPage(c.selectedPage() + (rtl ? 1 : -1));
                cx.preventDefault();
            } else if (!horiz && key == PhysicalKey.DOWN) {
                c.selectPage(c.selectedPage() + 1);
                cx.preventDefault();
            } else if (!horiz && key == PhysicalKey.UP) {
                c.selectPage(c.selectedPage() - 1);
                cx.preventDefault();
            } else if (key == PhysicalKey.HOME) {
                c.selectPage(0);
                cx.preventDefault();
            } else if (key == PhysicalKey.END) {
                c.selectPage(c.pageCount() - 1);
                cx.preventDefault();
            }
        }

        @Override
        public boolean perform(PipsPagerWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (c.isEffectivelyDisabled() || c.pageCount() == 0) return false;
            return switch (action) {
                case INCREMENT -> { c.selectPage(c.selectedPage() + 1); yield true; }
                case DECREMENT -> { c.selectPage(c.selectedPage() - 1); yield true; }
                case SET_VALUE -> {
                    if (value instanceof Number n) {
                        c.selectPage(n.intValue());
                        yield true;
                    }
                    yield false;
                }
                default -> false;
            };
        }
    }

    /// Default / Spectrum 2 circular dot pager skin.
    @NotNullByDefault
    private static final class DefaultSkin implements ControlSkin<PipsPagerWidget> {
        @Override
        public LayoutMetrics measure(PipsPagerWidget c, LayoutContext cx, BoxConstraints limits) {
            int visible = Math.max(1, c.visibleCount());
            float navPad = c.showNavigationButtons ? NAV_BUTTON_SIZE + 4f : 0f;
            float span = visible * PIP_PITCH + navPad * 2f + 8f;
            float cross = 24f;
            var size = c.orientation == ScrollAxis.HORIZONTAL
                    ? new Size(span, cross) : new Size(cross, span);
            size = limits.constrain(size);
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(PipsPagerWidget c, Canvas canvas, Rect box, float scale) {
            var p = Theme.from(c.environment()).palette();
            boolean disabled = c.isEffectivelyDisabled();
            paintPips(c, canvas, box,
                    disabled ? p.textDisabled() : p.accent(),
                    disabled ? p.borderSubtle() : p.borderStrong(),
                    p.textPrimary(), p.textDisabled(), 6f, 6f, p.focusRing());
        }
    }
}
