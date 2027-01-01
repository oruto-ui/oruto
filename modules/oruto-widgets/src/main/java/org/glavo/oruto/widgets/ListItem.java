package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ListItemWidget}.
@NotNullByDefault
public final class ListItem extends AbstractWidgetSpec<ListItem> {
    /// Primary headline specification.
    private final WidgetSpec headline;
    /// Optional overline specification.
    private final @Nullable WidgetSpec overline;
    /// Optional supporting description specification.
    private final @Nullable WidgetSpec supportingText;
    /// Optional leading slot specification.
    private final @Nullable WidgetSpec leading;
    /// Optional trailing slot specification.
    private final @Nullable WidgetSpec trailing;
    /// Whether a hairline bottom divider is shown.
    private final boolean showDivider;
    /// Whether the bottom divider starts after the leading slot.
    private final boolean insetDivider;
    /// Whether compact row heights are used.
    private final boolean dense;
    /// Optional click callback for clickable rows.
    private final @Nullable Runnable onClick;
    /// Optional selection/checked signal.
    private final @Nullable ReadableBooleanSignal stateSignal;
    /// Optional static selected value.
    private final @Nullable Boolean stateStatic;
    /// Optional enablement signal.
    private final @Nullable ReadableBooleanSignal enabledSignal;
    /// Optional static enabled value.
    private final @Nullable Boolean enabledStatic;
    /// Specialized toggle/selection factory mode.
    private final ListItemWidget.Mode mode;
    /// Optional boolean change callback for checkable/switchable rows.
    private final @Nullable Consumer<Boolean> onToggle;
    /// Raw headline string kept for specialized toggle factories.
    private final @Nullable String headlineLabel;

    /// Full immutable constructor.
    private ListItem(
            WidgetModifiers modifiers,
            WidgetSpec headline,
            @Nullable WidgetSpec overline,
            @Nullable WidgetSpec supportingText,
            @Nullable WidgetSpec leading,
            @Nullable WidgetSpec trailing,
            boolean showDivider,
            boolean insetDivider,
            boolean dense,
            @Nullable Runnable onClick,
            @Nullable ReadableBooleanSignal stateSignal,
            @Nullable Boolean stateStatic,
            @Nullable ReadableBooleanSignal enabledSignal,
            @Nullable Boolean enabledStatic,
            ListItemWidget.Mode mode,
            @Nullable Consumer<Boolean> onToggle,
            @Nullable String headlineLabel
    ) {
        super(modifiers);
        this.headline = Objects.requireNonNull(headline, "headline");
        this.overline = overline;
        this.supportingText = supportingText;
        this.leading = leading;
        this.trailing = trailing;
        this.showDivider = showDivider;
        this.insetDivider = insetDivider;
        this.dense = dense;
        this.onClick = onClick;
        this.stateSignal = stateSignal;
        this.stateStatic = stateStatic;
        this.enabledSignal = enabledSignal;
        this.enabledStatic = enabledStatic;
        this.mode = mode;
        this.onToggle = onToggle;
        this.headlineLabel = headlineLabel;
    }

    /// Creates a list item with a static headline string.
    public static ListItem of(String headline) {
        return new ListItem(WidgetModifiers.EMPTY, Text.of(headline), null, null, null, null,
                false, false, false, null, null, null, null, null, ListItemWidget.Mode.PASSIVE, null, headline);
    }

    /// Creates a list item with a reactive headline string.
    public static ListItem of(ReadableSignal<String> headline) {
        return new ListItem(WidgetModifiers.EMPTY, Text.of(headline), null, null, null, null,
                false, false, false, null, null, null, null, null, ListItemWidget.Mode.PASSIVE, null, null);
    }

    /// Creates a list item with a custom headline widget specification.
    public static ListItem of(WidgetSpec headline) {
        return new ListItem(WidgetModifiers.EMPTY, headline, null, null, null, null,
                false, false, false, null, null, null, null, null, ListItemWidget.Mode.PASSIVE, null, null);
    }

    /// Creates a single-focus-stop checkable list item row.
    public static ListItem checkable(String headline, ReadableBooleanSignal checked, Consumer<Boolean> onChange) {
        return new ListItem(WidgetModifiers.EMPTY, Text.of(headline), null, null, null, null,
                false, false, false, null, Objects.requireNonNull(checked, "checked"), null, null, null,
                ListItemWidget.Mode.CHECKABLE, Objects.requireNonNull(onChange, "onChange"), headline);
    }

