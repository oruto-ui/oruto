package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.jetbrains.annotations.NotNullByDefault;

/// A two-axis viewport. Scroll offsets are absolute logical content coordinates, without clamping.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ScrollView extends ContainerWidget implements org.glavo.oruto.core.scene.OverlayPainter, org.glavo.oruto.core.input.HoverBoundary {
    /// Horizontal content coordinate at the viewport origin.
    private double scrollX;
    /// Vertical content coordinate at the viewport origin.
    private double scrollY;
    /// Last measured child extents for clamping interactive scroll input.
    private float contentWidth, contentHeight;
    /// Last measured viewport extents for clamping interactive scroll input.
    private float viewportWidth, viewportHeight;
    /// Whether the child width is constrained to the viewport width for vertical-only scrolling.
    private boolean fitWidth;
    /// Constrain height for horizontally scrolling columns.
    private boolean fitHeight;
    private boolean initializedRtlAnchor;
    private float previousMaxScrollX;

    /// Starts with empty content.
    public ScrollView() {
        onPointer(EventPhase.CAPTURING, bars::pointer);
        onPointer(EventPhase.AT_TARGET, bars::pointer);
        onPointer(EventPhase.AT_TARGET, this::onScroll);
        onPointer(EventPhase.BUBBLING, this::onScroll);
    }

    /// Starts at the origin of the given content.
    public ScrollView(Widget child) {
        this();
        child(child);
    }

    /// Consumes wheel and trackpad scrolling clamped to the measured content extent.
    private void onScroll(RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        if (event.action() != PointerAction.SCROLL || cx.isDefaultPrevented()) return;
        double maxX = Math.max(0d, contentWidth - viewportWidth);
        double maxY = Math.max(0d, contentHeight - viewportHeight);
        double dx = fitHeight && event.scrollDeltaX() == 0
                ? (environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL ? -1 : 1) * event.scrollDeltaY()
                : event.scrollDeltaX();
        double nextX = Math.clamp(scrollX + dx, 0d, maxX);
        double nextY = Math.clamp(scrollY + event.scrollDeltaY(), 0d, maxY);
        if (nextX != scrollX || nextY != scrollY) {
            scrollTo(nextX, nextY);
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    /// Constrains the child's width to the viewport width when enabled for vertical scrolling.
    public ScrollView fitWidth(boolean value) {
        checkMutation();
        if (fitWidth != value || value && fitHeight) {
            if (value) fitHeight = false;
            fitWidth = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Fits the content height and scrolls horizontally, including with a vertical mouse wheel.
    /// Enabling this option replaces fitWidth and vice versa.
    public ScrollView fitHeight(boolean value) {
        checkMutation();
        if (fitHeight != value || value && fitWidth) {
            if (value) fitWidth = false;
            fitHeight = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Creates a viewport for a single content subtree.
    public static ScrollView of(Widget child) {
        return new ScrollView(child);
    }

    /// Replaces the scrollable content.
    public ScrollView child(Widget child) {
        children(child);
        return this;
    }

    /// Accepts one content subtree or clears the existing one.
    @Override
    public ScrollView children(Widget... widgets) {
        if (widgets.length > 1) throw new IllegalArgumentException("Only one scroll child is supported");
        super.children(widgets);
        return this;
    }

    /// Current horizontal origin.
    public double scrollX() {
        return scrollX;
    }

    /// Current vertical origin.
    public double scrollY() {
        return scrollY;
    }

    /// Sets the position without remeasuring content.
    public ScrollView scrollTo(double x, double y) {
        checkMutation();
        if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("Nonfinite scroll");
        if (scrollX != x || scrollY != y) {
            scrollX = x;
            scrollY = y;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Moves the viewport by a logical delta.
    public ScrollView scrollBy(double dx, double dy) {
        return scrollTo(scrollX + dx, scrollY + dy);
    }

    /// Only the viewport dimensions are exported to the parent.
    @Override
    public boolean isViewportClipBoundary() {
        return true;
    }

    /// Scrolling never exports a child's baseline.
    @Override
    public boolean exportsDynamicBaseline() {
        return false;
    }

    /// Fills bounded axes and uses the requested minimum along unbounded axes.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        contentWidth = contentHeight = 0;
        var childLimits = fitWidth && Float.isFinite(constraints.maxWidth())
                ? new BoxConstraints(constraints.maxWidth(), constraints.maxWidth(), 0, Float.POSITIVE_INFINITY)
                : fitHeight && Float.isFinite(constraints.maxHeight())
                ? new BoxConstraints(0, Float.POSITIVE_INFINITY, constraints.maxHeight(), constraints.maxHeight())
                : BoxConstraints.unbounded();
        for (var child : children()) {
            var measured = cx.layout(child, childLimits, false);
            contentWidth = Math.max(contentWidth, measured.width());
            contentHeight = Math.max(contentHeight, measured.height());
            cx.place(child, 0, 0);
        }
        var size = viewport(constraints);
        viewportWidth = size.width();
        viewportHeight = size.height();
        float maxX = Math.max(0, contentWidth - viewportWidth);
        if (fitHeight && cx.writingMode() == WritingMode.VERTICAL_RL) {
            double fromRight = initializedRtlAnchor ? Math.max(0d, previousMaxScrollX - scrollX) : 0;
            scrollX = Math.clamp(maxX - fromRight, 0d, maxX);
            initializedRtlAnchor = maxX > 0;
        } else if (initializedRtlAnchor) {
            initializedRtlAnchor = false;
            scrollX = 0;
        }
        previousMaxScrollX = maxX;
        return size;
    }

    /// Clipped viewports decouple ancestor intrinsic sizing from unbounded content.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return 0;
    }

    /// A clipped viewport's own size is independent of its contents.
    static LayoutMetrics viewport(BoxConstraints constraints) {
        float width = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : constraints.minWidth();
        float height = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : constraints.minHeight();
        return LayoutMetrics.of(width, height);
    }

    /// Returns to the first column, on the right for right-to-left vertical flow.
    public ScrollView scrollToStart() {
        return scrollTo(fitHeight && environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                ? previousMaxScrollX : 0, 0);
    }


    /// Scroll chrome stays in viewport coordinates.
    private final OverlayBars bars = new OverlayBars(this, this::runtime);

    /// Changes visual and pointer availability without affecting wheel scrolling.
    public ScrollView scrollBarPolicy(ScrollBarPolicy policy) {
        checkMutation();
        bars.policy(policy);
        return this;
    }

    /// Current scrollbar visibility rule.
    public ScrollBarPolicy scrollBarPolicy() { return bars.policy; }

    /// Clears the highlight when the pointer leaves the entire viewport.
    @Override public void onHoverWithin(boolean inside) {
        if (!inside) bars.leave();
    }

    /// Paints above the translated children.
    @Override public void paintOverlay(org.glavo.oruto.scene.Canvas canvas, org.glavo.oruto.base.geometry.Rect bounds) {
        bars.paint(canvas, bounds);
    }

    /// Measured contentWidth.
    public float contentWidth() { return contentWidth; }
    /// Measured contentHeight.
    public float contentHeight() { return contentHeight; }
    /// Measured viewportWidth.
    public float viewportWidth() { return viewportWidth; }
    /// Measured viewportHeight.
    public float viewportHeight() { return viewportHeight; }
    /// Cancels any pending thumb gesture.
    @Override protected void onUnmount() { bars.reset(); }
}
