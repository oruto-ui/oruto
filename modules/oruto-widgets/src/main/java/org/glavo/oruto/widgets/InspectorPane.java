package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link InspectorPaneWidget}.
@NotNullByDefault
public final class InspectorPane extends AbstractWidgetSpec<InspectorPane> {
    /// Optional controlled open signal.
    private final @Nullable ReadableBooleanSignal open;
    /// Optional open change callback.
    private final @Nullable Consumer<Boolean> onOpenChanged;
    /// Primary content builder.
    private final Supplier<? extends WidgetSpec> primaryBuilder;
    /// Inspector sidebar builder.
    private final Supplier<? extends WidgetSpec> inspectorBuilder;

    /// Full immutable constructor.
    private InspectorPane(
            WidgetModifiers modifiers,
            @Nullable ReadableBooleanSignal open,
            @Nullable Consumer<Boolean> onOpenChanged,
            Supplier<? extends WidgetSpec> primaryBuilder,
            Supplier<? extends WidgetSpec> inspectorBuilder
    ) {
        super(modifiers);
        this.open = open;
        this.onOpenChanged = onOpenChanged;
        this.primaryBuilder = Objects.requireNonNull(primaryBuilder, "primaryBuilder");
        this.inspectorBuilder = Objects.requireNonNull(inspectorBuilder, "inspectorBuilder");
    }

    /// Creates an uncontrolled inspector pane.
    public static InspectorPane of(Supplier<? extends WidgetSpec> primaryBuilder,
                                   Supplier<? extends WidgetSpec> inspectorBuilder) {
        return new InspectorPane(WidgetModifiers.EMPTY, null, null, primaryBuilder, inspectorBuilder);
    }

    /// Creates a controlled inspector pane.
    public static InspectorPane controlled(ReadableBooleanSignal open, Consumer<Boolean> onOpenChanged,
                                           Supplier<? extends WidgetSpec> primaryBuilder,
                                           Supplier<? extends WidgetSpec> inspectorBuilder) {
        return new InspectorPane(WidgetModifiers.EMPTY, Objects.requireNonNull(open, "open"),
                Objects.requireNonNull(onOpenChanged, "onOpenChanged"), primaryBuilder, inspectorBuilder);
    }

    @Override
    protected InspectorPane withModifiers(WidgetModifiers next) {
        return new InspectorPane(next, open, onOpenChanged, primaryBuilder, inspectorBuilder);
    }

    @Override
    protected Widget createWidget() {
        return open != null
                ? InspectorPaneWidget.controlled(open, Objects.requireNonNull(onOpenChanged),
                        () -> primaryBuilder.get().materialize(), () -> inspectorBuilder.get().materialize())
                : InspectorPaneWidget.of(() -> primaryBuilder.get().materialize(),
                        () -> inspectorBuilder.get().materialize());
    }
}
