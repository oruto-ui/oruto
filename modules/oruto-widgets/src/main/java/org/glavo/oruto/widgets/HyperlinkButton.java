package org.glavo.oruto.widgets;

import java.net.URI;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link HyperlinkButtonWidget}.
@NotNullByDefault
public final class HyperlinkButton extends AbstractWidgetSpec<HyperlinkButton> {
    /// Visible label or accessible name when using custom content.
    private final String label;
    /// Optional external URI opened when no custom click handler is supplied.
    private final @Nullable URI uri;
    /// Optional click handler overriding URI launch.
    private final @Nullable Runnable onClick;
    /// Optional custom non-interactive content spec.
    private final @Nullable WidgetSpec content;
    /// Optional density-relative size tier.
    private final @Nullable ControlSize size;
    /// Optional leading icon.
    private final @Nullable StandardIcon leadingIcon;
    /// Optional trailing icon.
    private final @Nullable StandardIcon trailingIcon;
    /// Optional static visited flag.
    private final @Nullable Boolean visited;
    /// Optional reactive visited signal.
    private final @Nullable ReadableBooleanSignal visitedSignal;
    /// Optional hover-only underline preference.
    private final @Nullable Boolean underlineOnHoverOnly;

    /// Full immutable constructor.
    private HyperlinkButton(
            WidgetModifiers modifiers,
            String label,
            @Nullable URI uri,
            @Nullable Runnable onClick,
            @Nullable WidgetSpec content,
            @Nullable ControlSize size,
            @Nullable StandardIcon leadingIcon,
            @Nullable StandardIcon trailingIcon,
            @Nullable Boolean visited,
            @Nullable ReadableBooleanSignal visitedSignal,
            @Nullable Boolean underlineOnHoverOnly
    ) {
        super(modifiers);
        this.label = label;
        this.uri = uri;
        this.onClick = onClick;
        this.content = content;
        this.size = size;
        this.leadingIcon = leadingIcon;
        this.trailingIcon = trailingIcon;
        this.visited = visited;
        this.visitedSignal = visitedSignal;
        this.underlineOnHoverOnly = underlineOnHoverOnly;
    }

    /// Creates a hyperlink spec targeting an external {@link URI}.
    public static HyperlinkButton of(String label, URI uri) {
        return new HyperlinkButton(WidgetModifiers.EMPTY, Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(uri, "uri"), null, null, null, null, null, null, null, null);
    }

    /// Creates a hyperlink spec invoking a custom click handler.
    public static HyperlinkButton of(String label, Runnable onClick) {
        return new HyperlinkButton(WidgetModifiers.EMPTY, Objects.requireNonNull(label, "label"),
                null, Objects.requireNonNull(onClick, "onClick"), null, null, null, null, null, null, null);
    }

    /// Creates a hybrid hyperlink spec hosting custom non-interactive content.
    public static HyperlinkButton of(WidgetSpec content, Runnable onClick) {
        return of("", content, onClick);
    }

    /// Creates a hybrid hyperlink spec with an explicit accessible name and click handler.
    public static HyperlinkButton of(String accessibleName, WidgetSpec content, Runnable onClick) {
        return new HyperlinkButton(WidgetModifiers.EMPTY, Objects.requireNonNull(accessibleName, "accessibleName"),
                null, Objects.requireNonNull(onClick, "onClick"), Objects.requireNonNull(content, "content"),
                null, null, null, null, null, null);
    }

    /// Creates a hybrid hyperlink spec with an explicit accessible name and external {@link URI}.
    public static HyperlinkButton of(String accessibleName, WidgetSpec content, URI uri) {
        return new HyperlinkButton(WidgetModifiers.EMPTY, Objects.requireNonNull(accessibleName, "accessibleName"),
                Objects.requireNonNull(uri, "uri"), null, Objects.requireNonNull(content, "content"),
                null, null, null, null, null, null);
    }

    @Override
    protected HyperlinkButton withModifiers(WidgetModifiers next) {
        return new HyperlinkButton(next, label, uri, onClick, content, size, leadingIcon, trailingIcon,
                visited, visitedSignal, underlineOnHoverOnly);
    }

    /// Returns a copy with control size.
    public HyperlinkButton size(ControlSize size) {
        return new HyperlinkButton(modifiers, label, uri, onClick, content, Objects.requireNonNull(size, "size"),
                leadingIcon, trailingIcon, visited, visitedSignal, underlineOnHoverOnly);
    }

    /// Returns a copy with an optional leading icon.
    public HyperlinkButton leadingIcon(@Nullable StandardIcon icon) {
        return new HyperlinkButton(modifiers, label, uri, onClick, content, size, icon, trailingIcon,
                visited, visitedSignal, underlineOnHoverOnly);
    }

    /// Returns a copy with an optional trailing icon.
    public HyperlinkButton trailingIcon(@Nullable StandardIcon icon) {
        return new HyperlinkButton(modifiers, label, uri, onClick, content, size, leadingIcon, icon,
                visited, visitedSignal, underlineOnHoverOnly);
    }

    /// Returns a copy with static visited styling.
    public HyperlinkButton visited(boolean value) {
        return new HyperlinkButton(modifiers, label, uri, onClick, content, size, leadingIcon, trailingIcon,
                value, null, underlineOnHoverOnly);
    }

    /// Returns a copy bound to a reactive visited signal.
    public HyperlinkButton visited(ReadableBooleanSignal signal) {
        return new HyperlinkButton(modifiers, label, uri, onClick, content, size, leadingIcon, trailingIcon,
                null, Objects.requireNonNull(signal, "signal"), underlineOnHoverOnly);
    }

    /// Returns a copy controlling whether underlines appear only on hover, press, or focus.
    public HyperlinkButton underlineOnHoverOnly(boolean value) {
        return new HyperlinkButton(modifiers, label, uri, onClick, content, size, leadingIcon, trailingIcon,
                visited, visitedSignal, value);
    }

    @Override
    protected Widget createWidget() {
        HyperlinkButtonWidget widget;
        if (content != null) {
            widget = onClick != null
                    ? HyperlinkButtonWidget.ofContent(label, content.materialize(), onClick)
                    : HyperlinkButtonWidget.ofContent(label, content.materialize(), Objects.requireNonNull(uri));
        } else {
            widget = onClick != null
                    ? HyperlinkButtonWidget.of(label, onClick)
                    : HyperlinkButtonWidget.of(label, Objects.requireNonNull(uri));
        }
        if (size != null) widget.size(size);
        if (leadingIcon != null) widget.leadingIcon(leadingIcon);
        if (trailingIcon != null) widget.trailingIcon(trailingIcon);
        if (visitedSignal != null) widget.visited(visitedSignal);
        else if (visited != null) widget.visited(visited);
        if (underlineOnHoverOnly != null) widget.underlineOnHoverOnly(underlineOnHoverOnly);
        return widget;
    }
}
