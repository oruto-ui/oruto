package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.InspectorCompactPresentation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 Adaptive Supporting Pane scaffold spec backed by {@link M3SupportingPaneScaffoldWidget}.
@NotNullByDefault
public final class M3SupportingPaneScaffold extends AbstractWidgetSpec<M3SupportingPaneScaffold> {
    /// Optional controlled open signal.
    private final @Nullable ReadableBooleanSignal open;
    /// Optional open change callback.
    private final @Nullable Consumer<Boolean> onOpenChange;
    /// Primary content builder.
    private final Supplier<? extends WidgetSpec> mainBuilder;
    /// Supporting pane content builder.
    private final Supplier<? extends WidgetSpec> supportingBuilder;
    /// Optional docking breakpoint width.
    private final @Nullable Float breakpoint;
    /// Optional preferred supporting pane width.
    private final @Nullable Float supportingWidth;
    /// Optional minimum supporting pane width.
    private final @Nullable Float supportingMinWidth;
    /// Optional maximum supporting pane width.
    private final @Nullable Float supportingMaxWidth;
    /// Optional initial split ratio.
    private final @Nullable Float supportingRatio;
    /// Optional resizable toggle.
    private final @Nullable Boolean resizable;
    /// Optional compact presentation mode.
    private final @Nullable InspectorCompactPresentation compactPresentation;
    /// Optional docking edge.
    private final @Nullable DrawerSide side;
    /// Optional compact sheet title.
    private final @Nullable String title;
    /// Optional system Back handling toggle.
    private final @Nullable Boolean handleSystemBack;
    /// Optional safe-area inset toggle.
    private final @Nullable Boolean safeArea;

    private M3SupportingPaneScaffold(WidgetModifiers modifiers,
                                     @Nullable ReadableBooleanSignal open,
                                     @Nullable Consumer<Boolean> onOpenChange,
                                     Supplier<? extends WidgetSpec> mainBuilder,
                                     Supplier<? extends WidgetSpec> supportingBuilder,
                                     @Nullable Float breakpoint,
                                     @Nullable Float supportingWidth,
                                     @Nullable Float supportingMinWidth,
                                     @Nullable Float supportingMaxWidth,
                                     @Nullable Float supportingRatio,
                                     @Nullable Boolean resizable,
                                     @Nullable InspectorCompactPresentation compactPresentation,
                                     @Nullable DrawerSide side,
                                     @Nullable String title,
                                     @Nullable Boolean handleSystemBack,
                                     @Nullable Boolean safeArea) {
        super(modifiers);
        this.open = open;
        this.onOpenChange = onOpenChange;
        this.mainBuilder = Objects.requireNonNull(mainBuilder, "mainBuilder");
        this.supportingBuilder = Objects.requireNonNull(supportingBuilder, "supportingBuilder");
        this.breakpoint = breakpoint;
        this.supportingWidth = supportingWidth;
        this.supportingMinWidth = supportingMinWidth;
        this.supportingMaxWidth = supportingMaxWidth;
        this.supportingRatio = supportingRatio;
        this.resizable = resizable;
        this.compactPresentation = compactPresentation;
        this.side = side;
        this.title = title;
        this.handleSystemBack = handleSystemBack;
        this.safeArea = safeArea;
    }

    /// Creates an uncontrolled M3 Supporting Pane scaffold spec initially closed.
    public static M3SupportingPaneScaffold of(Supplier<? extends WidgetSpec> mainBuilder,
                                              Supplier<? extends WidgetSpec> supportingBuilder) {
        return new M3SupportingPaneScaffold(WidgetModifiers.EMPTY, null, null,
                mainBuilder, supportingBuilder, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled M3 Supporting Pane scaffold spec.
    public static M3SupportingPaneScaffold controlled(ReadableBooleanSignal open,
                                                      Consumer<Boolean> onOpenChange,
                                                      Supplier<? extends WidgetSpec> mainBuilder,
                                                      Supplier<? extends WidgetSpec> supportingBuilder) {
        return new M3SupportingPaneScaffold(WidgetModifiers.EMPTY,
                Objects.requireNonNull(open, "open"),
                Objects.requireNonNull(onOpenChange, "onOpenChange"),
                mainBuilder, supportingBuilder, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Returns a copy overriding the docking breakpoint width (default `840dp`).
    public M3SupportingPaneScaffold breakpoint(float value) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                value, supportingWidth, supportingMinWidth, supportingMaxWidth, supportingRatio, resizable,
                compactPresentation, side, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the preferred supporting pane width (default `360dp`, clamped `300..412dp`).
    public M3SupportingPaneScaffold supportingWidth(float value) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, value, supportingMinWidth, supportingMaxWidth, supportingRatio, resizable,
                compactPresentation, side, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the minimum supporting pane width (default `300dp`).
    public M3SupportingPaneScaffold supportingMinWidth(float value) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, supportingWidth, value, supportingMaxWidth, supportingRatio, resizable,
                compactPresentation, side, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the maximum supporting pane width (default `412dp`).
    public M3SupportingPaneScaffold supportingMaxWidth(float value) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, supportingWidth, supportingMinWidth, value, supportingRatio, resizable,
                compactPresentation, side, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the initial split ratio when resizable.
    public M3SupportingPaneScaffold supportingRatio(float value) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, supportingWidth, supportingMinWidth, supportingMaxWidth, value, resizable,
                compactPresentation, side, title, handleSystemBack, safeArea);
    }

    /// Returns a copy toggling the resizable `16dp` gutter with MD3 `4x48dp` pill drag handle.
    public M3SupportingPaneScaffold resizable(boolean enabled) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, supportingWidth, supportingMinWidth, supportingMaxWidth, supportingRatio, enabled,
                compactPresentation, side, title, handleSystemBack, safeArea);
    }

