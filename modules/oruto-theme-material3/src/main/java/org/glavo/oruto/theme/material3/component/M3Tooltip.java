package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link M3TooltipWidget} (Plain and Rich Material Design 3 tooltips).
@NotNullByDefault
public final class M3Tooltip extends AbstractWidgetSpec<M3Tooltip> {
    /// Wrapped anchor spec.
    private final WidgetSpec anchor;
    /// Visual style (`PLAIN` or `RICH`).
    private final M3TooltipWidget.Style style;
    /// Reactive body/label text supplier.
    private final Supplier<String> body;
    /// Optional subhead for Rich tooltips.
    private final @Nullable String subhead;
    /// Optional interactive actions for Rich tooltips.
    private final @Unmodifiable List<M3TooltipAction> actions;
    /// Optional shortcut hint for Plain tooltips.
    private final @Nullable String shortcut;
    /// Optional preferred edge placement.
    private final @Nullable TooltipPlacement placement;
    /// Optional open delay override in milliseconds.
    private final @Nullable Long openDelayMillis;
    /// Optional close delay override in milliseconds.
    private final @Nullable Long closeDelayMillis;
    /// Whether Rich tooltip stays open until explicit dismissal.
    private final boolean persistent;

    private M3Tooltip(WidgetModifiers modifiers, WidgetSpec anchor, M3TooltipWidget.Style style,
                      Supplier<String> body, @Nullable String subhead, @Unmodifiable List<M3TooltipAction> actions,
                      @Nullable String shortcut, @Nullable TooltipPlacement placement,
                      @Nullable Long openDelayMillis, @Nullable Long closeDelayMillis, boolean persistent) {
        super(modifiers);
        this.anchor = Objects.requireNonNull(anchor, "anchor");
        this.style = Objects.requireNonNull(style, "style");
        this.body = Objects.requireNonNull(body, "body");
        this.subhead = subhead;
        this.actions = actions;
        this.shortcut = shortcut;
        this.placement = placement;
        this.openDelayMillis = openDelayMillis;
        this.closeDelayMillis = closeDelayMillis;
        this.persistent = persistent;
    }

    /// Creates a plain MD3 tooltip spec with static text.
    public static M3Tooltip plain(WidgetSpec anchor, String text) {
        Objects.requireNonNull(text, "text");
        return new M3Tooltip(WidgetModifiers.EMPTY, anchor, M3TooltipWidget.Style.PLAIN,
                () -> text, null, List.of(), null, null, null, null, false);
    }

    /// Creates a plain MD3 tooltip spec bound to reactive text.
    public static M3Tooltip plain(WidgetSpec anchor, ReadableSignal<String> text) {
        Objects.requireNonNull(text, "text");
        return new M3Tooltip(WidgetModifiers.EMPTY, anchor, M3TooltipWidget.Style.PLAIN,
                text::get, null, List.of(), null, null, null, null, false);
    }

    /// Creates a rich MD3 tooltip spec with static body copy.
    public static M3Tooltip rich(WidgetSpec anchor, String body) {
        Objects.requireNonNull(body, "body");
        return new M3Tooltip(WidgetModifiers.EMPTY, anchor, M3TooltipWidget.Style.RICH,
                () -> body, null, List.of(), null, null, null, null, false);
    }

    /// Creates a rich MD3 tooltip spec bound to reactive body copy.
    public static M3Tooltip rich(WidgetSpec anchor, ReadableSignal<String> body) {
        Objects.requireNonNull(body, "body");
        return new M3Tooltip(WidgetModifiers.EMPTY, anchor, M3TooltipWidget.Style.RICH,
                body::get, null, List.of(), null, null, null, null, false);
    }

    /// Returns a copy setting the Rich tooltip subhead.
    public M3Tooltip subhead(@Nullable String value) {
        return new M3Tooltip(modifiers, anchor, style, body, value, actions, shortcut,
                placement, openDelayMillis, closeDelayMillis, persistent);
    }

    /// Returns a copy configuring interactive actions on a Rich tooltip.
    public M3Tooltip actions(List<M3TooltipAction> values) {
        return new M3Tooltip(modifiers, anchor, style, body, subhead,
                List.copyOf(Objects.requireNonNull(values, "values")), shortcut,
                placement, openDelayMillis, closeDelayMillis, persistent);
    }

    /// Returns a copy setting the optional keyboard shortcut hint on a Plain tooltip.
    public M3Tooltip shortcut(@Nullable String value) {
        return new M3Tooltip(modifiers, anchor, style, body, subhead, actions, value,
                placement, openDelayMillis, closeDelayMillis, persistent);
    }

    /// Returns a copy overriding the preferred edge placement.
    public M3Tooltip placement(TooltipPlacement value) {
        return new M3Tooltip(modifiers, anchor, style, body, subhead, actions, shortcut,
                Objects.requireNonNull(value, "value"), openDelayMillis, closeDelayMillis, persistent);
    }

    /// Returns a copy overriding the cold hover open delay in milliseconds.
    public M3Tooltip openDelayMillis(long value) {
        return new M3Tooltip(modifiers, anchor, style, body, subhead, actions, shortcut,
                placement, value, closeDelayMillis, persistent);
    }

    /// Returns a copy overriding the exit close delay in milliseconds.
    public M3Tooltip closeDelayMillis(long value) {
        return new M3Tooltip(modifiers, anchor, style, body, subhead, actions, shortcut,
                placement, openDelayMillis, value, persistent);
    }

    /// Returns a copy keeping a Rich tooltip open until explicit dismissal.
    public M3Tooltip persistent(boolean value) {
        return new M3Tooltip(modifiers, anchor, style, body, subhead, actions, shortcut,
                placement, openDelayMillis, closeDelayMillis, value);
    }

    @Override
    protected M3Tooltip withModifiers(WidgetModifiers next) {
        return new M3Tooltip(next, anchor, style, body, subhead, actions, shortcut,
                placement, openDelayMillis, closeDelayMillis, persistent);
    }

    @Override
    protected Widget createWidget() {
        var widget = new M3TooltipWidget(anchor.materialize(), style, body);
        if (subhead != null) widget.subhead(subhead);
        if (!actions.isEmpty()) widget.actions(actions);
        if (shortcut != null) widget.shortcut(shortcut);
        if (placement != null) widget.placement(placement);
        if (openDelayMillis != null) widget.openDelayMillis(openDelayMillis);
        if (closeDelayMillis != null) widget.closeDelayMillis(closeDelayMillis);
        if (persistent) widget.persistent(true);
        return widget;
    }
}
