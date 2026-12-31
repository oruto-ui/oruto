package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ReadableStageWidget}.
@NotNullByDefault
public final class ReadableStage extends AbstractWidgetSpec<ReadableStage> {
    /// Default readable stage maximum width.
    public static final float DEFAULT_MAX_WIDTH = 720f;

    /// Maximum content width.
    private final float maxWidth;
    /// Optional compact breakpoint width.
    private final @Nullable Float compactBreakpoint;
    /// Optional explicit compact padding toggle.
    private final @Nullable Boolean compact;
    /// Wrapped child specification.
    private final WidgetSpec child;

    /// Full immutable constructor.
    private ReadableStage(WidgetModifiers modifiers, float maxWidth, @Nullable Float compactBreakpoint,
                          @Nullable Boolean compact, WidgetSpec child) {
        super(modifiers);
        this.maxWidth = maxWidth;
        this.compactBreakpoint = compactBreakpoint;
        this.compact = compact;
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Creates a readable stage with default max width wrapping {@code child}.
    public static ReadableStage of(WidgetSpec child) {
        return new ReadableStage(WidgetModifiers.EMPTY, DEFAULT_MAX_WIDTH, null, null, child);
    }

    /// Creates a readable stage with explicit {@code maxWidth}.
    public static ReadableStage of(float maxWidth, WidgetSpec child) {
        return new ReadableStage(WidgetModifiers.EMPTY, maxWidth, null, null, child);
    }

    @Override
    protected ReadableStage withModifiers(WidgetModifiers next) {
        return new ReadableStage(next, maxWidth, compactBreakpoint, compact, child);
    }

    /// Returns a copy with updated maximum width.
    public ReadableStage maxWidth(float maxWidth) {
        return new ReadableStage(modifiers, maxWidth, compactBreakpoint, compact, child);
    }

    /// Returns a copy with updated compact breakpoint width.
    public ReadableStage compactBreakpoint(float width) {
        return new ReadableStage(modifiers, maxWidth, width, compact, child);
    }

    /// Returns a copy explicitly enabling or disabling compact padding.
    public ReadableStage compact(boolean enabled) {
        return new ReadableStage(modifiers, maxWidth, compactBreakpoint, enabled, child);
    }

    @Override
    protected Widget createWidget() {
        var stage = ReadableStageWidget.of(maxWidth, child.materialize());
        if (compactBreakpoint != null) stage.compactBreakpoint(compactBreakpoint);
        if (compact != null) stage.compact(compact);
        return stage;
    }
}