    /// Creates a single-focus-stop switchable list item row.
    public static ListItem switchable(String headline, ReadableBooleanSignal checked, Consumer<Boolean> onChange) {
        return new ListItem(WidgetModifiers.EMPTY, Text.of(headline), null, null, null, null,
                false, false, false, null, Objects.requireNonNull(checked, "checked"), null, null, null,
                ListItemWidget.Mode.SWITCHABLE, Objects.requireNonNull(onChange, "onChange"), headline);
    }

    /// Creates a single-focus-stop selectable list item row.
    public static ListItem selectable(String headline, ReadableBooleanSignal selected, Runnable onSelect) {
        return new ListItem(WidgetModifiers.EMPTY, Text.of(headline), null, null, null, null,
                false, false, false, Objects.requireNonNull(onSelect, "onSelect"),
                Objects.requireNonNull(selected, "selected"), null, null, null,
                ListItemWidget.Mode.SELECTABLE, null, headline);
    }

    @Override
    protected ListItem withModifiers(WidgetModifiers next) {
        return new ListItem(next, headline, overline, supportingText, leading, trailing, showDivider, insetDivider,
                dense, onClick, stateSignal, stateStatic, enabledSignal, enabledStatic, mode, onToggle, headlineLabel);
    }

    /// Returns a copy with an overline caption.
    public ListItem overline(String value) {
        return overline(Text.of(value).style(new org.glavo.oruto.core.style.StyleBuilder().set(StyleKey.FONT_SIZE, 11f).build()));
    }

    /// Returns a copy with a custom overline specification.
    public ListItem overline(@Nullable WidgetSpec value) {
        return new ListItem(modifiers, headline, value, supportingText, leading, trailing, showDivider, insetDivider,
                dense, onClick, stateSignal, stateStatic, enabledSignal, enabledStatic, mode, onToggle, headlineLabel);
    }

    /// Returns a copy with supporting secondary text.
    public ListItem supportingText(String value) {
        return supportingText(Text.of(value));
    }

    /// Returns a copy with a custom supporting text specification.
    public ListItem supportingText(@Nullable WidgetSpec value) {
        return new ListItem(modifiers, headline, overline, value, leading, trailing, showDivider, insetDivider,
                dense, onClick, stateSignal, stateStatic, enabledSignal, enabledStatic, mode, onToggle, headlineLabel);
    }

    /// Returns a copy with a leading widget specification.
    public ListItem leading(@Nullable WidgetSpec value) {
        return new ListItem(modifiers, headline, overline, supportingText, value, trailing, showDivider, insetDivider,
                dense, onClick, stateSignal, stateStatic, enabledSignal, enabledStatic, mode, onToggle, headlineLabel);
    }

    /// Returns a copy with a leading standard vector icon.
    public ListItem leadingIcon(StandardIcon icon) {
        Objects.requireNonNull(icon, "icon");
        return leading(() -> {
            var w = new StandardIconView(icon);
            return w;
        });
    }

    @NotNullByDefault
    private static final class StandardIconView extends Widget implements org.glavo.oruto.core.scene.OverlayPainter {
        private final StandardIcon icon;

        StandardIconView(StandardIcon icon) {
            this.icon = icon;
            focusable(false);
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        @Override
        public org.glavo.oruto.core.layout.LayoutMetrics measure(
                org.glavo.oruto.core.layout.LayoutContext cx,
                org.glavo.oruto.core.layout.BoxConstraints limits) {
            var s = limits.constrain(new org.glavo.oruto.base.geometry.Size(20f, 20f));
            return org.glavo.oruto.core.layout.LayoutMetrics.of(s.width(), s.height());
        }

        @Override
        public void paintOverlay(org.glavo.oruto.scene.Canvas canvas, org.glavo.oruto.base.geometry.Rect area) {
            VectorIcons.paint(canvas, icon, area, Theme.from(environment()).palette().textSecondary(), 1.6f);
        }
    }

    /// Returns a copy with a trailing widget specification.
    public ListItem trailing(@Nullable WidgetSpec value) {
        return new ListItem(modifiers, headline, overline, supportingText, leading, value, showDivider, insetDivider,
                dense, onClick, stateSignal, stateStatic, enabledSignal, enabledStatic, mode, onToggle, headlineLabel);
    }

    /// Returns a copy with trailing text.
    public ListItem trailingText(String value) {
        return trailing(Text.of(value));
    }

