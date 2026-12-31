package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.SuspenseListWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for a {@link SuspenseListWidget} coordinating sibling {@link Suspense} boundaries.
@NotNullByDefault
public final class SuspenseList extends AbstractWidgetSpec<SuspenseList> {
    /// Reveal order policy across sibling boundaries.
    private final SuspenseRevealOrder revealOrder;
    /// Fallback visibility policy for unrevealed sibling boundaries.
    private final SuspenseTailMode tailMode;
    /// Child subtree containing sibling {@link Suspense} boundaries.
    private final WidgetSpec child;

    /// Constructs a suspense list spec.
    private SuspenseList(WidgetModifiers modifiers, SuspenseRevealOrder revealOrder,
                         SuspenseTailMode tailMode, WidgetSpec child) {
        super(modifiers);
        this.revealOrder = Objects.requireNonNull(revealOrder, "revealOrder");
        this.tailMode = Objects.requireNonNull(tailMode, "tailMode");
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Creates a list revealing all siblings atomically once all are ready.
    public static SuspenseList together(WidgetSpec child) {
        return of(SuspenseRevealOrder.TOGETHER, child);
    }

    /// Creates a list revealing siblings strictly from first to last.
    public static SuspenseList forwards(WidgetSpec child) {
        return of(SuspenseRevealOrder.FORWARDS, child);
    }

    /// Creates a list revealing siblings strictly from last to first.
    public static SuspenseList backwards(WidgetSpec child) {
        return of(SuspenseRevealOrder.BACKWARDS, child);
    }

    /// Creates a list with an explicit {@link SuspenseRevealOrder}.
    public static SuspenseList of(SuspenseRevealOrder revealOrder, WidgetSpec child) {
        return new SuspenseList(WidgetModifiers.EMPTY, revealOrder, SuspenseTailMode.SHOWN, child);
    }

    /// Returns a copy configuring how unrevealed sibling fallbacks are displayed.
    public SuspenseList tailMode(SuspenseTailMode tailMode) {
        return new SuspenseList(modifiers, revealOrder, tailMode, child);
    }

    @Override
    protected SuspenseList withModifiers(WidgetModifiers next) {
        return new SuspenseList(next, revealOrder, tailMode, child);
    }

    @Override
    protected Widget createWidget() {
        var widget = SuspenseListWidget.of(revealOrder, child);
        if (tailMode != SuspenseTailMode.SHOWN) widget.tailMode(tailMode);
        return widget;
    }
}
