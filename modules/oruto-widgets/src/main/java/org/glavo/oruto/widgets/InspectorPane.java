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
    /// Optional logical edge (`START` or `END`).
    private final @Nullable DrawerSide side;
    /// Optional docking width threshold.
    private final @Nullable Float breakpoint;
    /// Optional fixed width.
    private final @Nullable Float inspectorWidth;
    /// Optional minimum docked width.
    private final @Nullable Float inspectorMinWidth;
    /// Optional maximum docked width.
    private final @Nullable Float inspectorMaxWidth;
    /// Optional initial split ratio.
    private final @Nullable Float inspectorRatio;
    /// Optional resizable toggle.
    private final @Nullable Boolean resizable;
    /// Optional compact presentation mode.
    private final @Nullable InspectorCompactPresentation compactPresentation;
    /// Optional compact bottom-sheet height.
    private final @Nullable Float compactSheetHeight;
    /// Optional compact panel title.
    private final @Nullable String title;
    /// Optional Back-stack handling flag.
    private final @Nullable Boolean handleSystemBack;
    /// Optional safe-area inset consumption flag.
    private final @Nullable Boolean safeArea;

    /// Full immutable constructor.
    private InspectorPane(
            WidgetModifiers modifiers,
            @Nullable ReadableBooleanSignal open,
            @Nullable Consumer<Boolean> onOpenChanged,
            Supplier<? extends WidgetSpec> primaryBuilder,
            Supplier<? extends WidgetSpec> inspectorBuilder,
            @Nullable DrawerSide side,
            @Nullable Float breakpoint,
            @Nullable Float inspectorWidth,
            @Nullable Float inspectorMinWidth,
            @Nullable Float inspectorMaxWidth,
            @Nullable Float inspectorRatio,
            @Nullable Boolean resizable,
            @Nullable InspectorCompactPresentation compactPresentation,
            @Nullable Float compactSheetHeight,
            @Nullable String title,
            @Nullable Boolean handleSystemBack,
            @Nullable Boolean safeArea
    ) {
        super(modifiers);
        this.open = open;
        this.onOpenChanged = onOpenChanged;
        this.primaryBuilder = Objects.requireNonNull(primaryBuilder, "primaryBuilder");
        this.inspectorBuilder = Objects.requireNonNull(inspectorBuilder, "inspectorBuilder");
        this.side = side;
        this.breakpoint = breakpoint;
        this.inspectorWidth = inspectorWidth;
        this.inspectorMinWidth = inspectorMinWidth;
        this.inspectorMaxWidth = inspectorMaxWidth;
        this.inspectorRatio = inspectorRatio;
        this.resizable = resizable;
        this.compactPresentation = compactPresentation;
        this.compactSheetHeight = compactSheetHeight;
        this.title = title;
        this.handleSystemBack = handleSystemBack;
        this.safeArea = safeArea;
    }

    /// Creates an uncontrolled inspector pane.
    public static InspectorPane of(Supplier<? extends WidgetSpec> primaryBuilder,
                                   Supplier<? extends WidgetSpec> inspectorBuilder) {
        return new InspectorPane(WidgetModifiers.EMPTY, null, null, primaryBuilder, inspectorBuilder,
                null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled inspector pane.
    public static InspectorPane controlled(ReadableBooleanSignal open, Consumer<Boolean> onOpenChanged,
                                           Supplier<? extends WidgetSpec> primaryBuilder,
                                           Supplier<? extends WidgetSpec> inspectorBuilder) {
        return new InspectorPane(WidgetModifiers.EMPTY, Objects.requireNonNull(open, "open"),
                Objects.requireNonNull(onOpenChanged, "onOpenChanged"), primaryBuilder, inspectorBuilder,
                null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected InspectorPane withModifiers(WidgetModifiers next) {
        return new InspectorPane(next, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, inspectorWidth, inspectorMinWidth, inspectorMaxWidth, inspectorRatio,
                resizable, compactPresentation, compactSheetHeight, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the docking edge (`START` or `END`).
    public InspectorPane side(DrawerSide side) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                Objects.requireNonNull(side, "side"), breakpoint, inspectorWidth, inspectorMinWidth,
                inspectorMaxWidth, inspectorRatio, resizable, compactPresentation, compactSheetHeight,
                title, handleSystemBack, safeArea);
    }

    /// Returns a copy overriding the docking width threshold.
    public InspectorPane breakpoint(float value) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, value, inspectorWidth, inspectorMinWidth, inspectorMaxWidth, inspectorRatio,
                resizable, compactPresentation, compactSheetHeight, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the fixed inspector width.
    public InspectorPane inspectorWidth(float value) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, value, inspectorMinWidth, inspectorMaxWidth, inspectorRatio,
                resizable, compactPresentation, compactSheetHeight, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the minimum docked width.
    public InspectorPane inspectorMinWidth(float value) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, inspectorWidth, value, inspectorMaxWidth, inspectorRatio,
                resizable, compactPresentation, compactSheetHeight, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the maximum docked width.
    public InspectorPane inspectorMaxWidth(float value) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, inspectorWidth, inspectorMinWidth, value, inspectorRatio,
                resizable, compactPresentation, compactSheetHeight, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the initial resizable split ratio.
    public InspectorPane inspectorRatio(float value) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, inspectorWidth, inspectorMinWidth, inspectorMaxWidth, value,
                resizable, compactPresentation, compactSheetHeight, title, handleSystemBack, safeArea);
    }

    /// Returns a copy toggling resizable splitting.
    public InspectorPane resizable(boolean enabled) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, inspectorWidth, inspectorMinWidth, inspectorMaxWidth, inspectorRatio,
                enabled, compactPresentation, compactSheetHeight, title, handleSystemBack, safeArea);
    }

    /// Returns a copy choosing compact presentation mode.
    public InspectorPane compactPresentation(InspectorCompactPresentation presentation) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, inspectorWidth, inspectorMinWidth, inspectorMaxWidth, inspectorRatio,
                resizable, Objects.requireNonNull(presentation, "presentation"), compactSheetHeight,
                title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting compact bottom-sheet height.
    public InspectorPane compactSheetHeight(float value) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, inspectorWidth, inspectorMinWidth, inspectorMaxWidth, inspectorRatio,
                resizable, compactPresentation, value, title, handleSystemBack, safeArea);
    }

    /// Returns a copy setting the compact drawer/sheet title.
    public InspectorPane title(String title) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, inspectorWidth, inspectorMinWidth, inspectorMaxWidth, inspectorRatio,
                resizable, compactPresentation, compactSheetHeight,
                Objects.requireNonNull(title, "title"), handleSystemBack, safeArea);
    }

    /// Returns a copy toggling system Back dismissal for compact inspectors.
    public InspectorPane handleSystemBack(boolean enabled) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, inspectorWidth, inspectorMinWidth, inspectorMaxWidth, inspectorRatio,
                resizable, compactPresentation, compactSheetHeight, title, enabled, safeArea);
    }

    /// Returns a copy toggling safe-area inset consumption.
    public InspectorPane safeArea(boolean enabled) {
        return new InspectorPane(modifiers, open, onOpenChanged, primaryBuilder, inspectorBuilder,
                side, breakpoint, inspectorWidth, inspectorMinWidth, inspectorMaxWidth, inspectorRatio,
                resizable, compactPresentation, compactSheetHeight, title, handleSystemBack, enabled);
    }

    @Override
    protected Widget createWidget() {
        var pane = open != null
                ? InspectorPaneWidget.controlled(open, Objects.requireNonNull(onOpenChanged),
                        () -> primaryBuilder.get().materialize(), () -> inspectorBuilder.get().materialize())
                : InspectorPaneWidget.of(() -> primaryBuilder.get().materialize(),
                        () -> inspectorBuilder.get().materialize());
        if (side != null) pane.side(side);
        if (breakpoint != null) pane.breakpoint(breakpoint);
        if (inspectorWidth != null) pane.inspectorWidth(inspectorWidth);
        if (inspectorMinWidth != null) pane.inspectorMinWidth(inspectorMinWidth);
        if (inspectorMaxWidth != null) pane.inspectorMaxWidth(inspectorMaxWidth);
        if (inspectorRatio != null) pane.inspectorRatio(inspectorRatio);
        if (resizable != null) pane.resizable(resizable);
        if (compactPresentation != null) pane.compactPresentation(compactPresentation);
        if (compactSheetHeight != null) pane.compactSheetHeight(compactSheetHeight);
        if (title != null) pane.title(title);
        if (handleSystemBack != null) pane.handleSystemBack(handleSystemBack);
        if (safeArea != null) pane.safeArea(safeArea);
        return pane;
    }
}
