package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Lightweight single-item snapped page viewer with drag threshold/velocity snapping, optional
/// floating chevron buttons, optional integrated {@link PipsPagerWidget}, RTL-aware keyboard
/// navigation, and lazy page hibernation via {@link SwitchWidget#keepAlive}.
@NotNullByDefault
public final class FlipViewWidget extends Component {
    /// Total number of pages.
    private final int pageCount;
    /// Authoritative zero-based selected page index signal.
    private final ReadableIntSignal selectedIndex;
    /// Selection request listener.
    private final IntConsumer onSelect;
    /// Lazy page builder invoked once per visited page.
    private final IntFunction<? extends WidgetSource> pageBuilder;
    /// Paging axis (`HORIZONTAL` by default).
    private ScrollAxis orientation = ScrollAxis.HORIZONTAL;
    /// Whether floating previous/next buttons are shown.
    private boolean showNavigationButtons = true;
    /// Whether an integrated {@link PipsPagerWidget} is overlaid along the trailing edge.
    private boolean showPipsPager;
    /// Whether pointer/touch drag snapping is enabled.
    private boolean dragEnabled = true;
    /// Whether stepping past the first or last page wraps around.
    private boolean wrapAround;
    /// Spring driver animating drag offset smoothly back to rest (`0dp`) with zero idle cost.
    private final SpringDriver dragSpring = new SpringDriver(DirtyDomain.PAINT);
    /// Active drag origin along the paging axis, or NaN when idle.
    private float dragOrigin = Float.NaN;
    /// Latest pointer coordinate along the paging axis during drag.
    private float dragCurrent;
    /// Timestamp of the previous drag sample for velocity estimation.
    private long lastDragNanos;
    /// Estimated drag velocity in dp/second along the paging axis.
    private float dragVelocity;
    /// Whether the pointer is currently dragging a page.
    private boolean dragging;
    /// Active viewport container reference for sizing calculations.
    private @Nullable Stage stage;

    /// Constructs a lazy flip view.
    private FlipViewWidget(int pageCount, ReadableIntSignal selectedIndex, IntConsumer onSelect,
                           IntFunction<? extends WidgetSource> pageBuilder) {
        if (pageCount < 0) throw new IllegalArgumentException("pageCount must be >= 0: " + pageCount);
        this.pageCount = pageCount;
        this.selectedIndex = Objects.requireNonNull(selectedIndex, "selectedIndex");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.pageBuilder = Objects.requireNonNull(pageBuilder, "pageBuilder");
        semanticRole(SemanticRole.REGION);
        semanticName("Flip view");
    }

    /// Creates a flip view from an eager list of page specs/widgets.
    public static FlipViewWidget of(List<? extends WidgetSource> pages, ReadableIntSignal selectedIndex,
                                    IntConsumer onSelect) {
        List<WidgetSource> copy = List.copyOf(Objects.requireNonNull(pages, "pages"));
        return new FlipViewWidget(copy.size(), selectedIndex, onSelect, copy::get);
    }

    /// Creates a lazy flip view realizing pages on demand.
    public static FlipViewWidget of(int pageCount, ReadableIntSignal selectedIndex, IntConsumer onSelect,
                                    IntFunction<? extends WidgetSource> pageBuilder) {
        return new FlipViewWidget(pageCount, selectedIndex, onSelect, pageBuilder);
    }

    /// Sets horizontal or vertical paging orientation.
    public FlipViewWidget orientation(ScrollAxis axis) {
        checkBeforeMount();
        orientation = Objects.requireNonNull(axis, "axis");
        return this;
    }

    /// Shows or hides floating previous/next navigation buttons.
    public FlipViewWidget showNavigationButtons(boolean show) {
        checkBeforeMount();
        showNavigationButtons = show;
        return this;
    }

    /// Shows or hides an integrated {@link PipsPagerWidget}.
    public FlipViewWidget showPipsPager(boolean show) {
        checkBeforeMount();
        showPipsPager = show;
        return this;
    }

    /// Enables or disables drag snapping.
    public FlipViewWidget dragEnabled(boolean enabled) {
        checkBeforeMount();
        dragEnabled = enabled;
        return this;
    }

    /// Enables or disables wrap-around paging at endpoints.
    public FlipViewWidget wrapAround(boolean wrap) {
        checkBeforeMount();
        wrapAround = wrap;
        return this;
    }

    /// Returns the total page count.
    public int pageCount() {
        return pageCount;
    }

    /// Returns the clamped current page index.
    public int selectedIndex() {
        return pageCount == 0 ? 0 : Math.clamp(selectedIndex.peek(), 0, pageCount - 1);
    }

    /// Moves to {@code index}, wrapping or clamping according to {@link #wrapAround}.
    public void goTo(int index) {
        if (pageCount == 0) return;
        int next = wrapAround
                ? Math.floorMod(index, pageCount)
                : Math.clamp(index, 0, pageCount - 1);
        onSelect.accept(next);
    }

