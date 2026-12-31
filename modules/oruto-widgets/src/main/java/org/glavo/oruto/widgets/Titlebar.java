package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link TitlebarWidget}.
@NotNullByDefault
public final class Titlebar extends AbstractWidgetSpec<Titlebar> {
    /// Window title text.
    private final String title;
    /// Optional leading slot specification.
    private final @Nullable WidgetSpec leading;
    /// Optional trailing slot specification.
    private final @Nullable WidgetSpec trailing;
    /// Optional maximized state flag.
    private final @Nullable Boolean maximized;
    /// Optional minimize button action.
    private final @Nullable Runnable onMinimize;
    /// Optional maximize/restore button action.
    private final @Nullable Runnable onMaximize;
    /// Optional close button action.
    private final @Nullable Runnable onClose;
    /// Optional host titlebar capability for native drag/caption control integration.
    private final @Nullable TitlebarCapability capability;

    /// Full immutable constructor.
    private Titlebar(
            WidgetModifiers modifiers,
            String title,
            @Nullable WidgetSpec leading,
            @Nullable WidgetSpec trailing,
            @Nullable Boolean maximized,
            @Nullable Runnable onMinimize,
            @Nullable Runnable onMaximize,
            @Nullable Runnable onClose,
            @Nullable TitlebarCapability capability
    ) {
        super(modifiers);
        this.title = Objects.requireNonNull(title, "title");
        this.leading = leading;
        this.trailing = trailing;
        this.maximized = maximized;
        this.onMinimize = onMinimize;
        this.onMaximize = onMaximize;
        this.onClose = onClose;
        this.capability = capability;
    }

    /// Creates a titlebar displaying {@code title}.
    public static Titlebar of(String title) {
        return new Titlebar(WidgetModifiers.EMPTY, title, null, null, null, null, null, null, null);
    }

    @Override
    protected Titlebar withModifiers(WidgetModifiers next) {
        return new Titlebar(next, title, leading, trailing, maximized, onMinimize, onMaximize, onClose, capability);
    }

    /// Returns a copy placing {@code spec} in the leading slot.
    public Titlebar leading(@Nullable WidgetSpec spec) {
        return new Titlebar(modifiers, title, spec, trailing, maximized, onMinimize, onMaximize, onClose, capability);
    }

    /// Returns a copy placing {@code spec} in the trailing slot.
    public Titlebar trailing(@Nullable WidgetSpec spec) {
        return new Titlebar(modifiers, title, leading, spec, maximized, onMinimize, onMaximize, onClose, capability);
    }

    /// Returns a copy setting the maximized glyph state.
    public Titlebar maximized(boolean value) {
        return new Titlebar(modifiers, title, leading, trailing, value, onMinimize, onMaximize, onClose, capability);
    }

    /// Returns a copy registering the minimize action.
    public Titlebar onMinimize(Runnable action) {
        return new Titlebar(modifiers, title, leading, trailing, maximized,
                Objects.requireNonNull(action, "action"), onMaximize, onClose, capability);
    }

    /// Returns a copy registering the maximize/restore action.
    public Titlebar onMaximize(Runnable action) {
        return new Titlebar(modifiers, title, leading, trailing, maximized,
                onMinimize, Objects.requireNonNull(action, "action"), onClose, capability);
    }

    /// Returns a copy registering the close action.
    public Titlebar onClose(Runnable action) {
        return new Titlebar(modifiers, title, leading, trailing, maximized,
                onMinimize, onMaximize, Objects.requireNonNull(action, "action"), capability);
    }

    /// Returns a copy binding a host {@link TitlebarCapability}.
    public Titlebar bind(@Nullable TitlebarCapability capability) {
        return new Titlebar(modifiers, title, leading, trailing, maximized,
                onMinimize, onMaximize, onClose, capability);
    }

    @Override
    protected Widget createWidget() {
        var bar = TitlebarWidget.of(title);
        if (capability != null) bar.bind(capability);
        if (leading != null) bar.leading(leading.materialize());
        if (trailing != null) bar.trailing(trailing.materialize());
        if (maximized != null) bar.maximized(maximized);
        if (onMinimize != null) bar.onMinimize(onMinimize);
        if (onMaximize != null) bar.onMaximize(onMaximize);
        if (onClose != null) bar.onClose(onClose);
        return bar;
    }
}
