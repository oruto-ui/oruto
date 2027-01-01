package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative Material Design 3 Bottom App Bar specification backed by {@link M3BottomAppBarWidget}.
@NotNullByDefault
public final class M3BottomAppBar extends AbstractWidgetSpec<M3BottomAppBar> {
    /// Leading action specs.
    private final @Unmodifiable List<WidgetSpec> actions;
    /// Optional trailing FAB spec.
    private final @Nullable WidgetSpec fab;
    /// Optional scroll-hide behavior.
    private final @Nullable M3BottomAppBarScrollBehavior scrollBehavior;

    /// Constructs an immutable bottom app bar spec.
    private M3BottomAppBar(WidgetModifiers modifiers,
                           @Unmodifiable List<WidgetSpec> actions,
                           @Nullable WidgetSpec fab,
                           @Nullable M3BottomAppBarScrollBehavior scrollBehavior) {
        super(modifiers);
        this.actions = actions;
        this.fab = fab;
        this.scrollBehavior = scrollBehavior;
    }

    /// Creates an empty Material 3 Bottom App Bar spec.
    public static M3BottomAppBar create() {
        return new M3BottomAppBar(WidgetModifiers.EMPTY, List.of(), null, null);
    }

    /// Creates a Material 3 Bottom App Bar spec with the supplied leading action specs.
    public static M3BottomAppBar of(WidgetSpec... actions) {
        return new M3BottomAppBar(WidgetModifiers.EMPTY, List.of(Objects.requireNonNull(actions, "actions")),
                null, null);
    }

    /// Replaces the leading action slots.
    public M3BottomAppBar actions(WidgetSpec... values) {
        return new M3BottomAppBar(modifiers, List.of(Objects.requireNonNull(values, "values")),
                fab, scrollBehavior);
    }

    /// Replaces the leading action slots from a list.
    public M3BottomAppBar actions(List<WidgetSpec> values) {
        return new M3BottomAppBar(modifiers, List.copyOf(Objects.requireNonNull(values, "values")),
                fab, scrollBehavior);
    }

    /// Attaches an optional trailing {@link M3Fab} (vertically centered in the bar).
    public M3BottomAppBar fab(@Nullable WidgetSpec value) {
        return new M3BottomAppBar(modifiers, actions, value, scrollBehavior);
    }

    /// Attaches an optional {@link M3BottomAppBarScrollBehavior}.
    public M3BottomAppBar scrollBehavior(@Nullable M3BottomAppBarScrollBehavior value) {
        return new M3BottomAppBar(modifiers, actions, fab, value);
    }

    @Override
    protected M3BottomAppBar withModifiers(WidgetModifiers next) {
        return new M3BottomAppBar(next, actions, fab, scrollBehavior);
    }

    @Override
    protected Widget createWidget() {
        var widgets = actions.stream().map(WidgetSpec::materialize).toList();
        return M3BottomAppBarWidget.create()
                .actions(widgets)
                .fab(fab == null ? null : fab.materialize())
                .scrollBehavior(scrollBehavior);
    }
}