    /// Returns a copy toggling a bottom hairline divider.
    public ListItem showDivider(boolean value) {
        return new ListItem(modifiers, headline, overline, supportingText, leading, trailing, value, insetDivider,
                dense, onClick, stateSignal, stateStatic, enabledSignal, enabledStatic, mode, onToggle, headlineLabel);
    }

    /// Returns a copy toggling whether the bottom divider starts after the leading slot.
    public ListItem insetDivider(boolean value) {
        return new ListItem(modifiers, headline, overline, supportingText, leading, trailing, showDivider, value,
                dense, onClick, stateSignal, stateStatic, enabledSignal, enabledStatic, mode, onToggle, headlineLabel);
    }

    /// Returns a copy toggling compact row height.
    public ListItem dense(boolean value) {
        return new ListItem(modifiers, headline, overline, supportingText, leading, trailing, showDivider, insetDivider,
                value, onClick, stateSignal, stateStatic, enabledSignal, enabledStatic, mode, onToggle, headlineLabel);
    }

    /// Returns a copy attaching a row click action.
    public ListItem onClick(@Nullable Runnable action) {
        return new ListItem(modifiers, headline, overline, supportingText, leading, trailing, showDivider, insetDivider,
                dense, action, stateSignal, stateStatic, enabledSignal, enabledStatic,
                action != null && mode == ListItemWidget.Mode.PASSIVE ? ListItemWidget.Mode.CLICKABLE : mode,
                onToggle, headlineLabel);
    }

    /// Returns a copy setting static selection state.
    public ListItem selected(boolean value) {
        return new ListItem(modifiers, headline, overline, supportingText, leading, trailing, showDivider, insetDivider,
                dense, onClick, null, value, enabledSignal, enabledStatic, mode, onToggle, headlineLabel);
    }

    /// Returns a copy binding selection state to a reactive signal.
    public ListItem selected(ReadableBooleanSignal signal) {
        return new ListItem(modifiers, headline, overline, supportingText, leading, trailing, showDivider, insetDivider,
                dense, onClick, Objects.requireNonNull(signal, "signal"), null, enabledSignal, enabledStatic,
                mode, onToggle, headlineLabel);
    }

    /// Returns a copy setting static enabled state.
    public ListItem enabled(boolean value) {
        return new ListItem(modifiers, headline, overline, supportingText, leading, trailing, showDivider, insetDivider,
                dense, onClick, stateSignal, stateStatic, null, value, mode, onToggle, headlineLabel);
    }

    /// Returns a copy binding enabled state to a reactive signal.
    public ListItem enabled(ReadableBooleanSignal signal) {
        return new ListItem(modifiers, headline, overline, supportingText, leading, trailing, showDivider, insetDivider,
                dense, onClick, stateSignal, stateStatic, Objects.requireNonNull(signal, "signal"), null,
                mode, onToggle, headlineLabel);
    }

    @Override
    protected Widget createWidget() {
        var row = switch (mode) {
            case CHECKABLE -> ListItemWidget.checkable(
                    Objects.requireNonNull(headlineLabel),
                    Objects.requireNonNull(stateSignal),
                    Objects.requireNonNull(onToggle)).dense(dense);
            case SWITCHABLE -> ListItemWidget.switchable(
                    Objects.requireNonNull(headlineLabel),
                    Objects.requireNonNull(stateSignal),
                    Objects.requireNonNull(onToggle)).dense(dense);
            case SELECTABLE -> ListItemWidget.selectable(
                    Objects.requireNonNull(headlineLabel),
                    Objects.requireNonNull(stateSignal),
                    Objects.requireNonNull(onClick)).dense(dense);
            case PASSIVE, CLICKABLE -> {
                ReadableBooleanSignal sel = stateSignal != null ? stateSignal
                        : stateStatic != null ? Signal.ofBoolean(stateStatic) : null;
                ReadableBooleanSignal en = enabledSignal != null ? enabledSignal
                        : enabledStatic != null ? Signal.ofBoolean(enabledStatic) : null;
                yield ListItemWidget.create(headline, overline, supportingText, leading, trailing,
                        showDivider, dense, sel, en, onClick);
            }
        };
        if (insetDivider) row.insetDivider(true);
        if (mode == ListItemWidget.Mode.CHECKABLE
                || mode == ListItemWidget.Mode.SWITCHABLE
                || mode == ListItemWidget.Mode.SELECTABLE) {
            if (enabledStatic != null) row.disabled(!enabledStatic);
            else if (enabledSignal != null) row.disabled(!enabledSignal.peek());
        }
        return row;
    }
}
