package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link FlipViewWidget}.
@NotNullByDefault
public final class FlipView extends AbstractWidgetSpec<FlipView> {
    private final int pageCount;
    private final ReadableIntSignal selectedIndex;
    private final IntConsumer onSelect;
    private final IntFunction<? extends WidgetSpec> pageBuilder;
    private final ScrollAxis orientation;
    private final boolean showNavigationButtons;
    private final boolean showPipsPager;
    private final boolean dragEnabled;
    private final boolean wrapAround;

    private FlipView(
            WidgetModifiers modifiers,
            int pageCount,
            ReadableIntSignal selectedIndex,
            IntConsumer onSelect,
            IntFunction<? extends WidgetSpec> pageBuilder,
            ScrollAxis orientation,
            boolean showNavigationButtons,
            boolean showPipsPager,
            boolean dragEnabled,
            boolean wrapAround
    ) {
        super(modifiers);
        this.pageCount = pageCount;
        this.selectedIndex = selectedIndex;
        this.onSelect = onSelect;
        this.pageBuilder = pageBuilder;
        this.orientation = orientation;
        this.showNavigationButtons = showNavigationButtons;
        this.showPipsPager = showPipsPager;
        this.dragEnabled = dragEnabled;
        this.wrapAround = wrapAround;
    }

    /// Creates a flip view spec from an immutable list of page specs.
    public static FlipView of(List<? extends WidgetSpec> pages, ReadableIntSignal selectedIndex, IntConsumer onSelect) {
        List<WidgetSpec> copy = List.copyOf(Objects.requireNonNull(pages, "pages"));
        return new FlipView(WidgetModifiers.EMPTY, copy.size(),
                Objects.requireNonNull(selectedIndex, "selectedIndex"),
                Objects.requireNonNull(onSelect, "onSelect"),
                copy::get, ScrollAxis.HORIZONTAL, true, false, true, false);
    }

    /// Creates a lazy flip view spec realizing pages on demand.
    public static FlipView of(int pageCount, ReadableIntSignal selectedIndex, IntConsumer onSelect,
                              IntFunction<? extends WidgetSpec> pageBuilder) {
        return new FlipView(WidgetModifiers.EMPTY, pageCount,
                Objects.requireNonNull(selectedIndex, "selectedIndex"),
                Objects.requireNonNull(onSelect, "onSelect"),
                Objects.requireNonNull(pageBuilder, "pageBuilder"),
                ScrollAxis.HORIZONTAL, true, false, true, false);
    }

    @Override
    protected FlipView withModifiers(WidgetModifiers next) {
        return new FlipView(next, pageCount, selectedIndex, onSelect, pageBuilder,
                orientation, showNavigationButtons, showPipsPager, dragEnabled, wrapAround);
    }

    /// Returns a copy setting horizontal or vertical paging orientation.
    public FlipView orientation(ScrollAxis axis) {
        return new FlipView(modifiers, pageCount, selectedIndex, onSelect, pageBuilder,
                Objects.requireNonNull(axis, "axis"), showNavigationButtons, showPipsPager, dragEnabled, wrapAround);
    }

    /// Returns a copy showing or hiding floating previous/next buttons.
    public FlipView showNavigationButtons(boolean show) {
        return new FlipView(modifiers, pageCount, selectedIndex, onSelect, pageBuilder,
                orientation, show, showPipsPager, dragEnabled, wrapAround);
    }

    /// Returns a copy showing or hiding the integrated {@link PipsPager}.
    public FlipView showPipsPager(boolean show) {
        return new FlipView(modifiers, pageCount, selectedIndex, onSelect, pageBuilder,
                orientation, showNavigationButtons, show, dragEnabled, wrapAround);
    }

    /// Returns a copy enabling or disabling drag snapping.
    public FlipView dragEnabled(boolean enabled) {
        return new FlipView(modifiers, pageCount, selectedIndex, onSelect, pageBuilder,
                orientation, showNavigationButtons, showPipsPager, enabled, wrapAround);
    }

    /// Returns a copy enabling or disabling endpoint wrap-around.
    public FlipView wrapAround(boolean wrap) {
        return new FlipView(modifiers, pageCount, selectedIndex, onSelect, pageBuilder,
                orientation, showNavigationButtons, showPipsPager, dragEnabled, wrap);
    }

    @Override
    protected Widget createWidget() {
        return FlipViewWidget.of(pageCount, selectedIndex, onSelect, pageBuilder)
                .orientation(orientation)
                .showNavigationButtons(showNavigationButtons)
                .showPipsPager(showPipsPager)
                .dragEnabled(dragEnabled)
                .wrapAround(wrapAround);
    }
}
