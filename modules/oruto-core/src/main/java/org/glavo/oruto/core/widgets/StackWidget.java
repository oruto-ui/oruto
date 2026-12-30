package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.PropertyKey;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleSheet;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;

/// Overlays children in document order. Offsets apply after alignment and do not affect sizing.
@NotNullByDefault
public final class StackWidget extends ContainerWidget {
    /// Child-specific translation from the aligned origin.
    private static final PropertyKey<Point> OFFSET = new PropertyKey<>();
    /// Shared alignment for all children.
    private Alignment alignment = Alignment.TOP_LEFT;

    /// Creates an empty stack.
    public StackWidget() {}

    /// Creates an empty stack.
    public static StackWidget create() {
        return new StackWidget();
    }

    /// Sets the shared physical anchor.
    public StackWidget alignment(Alignment value) {
        checkMutation();
        alignment = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Positions a child relative to the aligned origin.
    public static <T extends Widget> T offset(T child, float dx, float dy) {
        child.setProperty(OFFSET, new Point(dx, dy));
        if (child.parent() != null) child.parent().markDirty(DirtyDomain.LAYOUT);
        return child;
    }

    /// Replaces direct children in document order.
    @Override
    public StackWidget children(WidgetSource... sources) {
        super.children(sources);
        return this;
    }

    /// Installs local declarations.
    @Override
    public StackWidget style(Consumer<StyleBuilder> configurer) {
        super.style(configurer);
        return this;
    }

    /// Installs a reusable sheet.
    @Override
    public StackWidget style(StyleSheet sheet) {
        super.style(sheet);
        return this;
    }

    /// Sizes to the largest child in each dimension, forwarding the first child's baselines.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var loose = constraints.loosen();
        float w = constraints.minWidth();
        float h = constraints.minHeight();
        for (var child : children()) {
            var metrics = cx.layout(child, loose, cx.parentUsesBaseline() && child == children().getFirst());
            w = Math.max(w, metrics.width());
            h = Math.max(h, metrics.height());
        }
        float alphabetic = Float.NaN;
        float central = Float.NaN;
        for (var child : children()) {
            var metrics = cx.metrics(child);
            var offset = Objects.requireNonNullElse(child.property(OFFSET), Point.ZERO);
            float x = (w - metrics.width()) * alignment.x + offset.x();
            float y = (h - metrics.height()) * alignment.y + offset.y();
            cx.place(child, x, y);
            if (child == children().getFirst()) {
                alphabetic = y + metrics.alphabeticBaseline();
                central = x + metrics.centralBaseline();
            }
        }
        return new LayoutMetrics(w, h, alphabetic, central);
    }

    /// Overlapping children contribute only their largest extent.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        float result = 0;
        for (var child : children()) result = Math.max(result, cx.intrinsic(child));
        return result;
    }

    /// The first child's position or baseline may change.
    @Override
    public boolean exportsDynamicBaseline() {
        return !children().isEmpty();
    }
}
