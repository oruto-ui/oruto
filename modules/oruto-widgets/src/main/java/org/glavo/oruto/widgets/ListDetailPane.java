package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link ListDetailPaneWidget}.
@NotNullByDefault
public final class ListDetailPane extends AbstractWidgetSpec<ListDetailPane> {
    /// Factory constructing the underlying retained {@link ListDetailPaneWidget}.
    private final Supplier<ListDetailPaneWidget> factory;
    /// Optional dual-pane breakpoint width.
    private final @Nullable Float breakpoint;
    /// Optional fixed list width.
    private final @Nullable Float listWidth;
    /// Optional minimum list width.
    private final @Nullable Float listMinWidth;
    /// Optional maximum list width.
    private final @Nullable Float listMaxWidth;
    /// Optional initial split ratio.
    private final @Nullable Float listRatio;
    /// Optional resizable toggle.
    private final @Nullable Boolean resizable;
    /// Optional empty detail placeholder builder.
    private final @Nullable Supplier<? extends WidgetSpec> emptyDetail;
    /// Optional Back-stack handling flag.
    private final @Nullable Boolean handleSystemBack;
    /// Optional safe-area inset toggle.
    private final @Nullable Boolean safeArea;

    /// Full immutable constructor.
    private ListDetailPane(
            WidgetModifiers modifiers,
            Supplier<ListDetailPaneWidget> factory,
            @Nullable Float breakpoint,
            @Nullable Float listWidth,
            @Nullable Float listMinWidth,
            @Nullable Float listMaxWidth,
            @Nullable Float listRatio,
            @Nullable Boolean resizable,
            @Nullable Supplier<? extends WidgetSpec> emptyDetail,
            @Nullable Boolean handleSystemBack,
            @Nullable Boolean safeArea
    ) {
        super(modifiers);
        this.factory = Objects.requireNonNull(factory, "factory");
        this.breakpoint = breakpoint;
        this.listWidth = listWidth;
        this.listMinWidth = listMinWidth;
        this.listMaxWidth = listMaxWidth;
        this.listRatio = listRatio;
        this.resizable = resizable;
        this.emptyDetail = emptyDetail;
        this.handleSystemBack = handleSystemBack;
        this.safeArea = safeArea;
    }

    /// Creates a controlled list-detail pane.
    public static ListDetailPane controlled(
            ReadableBooleanSignal showingDetail,
            Runnable onNavigateBack,
            Supplier<? extends WidgetSpec> listBuilder,
            Supplier<? extends WidgetSpec> detailBuilder
    ) {
        Objects.requireNonNull(showingDetail, "showingDetail");
        Objects.requireNonNull(onNavigateBack, "onNavigateBack");
        Objects.requireNonNull(listBuilder, "listBuilder");
        Objects.requireNonNull(detailBuilder, "detailBuilder");
        return new ListDetailPane(WidgetModifiers.EMPTY,
                () -> ListDetailPaneWidget.controlled(showingDetail, onNavigateBack,
                        () -> listBuilder.get().materialize(), () -> detailBuilder.get().materialize()),
                null, null, null, null, null, null, null, null, null);
    }

    /// Creates a selection-driven list-detail pane where null selection shows the list or placeholder.
    public static <T> ListDetailPane ofSelection(
            ReadableSignal<@Nullable T> selection,
            Consumer<@Nullable T> setSelection,
            Supplier<? extends WidgetSpec> listBuilder,
            Function<T, ? extends WidgetSpec> detailBuilder,
            Supplier<? extends WidgetSpec> emptyDetailBuilder
    ) {
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(setSelection, "setSelection");
        Objects.requireNonNull(listBuilder, "listBuilder");
        Objects.requireNonNull(detailBuilder, "detailBuilder");
        Objects.requireNonNull(emptyDetailBuilder, "emptyDetailBuilder");
        return new ListDetailPane(WidgetModifiers.EMPTY,
                () -> ListDetailPaneWidget.ofSelection(selection, setSelection,
                        () -> listBuilder.get().materialize(),
                        item -> detailBuilder.apply(item).materialize(),
                        () -> emptyDetailBuilder.get().materialize()),
                null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected ListDetailPane withModifiers(WidgetModifiers next) {
        return new ListDetailPane(next, factory, breakpoint, listWidth, listMinWidth, listMaxWidth,
                listRatio, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the width at which both panes become visible.
    public ListDetailPane breakpoint(float value) {
        return new ListDetailPane(modifiers, factory, value, listWidth, listMinWidth, listMaxWidth,
                listRatio, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the fixed list pane width.
    public ListDetailPane listWidth(float value) {
        return new ListDetailPane(modifiers, factory, breakpoint, value, listMinWidth, listMaxWidth,
                listRatio, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the minimum list pane width.
    public ListDetailPane listMinWidth(float value) {
        return new ListDetailPane(modifiers, factory, breakpoint, listWidth, value, listMaxWidth,
                listRatio, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the maximum list pane width.
    public ListDetailPane listMaxWidth(float value) {
        return new ListDetailPane(modifiers, factory, breakpoint, listWidth, listMinWidth, value,
                listRatio, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the initial resizable split ratio.
    public ListDetailPane listRatio(float value) {
        return new ListDetailPane(modifiers, factory, breakpoint, listWidth, listMinWidth, listMaxWidth,
                value, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy toggling resizable divider splitting.
    public ListDetailPane resizable(boolean enabled) {
        return new ListDetailPane(modifiers, factory, breakpoint, listWidth, listMinWidth, listMaxWidth,
                listRatio, enabled, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the wide-mode empty detail placeholder.
    public ListDetailPane emptyDetail(Supplier<? extends WidgetSpec> builder) {
        return new ListDetailPane(modifiers, factory, breakpoint, listWidth, listMinWidth, listMaxWidth,
                listRatio, resizable, Objects.requireNonNull(builder, "builder"), handleSystemBack, safeArea);
    }

    /// Returns a copy toggling system Back handling for narrow detail views.
    public ListDetailPane handleSystemBack(boolean enabled) {
        return new ListDetailPane(modifiers, factory, breakpoint, listWidth, listMinWidth, listMaxWidth,
                listRatio, resizable, emptyDetail, enabled, safeArea);
    }

    /// Returns a copy toggling automatic safe-area inset handling.
    public ListDetailPane safeArea(boolean enabled) {
        return new ListDetailPane(modifiers, factory, breakpoint, listWidth, listMinWidth, listMaxWidth,
                listRatio, resizable, emptyDetail, handleSystemBack, enabled);
    }

    @Override
    protected Widget createWidget() {
        var pane = factory.get();
        if (breakpoint != null) pane.breakpoint(breakpoint);
        if (listWidth != null) pane.listWidth(listWidth);
        if (listMinWidth != null) pane.listMinWidth(listMinWidth);
        if (listMaxWidth != null) pane.listMaxWidth(listMaxWidth);
        if (listRatio != null) pane.listRatio(listRatio);
        if (resizable != null) pane.resizable(resizable);
        if (emptyDetail != null) pane.emptyDetail(() -> emptyDetail.get().materialize());
        if (handleSystemBack != null) pane.handleSystemBack(handleSystemBack);
        if (safeArea != null) pane.safeArea(safeArea);
        return pane;
    }
}
