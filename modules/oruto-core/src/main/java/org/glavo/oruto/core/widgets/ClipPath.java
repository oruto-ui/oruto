package org.glavo.oruto.core.widgets;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link ClipPathWidget}.
@NotNullByDefault
public final class ClipPath extends AbstractWidgetSpec<ClipPath> {
    /// Local shape builder evaluated in `(0, 0, width, height)`.
    private final Function<Rect, Path> shapeBuilder;
    /// Fill rule applied to both visual clipping and hit testing.
    private final FillRule fillRule;
    /// Whether pointer hit testing enforces the exact path silhouette.
    private final boolean clipHitTest;
    /// Clipped child specification.
    private final WidgetSpec child;

    /// Full immutable constructor.
    private ClipPath(
            WidgetModifiers modifiers,
            Function<Rect, Path> shapeBuilder,
            FillRule fillRule,
            boolean clipHitTest,
            WidgetSpec child
    ) {
        super(modifiers);
        this.shapeBuilder = Objects.requireNonNull(shapeBuilder, "shapeBuilder");
        this.fillRule = Objects.requireNonNull(fillRule, "fillRule");
        this.clipHitTest = clipHitTest;
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Creates a path clip around {@code child}.
    public static ClipPath of(Function<Rect, Path> shapeBuilder, WidgetSpec child) {
        return new ClipPath(WidgetModifiers.EMPTY, shapeBuilder, FillRule.NON_ZERO, true, child);
    }

    /// Convenience circular clip inscribed within the child's bounds.
    public static ClipPath circle(WidgetSpec child) {
        return of(ClipPaths.circle(), child);
    }

    /// Convenience oval clip inscribed within the child's bounds.
    public static ClipPath oval(WidgetSpec child) {
        return of(ClipPaths.oval(), child);
    }

    /// Convenience regular polygon clip with top-aligned starting vertex.
    public static ClipPath polygon(int sides, WidgetSpec child) {
        return of(ClipPaths.regularPolygon(sides, (float) (-Math.PI * 0.5)), child);
    }

    /// Convenience star clip with default inner radius ratio {@code 0.45f}.
    public static ClipPath star(int points, WidgetSpec child) {
        return of(ClipPaths.star(points, 0.45f, (float) (-Math.PI * 0.5)), child);
    }

    @Override
    protected ClipPath withModifiers(WidgetModifiers next) {
        return new ClipPath(next, shapeBuilder, fillRule, clipHitTest, child);
    }

    /// Returns a copy with the specified fill rule.
    public ClipPath fillRule(FillRule value) {
        return new ClipPath(modifiers, shapeBuilder, Objects.requireNonNull(value, "value"), clipHitTest, child);
    }

    /// Returns a copy controlling whether pointer hit testing enforces the path silhouette.
    public ClipPath clipHitTest(boolean enabled) {
        return new ClipPath(modifiers, shapeBuilder, fillRule, enabled, child);
    }

    @Override
    protected Widget createWidget() {
        return ClipPathWidget.of(shapeBuilder, child)
                .fillRule(fillRule)
                .clipHitTest(clipHitTest);
    }
}
