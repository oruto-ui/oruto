package org.glavo.oruto.core.spec;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.ReadableStage;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ReadableStage}.
@NotNullByDefault
public final class ReadableStageSpec extends AbstractWidgetSpec<ReadableStageSpec> {
    /// Default readable stage maximum width.
    public static final float DEFAULT_MAX_WIDTH = 720f;

    /// Maximum content width.
    private final float maxWidth;
    /// Optional compact breakpoint width.
    private final @Nullable Float compactBreakpoint;
    /// Wrapped child specification.
    private final WidgetSpec child;

    /// Full immutable constructor.
    private ReadableStageSpec(WidgetModifiers modifiers, float maxWidth, @Nullable Float compactBreakpoint, WidgetSpec child) {
        super(modifiers);
        this.maxWidth = maxWidth;
        this.compactBreakpoint = compactBreakpoint;
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Creates a readable stage with default max width wrapping {@code child}.
    public static ReadableStageSpec of(WidgetSpec child) {
        return new ReadableStageSpec(WidgetModifiers.EMPTY, DEFAULT_MAX_WIDTH, null, child);
    }

    /// Creates a readable stage with explicit {@code maxWidth}.
    public static ReadableStageSpec of(float maxWidth, WidgetSpec child) {
        return new ReadableStageSpec(WidgetModifiers.EMPTY, maxWidth, null, child);
    }

    @Override
    protected ReadableStageSpec withModifiers(WidgetModifiers next) {
        return new ReadableStageSpec(next, maxWidth, compactBreakpoint, child);
    }

    /// Returns a copy with updated maximum width.
    public ReadableStageSpec maxWidth(float maxWidth) {
        return new ReadableStageSpec(modifiers, maxWidth, compactBreakpoint, child);
    }

    /// Returns a copy with updated compact breakpoint width.
    public ReadableStageSpec compactBreakpoint(float width) {
        return new ReadableStageSpec(modifiers, maxWidth, width, child);
    }

    @Override
    protected Widget createWidget() {
        var stage = ReadableStage.of(maxWidth, child.materialize());
        if (compactBreakpoint != null) stage.compactBreakpoint(compactBreakpoint);
        return stage;
    }
}
