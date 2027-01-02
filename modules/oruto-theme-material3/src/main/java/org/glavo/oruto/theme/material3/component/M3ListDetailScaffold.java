package org.glavo.oruto.theme.material3.component;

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

/// Declarative Material Design 3 Adaptive List-Detail scaffold spec backed by {@link M3ListDetailScaffoldWidget}.
@NotNullByDefault
public final class M3ListDetailScaffold extends AbstractWidgetSpec<M3ListDetailScaffold> {
    /// Factory constructing the underlying retained widget.
    private final Supplier<M3ListDetailScaffoldWidget> factory;
    /// Optional dual-pane breakpoint width.
    private final @Nullable Float breakpoint;
    /// Optional preferred list width.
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
    /// Optional system Back handling toggle.
    private final @Nullable Boolean handleSystemBack;
    /// Optional safe-area inset toggle.
    private final @Nullable Boolean safeArea;

    private M3ListDetailScaffold(WidgetModifiers modifiers,
                                 Supplier<M3ListDetailScaffoldWidget> factory,
                                 @Nullable Float breakpoint,
                                 @Nullable Float listWidth,
                                 @Nullable Float listMinWidth,
                                 @Nullable Float listMaxWidth,
                                 @Nullable Float listRatio,
                                 @Nullable Boolean resizable,
                                 @Nullable Supplier<? extends WidgetSpec> emptyDetail,
                                 @Nullable Boolean handleSystemBack,
                                 @Nullable Boolean safeArea) {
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

    /// Creates a controlled M3 List-Detail scaffold spec.
    public static M3ListDetailScaffold controlled(ReadableBooleanSignal showingDetail,
                                                  Runnable onNavigateBack,
                                                  Supplier<? extends WidgetSpec> listBuilder,
                                                  Supplier<? extends WidgetSpec> detailBuilder) {
        Objects.requireNonNull(showingDetail, "showingDetail");
        Objects.requireNonNull(onNavigateBack, "onNavigateBack");
        Objects.requireNonNull(listBuilder, "listBuilder");
        Objects.requireNonNull(detailBuilder, "detailBuilder");
        return new M3ListDetailScaffold(WidgetModifiers.EMPTY,
                () -> M3ListDetailScaffoldWidget.controlled(showingDetail, onNavigateBack,
                        () -> listBuilder.get().materialize(), () -> detailBuilder.get().materialize()),
                null, null, null, null, null, null, null, null, null);
    }

    /// Creates a selection-driven M3 List-Detail scaffold spec.
    public static <T> M3ListDetailScaffold ofSelection(ReadableSignal<@Nullable T> selection,
                                                       Consumer<@Nullable T> setSelection,
                                                       Supplier<? extends WidgetSpec> listBuilder,
                                                       Function<T, ? extends WidgetSpec> detailBuilder,
                                                       Supplier<? extends WidgetSpec> emptyDetailBuilder) {
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(setSelection, "setSelection");
        Objects.requireNonNull(listBuilder, "listBuilder");
        Objects.requireNonNull(detailBuilder, "detailBuilder");
        Objects.requireNonNull(emptyDetailBuilder, "emptyDetailBuilder");
        return new M3ListDetailScaffold(WidgetModifiers.EMPTY,
                () -> M3ListDetailScaffoldWidget.ofSelection(selection, setSelection,
                        () -> listBuilder.get().materialize(),
                        item -> detailBuilder.apply(item).materialize(),
                        () -> emptyDetailBuilder.get().materialize()),
                null, null, null, null, null, null, null, null, null);
    }

    /// Returns a copy overriding the dual-pane breakpoint width (default `840dp`).
    public M3ListDetailScaffold breakpoint(float value) {
        return new M3ListDetailScaffold(modifiers, factory, value, listWidth, listMinWidth,
                listMaxWidth, listRatio, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the preferred list pane width (default `360dp`, clamped `300..412dp`).
    public M3ListDetailScaffold listWidth(float value) {
        return new M3ListDetailScaffold(modifiers, factory, breakpoint, value, listMinWidth,
                listMaxWidth, listRatio, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the minimum list pane width (default `300dp`).
    public M3ListDetailScaffold listMinWidth(float value) {
        return new M3ListDetailScaffold(modifiers, factory, breakpoint, listWidth, value,
                listMaxWidth, listRatio, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the maximum list pane width (default `412dp`).
    public M3ListDetailScaffold listMaxWidth(float value) {
        return new M3ListDetailScaffold(modifiers, factory, breakpoint, listWidth, listMinWidth,
                value, listRatio, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the initial resizable split ratio.
    public M3ListDetailScaffold listRatio(float value) {
        return new M3ListDetailScaffold(modifiers, factory, breakpoint, listWidth, listMinWidth,
                listMaxWidth, value, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy toggling the resizable `16dp` gutter with MD3 `4x48dp` pill drag handle.
    public M3ListDetailScaffold resizable(boolean enabled) {
        return new M3ListDetailScaffold(modifiers, factory, breakpoint, listWidth, listMinWidth,
                listMaxWidth, listRatio, enabled, emptyDetail, handleSystemBack, safeArea);
    }

    /// Returns a copy configuring the wide-mode empty detail placeholder builder.
    public M3ListDetailScaffold emptyDetail(Supplier<? extends WidgetSpec> builder) {
        return new M3ListDetailScaffold(modifiers, factory, breakpoint, listWidth, listMinWidth,
                listMaxWidth, listRatio, resizable, Objects.requireNonNull(builder, "builder"),
                handleSystemBack, safeArea);
    }

    /// Returns a copy toggling system Back handling in compact detail view.
    public M3ListDetailScaffold handleSystemBack(boolean enabled) {
        return new M3ListDetailScaffold(modifiers, factory, breakpoint, listWidth, listMinWidth,
                listMaxWidth, listRatio, resizable, emptyDetail, enabled, safeArea);
    }

    /// Returns a copy toggling safe-area inset consumption.
    public M3ListDetailScaffold safeArea(boolean enabled) {
        return new M3ListDetailScaffold(modifiers, factory, breakpoint, listWidth, listMinWidth,
                listMaxWidth, listRatio, resizable, emptyDetail, handleSystemBack, enabled);
    }

    @Override
    protected M3ListDetailScaffold withModifiers(WidgetModifiers next) {
        return new M3ListDetailScaffold(next, factory, breakpoint, listWidth, listMinWidth,
                listMaxWidth, listRatio, resizable, emptyDetail, handleSystemBack, safeArea);
    }

    @Override
    protected Widget createWidget() {
        var scaffold = factory.get();
        if (breakpoint != null) scaffold.breakpoint(breakpoint);
        if (listWidth != null) scaffold.listWidth(listWidth);
        if (listMinWidth != null) scaffold.listMinWidth(listMinWidth);
        if (listMaxWidth != null) scaffold.listMaxWidth(listMaxWidth);
        if (listRatio != null) scaffold.listRatio(listRatio);
        if (resizable != null) scaffold.resizable(resizable);
        if (emptyDetail != null) scaffold.emptyDetail(() -> emptyDetail.get().materialize());
        if (handleSystemBack != null) scaffold.handleSystemBack(handleSystemBack);
        if (safeArea != null) scaffold.safeArea(safeArea);
        return scaffold;
    }
}
