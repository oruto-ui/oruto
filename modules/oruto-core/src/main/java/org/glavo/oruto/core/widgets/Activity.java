package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for a hibernating {@link ActivityWidget} subtree.
@NotNullByDefault
public final class Activity extends AbstractWidgetSpec<Activity> {
    /// Optional fixed mode when not driven reactively.
    private final @Nullable ActivityMode staticMode;
    /// Optional reactive mode signal.
    private final @Nullable ReadableSignal<ActivityMode> modeSignal;
    /// Optional reactive boolean visibility signal.
    private final @Nullable ReadableBooleanSignal visibleSignal;
    /// Retained child specification.
    private final WidgetSpec child;
    /// Whether focus is restored when returning to {@link ActivityMode#VISIBLE}.
    private final boolean restoreFocus;

    /// Constructs an immutable activity spec.
    private Activity(WidgetModifiers modifiers,
                     @Nullable ActivityMode staticMode,
                     @Nullable ReadableSignal<ActivityMode> modeSignal,
                     @Nullable ReadableBooleanSignal visibleSignal,
                     WidgetSpec child,
                     boolean restoreFocus) {
        super(modifiers);
        this.staticMode = staticMode;
        this.modeSignal = modeSignal;
        this.visibleSignal = visibleSignal;
        this.child = Objects.requireNonNull(child, "child");
        this.restoreFocus = restoreFocus;
    }

    /// Creates an activity spec with a fixed initial {@link ActivityMode}.
    public static Activity of(ActivityMode mode, WidgetSpec child) {
        return new Activity(WidgetModifiers.EMPTY, Objects.requireNonNull(mode, "mode"),
                null, null, child, true);
    }

    /// Creates an activity spec driven reactively by {@code mode}.
    public static Activity of(ReadableSignal<ActivityMode> mode, WidgetSpec child) {
        return new Activity(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(mode, "mode"), null, child, true);
    }

    /// Creates an activity spec visible whenever {@code visible} is {@code true}.
    public static Activity visible(ReadableBooleanSignal visible, WidgetSpec child) {
        return new Activity(WidgetModifiers.EMPTY, null,
                null, Objects.requireNonNull(visible, "visible"), child, true);
    }

    /// Returns a copy configuring whether focus is restored on returning to {@link ActivityMode#VISIBLE}.
    public Activity restoreFocus(boolean enabled) {
        return new Activity(modifiers, staticMode, modeSignal, visibleSignal, child, enabled);
    }

    @Override
    protected Activity withModifiers(WidgetModifiers next) {
        return new Activity(next, staticMode, modeSignal, visibleSignal, child, restoreFocus);
    }

    @Override
    protected Widget createWidget() {
        ActivityWidget widget = modeSignal != null
                ? ActivityWidget.of(modeSignal, child.materialize())
                : visibleSignal != null
                ? ActivityWidget.visible(visibleSignal, child.materialize())
                : ActivityWidget.of(Objects.requireNonNull(staticMode), child.materialize());
        if (!restoreFocus) widget.restoreFocus(false);
        return widget;
    }
}
