package cloud.oruto.core.widgets;

import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.component.ContainerWidget;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import org.jetbrains.annotations.NotNullByDefault;

/// A two-axis viewport. Scroll offsets are absolute logical content coordinates, without clamping.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ScrollView extends ContainerWidget {
    /// Horizontal content coordinate at the viewport origin.
    private double scrollX;
    /// Vertical content coordinate at the viewport origin.
    private double scrollY;

    /// Starts with empty content.
    public ScrollView() {}

    /// Starts at the origin of the given content.
    public ScrollView(Widget child) {
        child(child);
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
        for (var child : children()) {
            cx.layout(child, BoxConstraints.unbounded(), false);
            cx.place(child, 0, 0);
        }
        return viewport(constraints);
    }

    /// A clipped viewport's own size is independent of its contents.
    static LayoutMetrics viewport(BoxConstraints constraints) {
        float width = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : constraints.minWidth();
        float height = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : constraints.minHeight();
        return LayoutMetrics.of(width, height);
    }
}
