package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;

/// Applies selected physical safe insets and consumes them for descendants by default.
@NotNullByDefault
public final class SafeAreaWidget extends ContainerWidget {
    /// Descendant inset scope.
    private final EnvironmentProvider scope;
    /// Enabled physical edges.
    private boolean left = true, top = true, right = true, bottom = true;
    /// Whether to consume enabled edges.
    private boolean consume = true;
    /// Minimum physical edge padding.
    private Rect floor = Rect.EMPTY;

    /// Retains a stable child scope across inset changes.
    private SafeAreaWidget(Widget child) {
        scope = new EnvironmentProvider(Environment.empty(), child);
        scope.derive(this::remaining);
        children(scope);
    }

    /// Insets one child.
    public static SafeAreaWidget of(Widget child) { return new SafeAreaWidget(child); }

    /// Only consumed edges disappear from the nested environment.
    private Environment remaining(Environment env) {
        if (!consume) return env;
        var r = env.get(Environment.SAFE_INSETS);
        return env.with(Environment.SAFE_INSETS, new Rect(left ? 0 : r.x(), top ? 0 : r.y(),
                right ? 0 : r.width(), bottom ? 0 : r.height()));
    }

    /// Applies a minimum even on edges excluded from system insets.
    private Rect padding() {
        var r = environment().get(Environment.SAFE_INSETS);
        return new Rect(Math.max(floor.x(), left ? r.x() : 0), Math.max(floor.y(), top ? r.y() : 0),
                Math.max(floor.width(), right ? r.width() : 0), Math.max(floor.height(), bottom ? r.height() : 0));
    }

    /// Includes the left inset.
    public SafeAreaWidget left(boolean enabled) {
        checkMutation();
        left = enabled;
        scope.derive(this::remaining);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Includes the top inset.
    public SafeAreaWidget top(boolean enabled) {
        checkMutation();
        top = enabled;
        scope.derive(this::remaining);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Includes the right inset.
    public SafeAreaWidget right(boolean enabled) {
        checkMutation();
        right = enabled;
        scope.derive(this::remaining);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Includes the bottom inset.
    public SafeAreaWidget bottom(boolean enabled) {
        checkMutation();
        bottom = enabled;
        scope.derive(this::remaining);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls inset consumption by this scope.
    public SafeAreaWidget consumeInsets(boolean enabled) {
        checkMutation();
        consume = enabled;
        scope.derive(this::remaining);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets a minimum padding for each physical edge.
    public SafeAreaWidget minimum(float left, float top, float right, float bottom) {
        checkMutation();
        floor = new Rect(AdaptiveLayout.extent(left), AdaptiveLayout.extent(top),
                AdaptiveLayout.extent(right), AdaptiveLayout.extent(bottom));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets all minimum edges.
    public SafeAreaWidget minimum(float all) { return minimum(all, all, all, all); }

    /// Deflates the available box once and forwards child baselines.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var p = padding();
        float dx = p.x() + p.width(), dy = p.y() + p.height();
        var m = cx.layout(scope, limits.deflate(dx, dy), cx.parentUsesBaseline());
        cx.place(scope, p.x(), p.y());
        var size = limits.constrain(new Size(m.width() + dx, m.height() + dy));
        return new LayoutMetrics(size.width(), size.height(), p.y() + m.alphabeticBaseline(), p.x() + m.centralBaseline());
    }

    /// Adds the two contributing edges.
    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float cross) {
        var p = padding();
        return cx.intrinsic(scope) + (AdaptiveLayout.inline(kind) != cx.writingMode().isVertical()
                ? p.x() + p.width() : p.y() + p.height());
    }
}