    /// Returns a copy choosing compact/medium sheet adaptation (`DRAWER` for `M3SideSheet`, `BOTTOM_SHEET` for `M3BottomSheet`).
    public M3SupportingPaneScaffold compactPresentation(InspectorCompactPresentation presentation) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, supportingWidth, supportingMinWidth, supportingMaxWidth, supportingRatio, resizable,
                Objects.requireNonNull(presentation, "presentation"), side, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the logical docking edge (`START` or `END`).
    public M3SupportingPaneScaffold side(DrawerSide value) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, supportingWidth, supportingMinWidth, supportingMaxWidth, supportingRatio, resizable,
                compactPresentation, Objects.requireNonNull(value, "value"), title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the compact side sheet title.
    public M3SupportingPaneScaffold title(String value) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, supportingWidth, supportingMinWidth, supportingMaxWidth, supportingRatio, resizable,
                compactPresentation, side, Objects.requireNonNull(value, "value"), handleSystemBack, safeArea);
    }

    /// Returns a copy toggling system Back dismissal for compact sheet presentations.
    public M3SupportingPaneScaffold handleSystemBack(boolean enabled) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, supportingWidth, supportingMinWidth, supportingMaxWidth, supportingRatio, resizable,
                compactPresentation, side, title, enabled, safeArea);
    }

    /// Returns a copy toggling safe-area inset consumption.
    public M3SupportingPaneScaffold safeArea(boolean enabled) {
        return new M3SupportingPaneScaffold(modifiers, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, supportingWidth, supportingMinWidth, supportingMaxWidth, supportingRatio, resizable,
                compactPresentation, side, title, handleSystemBack, enabled);
    }

    @Override
    protected M3SupportingPaneScaffold withModifiers(WidgetModifiers next) {
        return new M3SupportingPaneScaffold(next, open, onOpenChange, mainBuilder, supportingBuilder,
                breakpoint, supportingWidth, supportingMinWidth, supportingMaxWidth, supportingRatio, resizable,
                compactPresentation, side, title, handleSystemBack, safeArea);
    }

    @Override
    protected Widget createWidget() {
        var scaffold = open != null
                ? M3SupportingPaneScaffoldWidget.controlled(open, Objects.requireNonNull(onOpenChange),
                        () -> mainBuilder.get().materialize(), () -> supportingBuilder.get().materialize())
                : M3SupportingPaneScaffoldWidget.of(() -> mainBuilder.get().materialize(),
                        () -> supportingBuilder.get().materialize());
        if (breakpoint != null) scaffold.breakpoint(breakpoint);
        if (supportingWidth != null) scaffold.supportingWidth(supportingWidth);
        if (supportingMinWidth != null) scaffold.supportingMinWidth(supportingMinWidth);
        if (supportingMaxWidth != null) scaffold.supportingMaxWidth(supportingMaxWidth);
        if (supportingRatio != null) scaffold.supportingRatio(supportingRatio);
        if (resizable != null) scaffold.resizable(resizable);
        if (compactPresentation != null) scaffold.compactPresentation(compactPresentation);
        if (side != null) scaffold.side(side);
        if (title != null) scaffold.title(title);
        if (handleSystemBack != null) scaffold.handleSystemBack(handleSystemBack);
        if (safeArea != null) scaffold.safeArea(safeArea);
        return scaffold;
    }
}
