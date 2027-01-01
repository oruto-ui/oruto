package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.IntConsumer;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link PipsPagerWidget}.
@NotNullByDefault
public final class PipsPager extends AbstractWidgetSpec<PipsPager> {
    private final int staticPageCount;
    private final @Nullable ReadableIntSignal pageCountSignal;
    private final ReadableIntSignal selectedPage;
    private final IntConsumer onPageSelected;
    private final int maxVisiblePips;
    private final ScrollAxis orientation;
    private final boolean showNavigationButtons;

    private PipsPager(
            WidgetModifiers modifiers,
            int staticPageCount,
            @Nullable ReadableIntSignal pageCountSignal,
            ReadableIntSignal selectedPage,
            IntConsumer onPageSelected,
            int maxVisiblePips,
            ScrollAxis orientation,
            boolean showNavigationButtons
    ) {
        super(modifiers);
        this.staticPageCount = staticPageCount;
        this.pageCountSignal = pageCountSignal;
        this.selectedPage = selectedPage;
        this.onPageSelected = onPageSelected;
        this.maxVisiblePips = maxVisiblePips;
        this.orientation = orientation;
        this.showNavigationButtons = showNavigationButtons;
    }

    /// Creates a pager spec with a fixed page count.
    public static PipsPager of(int pageCount, ReadableIntSignal selectedPage, IntConsumer onPageSelected) {
        return new PipsPager(WidgetModifiers.EMPTY, pageCount, null,
                Objects.requireNonNull(selectedPage, "selectedPage"),
                Objects.requireNonNull(onPageSelected, "onPageSelected"),
                5, ScrollAxis.HORIZONTAL, false);
    }

    /// Creates a pager spec with a reactive page count.
    public static PipsPager of(ReadableIntSignal pageCount, ReadableIntSignal selectedPage, IntConsumer onPageSelected) {
        return new PipsPager(WidgetModifiers.EMPTY, 0,
                Objects.requireNonNull(pageCount, "pageCount"),
                Objects.requireNonNull(selectedPage, "selectedPage"),
                Objects.requireNonNull(onPageSelected, "onPageSelected"),
                5, ScrollAxis.HORIZONTAL, false);
    }

    @Override
    protected PipsPager withModifiers(WidgetModifiers next) {
        return new PipsPager(next, staticPageCount, pageCountSignal, selectedPage, onPageSelected,
                maxVisiblePips, orientation, showNavigationButtons);
    }

    /// Returns a copy setting the maximum number of simultaneously visible pips.
    public PipsPager maxVisiblePips(int count) {
        return new PipsPager(modifiers, staticPageCount, pageCountSignal, selectedPage, onPageSelected,
                count, orientation, showNavigationButtons);
    }

    /// Returns a copy setting horizontal or vertical orientation.
    public PipsPager orientation(ScrollAxis axis) {
        return new PipsPager(modifiers, staticPageCount, pageCountSignal, selectedPage, onPageSelected,
                maxVisiblePips, Objects.requireNonNull(axis, "axis"), showNavigationButtons);
    }

    /// Returns a copy showing or hiding chevron navigation buttons.
    public PipsPager showNavigationButtons(boolean show) {
        return new PipsPager(modifiers, staticPageCount, pageCountSignal, selectedPage, onPageSelected,
                maxVisiblePips, orientation, show);
    }

    @Override
    protected Widget createWidget() {
        PipsPagerWidget widget = pageCountSignal != null
                ? PipsPagerWidget.of(pageCountSignal, selectedPage, onPageSelected)
                : PipsPagerWidget.of(staticPageCount, selectedPage, onPageSelected);
        return widget.maxVisiblePips(maxVisiblePips)
                .orientation(orientation)
                .showNavigationButtons(showNavigationButtons);
    }
}
