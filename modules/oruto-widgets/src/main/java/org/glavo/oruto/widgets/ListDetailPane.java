package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link ListDetailPaneWidget}.
@NotNullByDefault
public final class ListDetailPane extends AbstractWidgetSpec<ListDetailPane> {
    /// Whether the detail pane is shown on narrow viewports.
    private final ReadableBooleanSignal showingDetail;
    /// Back navigation callback.
    private final Runnable onNavigateBack;
    /// List pane builder.
    private final Supplier<? extends WidgetSpec> listBuilder;
    /// Detail pane builder.
    private final Supplier<? extends WidgetSpec> detailBuilder;

    /// Full immutable constructor.
    private ListDetailPane(
            WidgetModifiers modifiers,
            ReadableBooleanSignal showingDetail,
            Runnable onNavigateBack,
            Supplier<? extends WidgetSpec> listBuilder,
            Supplier<? extends WidgetSpec> detailBuilder
    ) {
        super(modifiers);
        this.showingDetail = Objects.requireNonNull(showingDetail, "showingDetail");
        this.onNavigateBack = Objects.requireNonNull(onNavigateBack, "onNavigateBack");
        this.listBuilder = Objects.requireNonNull(listBuilder, "listBuilder");
        this.detailBuilder = Objects.requireNonNull(detailBuilder, "detailBuilder");
    }

    /// Creates a controlled list-detail pane.
    public static ListDetailPane controlled(
            ReadableBooleanSignal showingDetail,
            Runnable onNavigateBack,
            Supplier<? extends WidgetSpec> listBuilder,
            Supplier<? extends WidgetSpec> detailBuilder
    ) {
        return new ListDetailPane(WidgetModifiers.EMPTY, showingDetail, onNavigateBack, listBuilder, detailBuilder);
    }

    @Override
    protected ListDetailPane withModifiers(WidgetModifiers next) {
        return new ListDetailPane(next, showingDetail, onNavigateBack, listBuilder, detailBuilder);
    }

    @Override
    protected Widget createWidget() {
        return ListDetailPaneWidget.controlled(showingDetail, onNavigateBack,
                () -> listBuilder.get().materialize(),
                () -> detailBuilder.get().materialize());
    }
}