    /// Advances by {@code delta} pages (`+1` next, `-1` previous).
    public void step(int delta) {
        goTo(selectedIndex() + delta);
    }

    /// Evaluates whether a drag should flip forward (`+1`), backward (`-1`), or snap back (`0`).
    static int resolveDragOutcome(float delta, float extent, float velocityPerSec) {
        float threshold = Math.max(24f, extent * 0.35f);
        float flingSpeed = 420f;
        if (delta <= -threshold || velocityPerSec <= -flingSpeed) return 1;
        if (delta >= threshold || velocityPerSec >= flingSpeed) return -1;
        return 0;
    }

    @Override
    protected Widget build(BuildContext cx) {
        var pageHost = pageCount == 0
                ? BoxWidget.create()
                : SwitchWidget.keepAlive(Signal.computed(this::selectedIndex), idx -> pageBuilder.apply(idx));
        pageHost.style(s -> s.bind(
                orientation == ScrollAxis.HORIZONTAL ? StyleKey.TRANSLATE_X : StyleKey.TRANSLATE_Y,
                () -> {
                    if (dragging && Float.isFinite(dragOrigin)) return dragCurrent - dragOrigin;
                    return dragSpring.bind(pageHost, 0f, SpringSpec.SNAPPY);
                }));

        @Nullable Widget prevBtn = null;
        @Nullable Widget nextBtn = null;
        if (showNavigationButtons && pageCount > 1) {
            prevBtn = SwitchWidget.of(Signal.computed(() -> wrapAround || selectedIndex() > 0), canGo -> {
                boolean rtl = orientation == ScrollAxis.HORIZONTAL
                        && cx.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                StandardIcon icon = orientation == ScrollAxis.HORIZONTAL
                        ? (rtl ? StandardIcon.CHEVRON_RIGHT : StandardIcon.CHEVRON_LEFT)
                        : StandardIcon.CHEVRON_UP;
                var btn = IconButtonWidget.of(icon, "Previous page", () -> step(-1))
                        .controlStyle(ControlStyle.FILL).size(ControlSize.S).disabled(!canGo);
                btn.style(s -> s.set(StyleKey.CORNER_RADII, CornerRadii.all(999f))
                        .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationSm()));
                return btn;
            });
            nextBtn = SwitchWidget.of(Signal.computed(() -> wrapAround || selectedIndex() < pageCount - 1), canGo -> {
                boolean rtl = orientation == ScrollAxis.HORIZONTAL
                        && cx.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                StandardIcon icon = orientation == ScrollAxis.HORIZONTAL
                        ? (rtl ? StandardIcon.CHEVRON_LEFT : StandardIcon.CHEVRON_RIGHT)
                        : StandardIcon.CHEVRON_DOWN;
                var btn = IconButtonWidget.of(icon, "Next page", () -> step(1))
                        .controlStyle(ControlStyle.FILL).size(ControlSize.S).disabled(!canGo);
                btn.style(s -> s.set(StyleKey.CORNER_RADII, CornerRadii.all(999f))
                        .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationSm()));
                return btn;
            });
        }

        @Nullable PipsPagerWidget pager = showPipsPager && pageCount > 1
                ? PipsPagerWidget.of(pageCount, selectedIndex, this::goTo).orientation(orientation)
                : null;

        var s = new Stage(this, pageHost, prevBtn, nextBtn, pager);
        stage = s;
        s.focusable(true);
        java.util.function.Consumer<org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent>> keyHandler = keyCx -> {
            if (keyCx.isDefaultPrevented() || keyCx.event().action() != KeyAction.DOWN) return;
            boolean horiz = orientation == ScrollAxis.HORIZONTAL;
            boolean rtl = horiz && keyCx.target().environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            PhysicalKey key = keyCx.event().physicalKey();
            if (horiz && key == PhysicalKey.RIGHT) {
                step(rtl ? -1 : 1);
                keyCx.preventDefault();
            } else if (horiz && key == PhysicalKey.LEFT) {
                step(rtl ? 1 : -1);
                keyCx.preventDefault();
            } else if (!horiz && key == PhysicalKey.DOWN) {
                step(1);
                keyCx.preventDefault();
            } else if (!horiz && key == PhysicalKey.UP) {
                step(-1);
                keyCx.preventDefault();
            } else if (key == PhysicalKey.HOME) {
                goTo(0);
                keyCx.preventDefault();
            } else if (key == PhysicalKey.END) {
                goTo(pageCount - 1);
                keyCx.preventDefault();
            }
        };
        s.onKey(EventPhase.AT_TARGET, keyHandler);
        s.onKey(EventPhase.BUBBLING, keyHandler);

        if (dragEnabled && pageCount > 1) {
            java.util.function.Consumer<org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.PointerEvent>> dragHandler = ptrCx -> {
                var e = ptrCx.event();
                if (e.button() > 1) return;
                boolean horiz = orientation == ScrollAxis.HORIZONTAL;
                float coord = horiz ? e.x() : e.y();
                switch (e.action()) {
                    case DOWN -> {
                        dragOrigin = coord;
                        dragCurrent = coord;
                        lastDragNanos = e.timestampNanos();
                        dragVelocity = 0f;
                        dragging = false;
                    }
                    case MOVE -> {
                        if (Float.isFinite(dragOrigin)) {
                            long dt = e.timestampNanos() - lastDragNanos;
                            if (dt > 0L) {
                                dragVelocity = (coord - dragCurrent) / (dt * 1e-9f);
                                lastDragNanos = e.timestampNanos();
                            }
                            dragCurrent = coord;
                            if (Math.abs(dragCurrent - dragOrigin) >= 4f) {
                                dragging = true;
                                pageHost.markDirty(DirtyDomain.PAINT);
                            }
                        }
                    }
                    case UP -> {
                        if (Float.isFinite(dragOrigin)) {
                            float delta = dragCurrent - dragOrigin;
                            float vel = dragVelocity;
                            dragOrigin = Float.NaN;
                            dragging = false;
                            @Nullable var geom = s.layoutGeometry();
                            float extent = geom == null ? 320f
                                    : (horiz ? geom.logicalBounds().width() : geom.logicalBounds().height());
                            int dir = resolveDragOutcome(delta, extent, vel);
                            boolean rtl = horiz && s.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                            if (dir != 0) step(rtl ? -dir : dir);
                            dragSpring.animateTo(pageHost, 0f, vel, SpringSpec.SNAPPY);
                            pageHost.markDirty(DirtyDomain.PAINT);
                        }
                    }
                    case CANCEL -> {
                        dragOrigin = Float.NaN;
                        dragging = false;
                        dragSpring.animateTo(pageHost, 0f, 0f, SpringSpec.SNAPPY);
                        pageHost.markDirty(DirtyDomain.PAINT);
                    }
                    default -> {}
                }
            };
            s.onPointer(EventPhase.AT_TARGET, dragHandler);
            s.onPointer(EventPhase.BUBBLING, dragHandler);
        }
        return s;
    }

    /// Clipped viewport host layering active page content, optional floating nav buttons, and optional pager.
    @NotNullByDefault
    private static final class Stage extends ContainerWidget {
        private final FlipViewWidget owner;
        private final Widget pageHost;
        private final @Nullable Widget prevBtn;
        private final @Nullable Widget nextBtn;
        private final @Nullable PipsPagerWidget pager;

        Stage(FlipViewWidget owner, Widget pageHost, @Nullable Widget prevBtn,
              @Nullable Widget nextBtn, @Nullable PipsPagerWidget pager) {
            this.owner = owner;
            this.pageHost = pageHost;
            this.prevBtn = prevBtn;
            this.nextBtn = nextBtn;
            this.pager = pager;
            var all = new ArrayList<Widget>(4);
            all.add(pageHost);
            if (prevBtn != null) all.add(prevBtn);
            if (nextBtn != null) all.add(nextBtn);
            if (pager != null) all.add(pager);
            children(all.toArray(Widget[]::new));
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override
        public boolean isViewportClipBoundary() {
            return true;
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var pm = cx.layout(pageHost, limits, false);
            float w = pm.width();
            float h = pm.height();
            cx.place(pageHost, 0f, 0f);
            boolean horiz = owner.orientation == ScrollAxis.HORIZONTAL;
            boolean rtl = horiz && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            var loose = new BoxConstraints(0f, w, 0f, h);
            if (prevBtn != null) {
                var bm = cx.layout(prevBtn, loose, false);
                float x = horiz ? (rtl ? w - bm.width() - 8f : 8f) : (w - bm.width()) * 0.5f;
                float y = horiz ? (h - bm.height()) * 0.5f : 8f;
                cx.place(prevBtn, x, y);
            }
            if (nextBtn != null) {
                var bm = cx.layout(nextBtn, loose, false);
                float x = horiz ? (rtl ? 8f : w - bm.width() - 8f) : (w - bm.width()) * 0.5f;
                float y = horiz ? (h - bm.height()) * 0.5f : h - bm.height() - 8f;
                cx.place(nextBtn, x, y);
            }
            if (pager != null) {
                var pgm = cx.layout(pager, loose, false);
                float x = horiz ? (w - pgm.width()) * 0.5f : w - pgm.width() - 8f;
                float y = horiz ? h - pgm.height() - 8f : (h - pgm.height()) * 0.5f;
                cx.place(pager, x, y);
            }
            return LayoutMetrics.of(w, h);
        }
    }
}
