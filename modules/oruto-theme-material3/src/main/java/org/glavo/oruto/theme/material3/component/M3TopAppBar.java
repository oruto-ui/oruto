package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative Material Design 3 top app bar spec backed by {@link M3TopAppBarWidget}.
@NotNullByDefault
public final class M3TopAppBar extends AbstractWidgetSpec<M3TopAppBar> {
    /// Bar title text.
    private final String title;
    /// Optional subtitle text.
    private final @Nullable String subtitle;
    /// Optional layout style override.
    private final @Nullable M3TopAppBarStyle style;
    /// Optional leading navigation icon spec.
    private final @Nullable WidgetSpec navigationIcon;
    /// Trailing action specs.
    private final @Unmodifiable List<WidgetSpec> actions;
    /// Optional bound scroll controller.
    private final @Nullable ScrollController scrollController;
    /// Optional nested scroll behavior.
    private final @Nullable M3TopAppBarScrollBehavior scrollBehavior;

    private M3TopAppBar(WidgetModifiers modifiers, String title, @Nullable String subtitle,
                        @Nullable M3TopAppBarStyle style, @Nullable WidgetSpec navigationIcon,
                        List<WidgetSpec> actions, @Nullable ScrollController scrollController,
                        @Nullable M3TopAppBarScrollBehavior scrollBehavior) {
        super(modifiers);
        this.title = Objects.requireNonNull(title, "title");
        this.subtitle = subtitle;
        this.style = style;
        this.navigationIcon = navigationIcon;
        this.actions = List.copyOf(Objects.requireNonNull(actions, "actions"));
        this.scrollController = scrollController;
        this.scrollBehavior = scrollBehavior;
    }

    /// Creates a small Material 3 top app bar spec.
    public static M3TopAppBar of(String title) {
        return new M3TopAppBar(WidgetModifiers.EMPTY, title, null, null, null, List.of(), null, null);
    }

    /// Returns a copy selecting a bar layout style.
    public M3TopAppBar style(M3TopAppBarStyle value) {
        return new M3TopAppBar(modifiers, title, subtitle, Objects.requireNonNull(value, "value"),
                navigationIcon, actions, scrollController, scrollBehavior);
    }

    /// Returns a copy setting an optional subtitle.
    public M3TopAppBar subtitle(@Nullable String text) {
        return new M3TopAppBar(modifiers, title, text, style, navigationIcon, actions, scrollController, scrollBehavior);
    }

    /// Returns a copy setting an optional leading navigation icon.
    public M3TopAppBar navigationIcon(@Nullable WidgetSpec spec) {
        return new M3TopAppBar(modifiers, title, subtitle, style, spec, actions, scrollController, scrollBehavior);
    }

    /// Returns a copy configuring trailing actions.
    public M3TopAppBar actions(WidgetSpec... specs) {
        return new M3TopAppBar(modifiers, title, subtitle, style, navigationIcon, List.of(specs),
                scrollController, scrollBehavior);
    }

    /// Returns a copy binding a {@link ScrollController} for scroll-linked elevation tint.
    public M3TopAppBar scrollController(@Nullable ScrollController controller) {
        return new M3TopAppBar(modifiers, title, subtitle, style, navigationIcon, actions, controller, scrollBehavior);
    }

    /// Returns a copy binding an {@link M3TopAppBarScrollBehavior} for nested-scroll collapse and tint.
    public M3TopAppBar scrollBehavior(@Nullable M3TopAppBarScrollBehavior behavior) {
        return new M3TopAppBar(modifiers, title, subtitle, style, navigationIcon, actions, scrollController, behavior);
    }

    @Override
    protected M3TopAppBar withModifiers(WidgetModifiers next) {
        return new M3TopAppBar(next, title, subtitle, style, navigationIcon, actions, scrollController, scrollBehavior);
    }

    @Override
    protected Widget createWidget() {
        var bar = M3TopAppBarWidget.of(title);
        if (style != null) bar.style(style);
        if (subtitle != null) bar.subtitle(subtitle);
        if (navigationIcon != null) bar.navigationIcon(navigationIcon.materialize());
        if (!actions.isEmpty()) {
            bar.actions(actions.stream().map(WidgetSpec::materialize).toArray(Widget[]::new));
        }
        if (scrollController != null) bar.scrollController(scrollController);
        if (scrollBehavior != null) bar.scrollBehavior(scrollBehavior);
        return bar;
    }
}
