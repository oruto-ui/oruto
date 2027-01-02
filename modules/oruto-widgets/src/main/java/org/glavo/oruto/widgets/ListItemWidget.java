package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Design-system-neutral list item supporting headline, overline, supporting text, leading/trailing
/// slots, dividers, and single-focus-stop checkable, switchable, or selectable row semantics.
@NotNullByDefault
public final class ListItemWidget extends ContainerWidget {
    /// Interaction mode for the row.
    enum Mode { PASSIVE, CLICKABLE, CHECKABLE, SWITCHABLE, SELECTABLE }

    /// Surface box painting hover/selected backgrounds and active theme {@code Indication}.
    private final BoxWidget surface;
    /// Primary headline widget.
    private final Widget headlineWidget;
    /// Optional overline widget rendered above the headline.
    private @Nullable Widget overlineWidget;
    /// Optional supporting description widget rendered below the headline.
    private @Nullable Widget supportingWidget;
    /// Optional leading slot widget.
    private @Nullable Widget leadingWidget;
    /// Optional trailing slot widget.
    private @Nullable Widget trailingWidget;
    /// Optional bottom divider widget.
    private @Nullable DividerWidget dividerWidget;
    /// Interaction mode governing semantics and activation.
    private final Mode mode;
    /// Shared interaction source for interactive rows.
    private final @Nullable MutableInteractionSource interactionSource;
    /// Reactive selection/checked signal.
    private ReadableBooleanSignal activeState;
    /// Reactive enablement signal.
    private ReadableBooleanSignal enabled = Signal.ofBoolean(true);
    /// Whether compact row heights are used.
    private boolean dense;
    /// Whether the bottom divider starts after the leading slot instead of spanning full width.
    private boolean insetDivider;

    /// Constructs a neutral list item.
    private ListItemWidget(
            WidgetSource headline,
            @Nullable WidgetSource overline,
            @Nullable WidgetSource supporting,
            @Nullable WidgetSource leading,
            @Nullable WidgetSource trailing,
            boolean showDivider,
            boolean dense,
            Mode mode,
            @Nullable ReadableBooleanSignal stateSignal,
            @Nullable ReadableBooleanSignal enabledSignal,
            @Nullable Runnable onClick,
            @Nullable Consumer<Boolean> onToggle
    ) {
        this.mode = mode;
        this.dense = dense;
        this.headlineWidget = Objects.requireNonNull(headline, "headline").materialize();
        this.overlineWidget = overline == null ? null : overline.materialize();
        this.supportingWidget = supporting == null ? null : supporting.materialize();
        this.leadingWidget = leading == null ? null : leading.materialize();
        this.trailingWidget = trailing == null ? null : trailing.materialize();
        this.dividerWidget = showDivider ? DividerWidget.horizontal() : null;
        this.activeState = stateSignal == null ? Signal.ofBoolean(false) : stateSignal;
        if (enabledSignal != null) this.enabled = enabledSignal;

        this.surface = BoxWidget.create().clipContent(true);
        this.surface.style(s -> s
                .bind(StyleKey.BACKGROUND, this::resolveBackground)
                .bind(StyleKey.CORNER_RADII, this::resolveCornerRadii));

        var children = new ArrayList<Widget>(6);
        children.add(this.surface);
        if (this.leadingWidget != null) children.add(this.leadingWidget);
        if (this.overlineWidget != null) children.add(this.overlineWidget);
        children.add(this.headlineWidget);
        if (this.supportingWidget != null) children.add(this.supportingWidget);
        if (this.trailingWidget != null) children.add(this.trailingWidget);
        if (this.dividerWidget != null) children.add(this.dividerWidget);
        super.children(children.toArray(Widget[]::new));

        if (mode != Mode.PASSIVE) {
            this.interactionSource = MutableInteractionSource.create();
            semanticMergePolicy(SemanticMergePolicy.MERGE_DESCENDANTS);
            WidgetDirectives.indication(this.interactionSource, null, null, this::resolveCornerRadii)
                    .attach(this.surface);
            switch (mode) {
                case CLICKABLE -> WidgetDirectives.clickable(
                        this.interactionSource, enabled, SemanticRole.BUTTON, null,
                        Objects.requireNonNull(onClick, "onClick")).attach(this);
                case CHECKABLE -> WidgetDirectives.toggleable(
                        this.interactionSource, activeState, enabled, SemanticRole.CHECKBOX,
                        Objects.requireNonNull(onToggle, "onToggle")).attach(this);
                case SWITCHABLE -> WidgetDirectives.toggleable(
                        this.interactionSource, activeState, enabled, SemanticRole.SWITCH,
                        Objects.requireNonNull(onToggle, "onToggle")).attach(this);
                case SELECTABLE -> WidgetDirectives.selectable(
                        this.interactionSource, activeState, enabled, SemanticRole.LIST_ITEM,
                        Objects.requireNonNull(onClick, "onClick")).attach(this);
                case PASSIVE -> {}
            }
        } else {
            this.interactionSource = null;
            focusable(false);
            semanticRole(SemanticRole.LIST_ITEM);
        }
        if (mode == Mode.CLICKABLE || mode == Mode.PASSIVE) {
            semanticFlagsSupplier(() -> activeState.get() ? SemanticFlag.SELECTED.mask() : 0);
        }
    }

    /// Creates a passive or clickable neutral list item.
    static ListItemWidget create(
            WidgetSource headline,
            @Nullable WidgetSource overline,
            @Nullable WidgetSource supporting,
            @Nullable WidgetSource leading,
            @Nullable WidgetSource trailing,
            boolean showDivider,
            boolean dense,
            @Nullable ReadableBooleanSignal selected,
            @Nullable ReadableBooleanSignal enabled,
            @Nullable Runnable onClick
    ) {
        return new ListItemWidget(headline, overline, supporting, leading, trailing, showDivider, dense,
                onClick != null ? Mode.CLICKABLE : Mode.PASSIVE, selected, enabled, onClick, null);
    }

    /// Creates a single-focus-stop checkable list item row.
    public static ListItemWidget checkable(String headline, ReadableBooleanSignal checked, Consumer<Boolean> onChange) {
        Objects.requireNonNull(checked, "checked");
        Objects.requireNonNull(onChange, "onChange");
        ReadableSignal<CheckState> checkState = Signal.computed(() -> checked.get() ? CheckState.CHECKED : CheckState.UNCHECKED);
        var box = CheckboxWidget.controlled("", checkState, _ -> {});
        box.focusable(false);
        box.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        return new ListItemWidget(TextWidget.of(headline), null, null, null, box, false, false,
                Mode.CHECKABLE, checked, null, null, onChange);
    }

    /// Creates a single-focus-stop switchable list item row.
    public static ListItemWidget switchable(String headline, ReadableBooleanSignal checked, Consumer<Boolean> onChange) {
        Objects.requireNonNull(checked, "checked");
        Objects.requireNonNull(onChange, "onChange");
        var toggle = ToggleSwitchWidget.controlled("", checked, _ -> {});
        toggle.focusable(false);
        toggle.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        return new ListItemWidget(TextWidget.of(headline), null, null, null, toggle, false, false,
                Mode.SWITCHABLE, checked, null, null, onChange);
    }

    /// Creates a single-focus-stop selectable list item row displaying a check mark when selected.
    public static ListItemWidget selectable(String headline, ReadableBooleanSignal selected, Runnable onSelect) {
        Objects.requireNonNull(selected, "selected");
        Objects.requireNonNull(onSelect, "onSelect");
        var marker = new SelectionCheckIcon(selected);
        return new ListItemWidget(TextWidget.of(headline), null, null, null, marker, false, false,
                Mode.SELECTABLE, selected, null, onSelect, null);
    }

    /// Configures compact row density.
    public ListItemWidget dense(boolean value) {
        checkMutation();
        if (dense != value) {
            dense = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Configures whether the bottom hairline divider aligns with the text start instead of the full row width.
    public ListItemWidget insetDivider(boolean value) {
        checkMutation();
        if (insetDivider != value) {
            insetDivider = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Returns the shared interaction source, or {@code null} for passive rows.
    public @Nullable MutableInteractionSource interactionSource() {
        return interactionSource;
    }

    /// Returns the headline widget.
    public Widget headline() {
        return headlineWidget;
    }

    /// Returns the optional leading widget.
    public @Nullable Widget leading() {
        return leadingWidget;
    }

    /// Returns the optional trailing widget.
    public @Nullable Widget trailing() {
        return trailingWidget;
    }

    private Theme activeTheme() {
        return Theme.from(environment());
    }

    private Brush resolveBackground() {
        var theme = activeTheme();
        boolean sel = (mode == Mode.SELECTABLE || mode == Mode.CLICKABLE || mode == Mode.PASSIVE)
                && activeState.get();
        return Brush.solid(ListItemSkin.resolve(theme).background(this, theme, sel));
    }

    private CornerRadii resolveCornerRadii() {
        var theme = activeTheme();
        boolean sel = (mode == Mode.SELECTABLE || mode == Mode.CLICKABLE || mode == Mode.PASSIVE)
                && activeState.get();
        boolean pressed = interactionSource != null && interactionSource.isPressed().get();
        return ListItemSkin.resolve(theme).cornerRadii(this, theme, sel, pressed);
    }

    @Override
    protected void onMount() {
        super.onMount();
        var guard = mountGuard();
        mountScope().effect(() -> {
            boolean shouldDisable = !enabled.get();
            if (isDisabled() != shouldDisable) {
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive() && isDisabled() != shouldDisable) disabled(shouldDisable);
                });
            }
        });
        if (mode == Mode.CLICKABLE || mode == Mode.PASSIVE) {
            watchSemantics(mountScope(), activeState::get);
        }
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var skin = ListItemSkin.resolve(activeTheme());
        int lineCount = 1 + (overlineWidget != null ? 1 : 0) + (supportingWidget != null ? 1 : 0);
        float minHeight = skin.minHeight(lineCount, dense);
        float padX = skin.horizontalPadding(dense);
        float padY = skin.verticalPadding(dense);
        float gap = skin.gap(dense);

        float availW = Float.isFinite(limits.maxWidth()) ? Math.max(0f, limits.maxWidth() - 2f * padX) : Float.POSITIVE_INFINITY;
        float leadW = 0f, leadH = 0f;
        if (leadingWidget != null) {
            var lm = cx.layout(leadingWidget, new BoxConstraints(0f, availW, 0f, Float.POSITIVE_INFINITY), false);
            leadW = lm.width();
            leadH = lm.height();
            if (Float.isFinite(availW)) availW = Math.max(0f, availW - leadW - gap);
        }
        float trailW = 0f, trailH = 0f;
        if (trailingWidget != null) {
            var tm = cx.layout(trailingWidget, new BoxConstraints(0f, availW, 0f, Float.POSITIVE_INFINITY), false);
            trailW = tm.width();
            trailH = tm.height();
            if (Float.isFinite(availW)) availW = Math.max(0f, availW - trailW - gap);
        }

        var textLimits = new BoxConstraints(0f, availW, 0f, Float.POSITIVE_INFINITY);
        float textW = 0f;
        float textH = 0f;
        LayoutMetrics om = LayoutMetrics.of(0f, 0f);
        if (overlineWidget != null) {
            om = cx.layout(overlineWidget, textLimits, false);
            textW = Math.max(textW, om.width());
            textH += om.height() + 2f;
        }
        var hm = cx.layout(headlineWidget, textLimits, false);
        textW = Math.max(textW, hm.width());
        textH += hm.height();
        LayoutMetrics sm = LayoutMetrics.of(0f, 0f);
        if (supportingWidget != null) {
            sm = cx.layout(supportingWidget, textLimits, false);
            textW = Math.max(textW, sm.width());
            textH += 2f + sm.height();
        }

        float naturalW = 2f * padX + textW
                + (leadingWidget != null ? leadW + gap : 0f)
                + (trailingWidget != null ? trailW + gap : 0f);
        float contentH = Math.max(textH, Math.max(leadH, trailH));
        float naturalH = Math.max(minHeight, contentH + 2f * padY);

        LayoutMetrics dm = LayoutMetrics.of(0f, 0f);
        Size size = limits.constrain(new Size(naturalW, naturalH));
        cx.layout(surface, BoxConstraints.tight(size), false);
        cx.place(surface, 0f, 0f);

        float startX = rtl ? size.width() - padX : padX;
        float leadX = 0f;
        float trailX = 0f;
        float textX;
        if (rtl) {
            float cur = startX;
            if (leadingWidget != null) {
                cur -= leadW;
                leadX = cur;
                cur -= gap;
            }
            float tRight = cur;
            float tLeft = padX;
            if (trailingWidget != null) {
                trailX = padX;
                tLeft = padX + trailW + gap;
            }
            textX = Math.max(tLeft, tRight - textW);
        } else {
            float cur = startX;
            if (leadingWidget != null) {
                leadX = cur;
                cur += leadW + gap;
            }
            textX = cur;
            if (trailingWidget != null) {
                trailX = size.width() - padX - trailW;
            }
        }

        if (dividerWidget != null && !skin.suppressesDivider(this, activeTheme())) {
            float divStart = insetDivider ? (leadingWidget != null ? padX + leadW + gap : padX) : 0f;
            float divW = Math.max(0f, size.width() - divStart);
            dm = cx.layout(dividerWidget, BoxConstraints.loose(new Size(divW, size.height())), false);
            cx.place(dividerWidget, rtl ? 0f : divStart, size.height() - dm.height());
        } else if (dividerWidget != null) {
            cx.layout(dividerWidget, BoxConstraints.tight(Size.ZERO), false);
            cx.place(dividerWidget, 0f, 0f);
        }

        if (leadingWidget != null) {
            cx.place(leadingWidget, leadX, (size.height() - leadH) * 0.5f);
        }
        if (trailingWidget != null) {
            cx.place(trailingWidget, trailX, (size.height() - trailH) * 0.5f);
        }
        float ty = (size.height() - textH) * 0.5f;
        if (overlineWidget != null) {
            cx.place(overlineWidget, rtl ? textX + (textW - om.width()) : textX, ty);
            ty += om.height() + 2f;
        }
        cx.place(headlineWidget, rtl ? textX + (textW - hm.width()) : textX, ty);
        ty += hm.height() + 2f;
        if (supportingWidget != null) {
            cx.place(supportingWidget, rtl ? textX + (textW - sm.width()) : textX, ty);
        }
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Lightweight trailing icon displaying a check mark when a selectable row is active.
    @NotNullByDefault
    private static final class SelectionCheckIcon extends Widget implements org.glavo.oruto.core.scene.OverlayPainter {
        private final ReadableBooleanSignal selected;

        SelectionCheckIcon(ReadableBooleanSignal selected) {
            this.selected = selected;
            focusable(false);
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchPaintChange(selected::get);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            Size s = limits.constrain(new Size(18f, 18f));
            return LayoutMetrics.of(s.width(), s.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            if (!selected.peek() || area.isEmpty()) return;
            var theme = Theme.from(environment());
            Color marker = ListItemSkin.resolve(theme).selectionMarkerColor(theme);
            VectorIcons.paint(canvas, StandardIcon.CHECK, area.inset(1f, 1f), marker, 1.8f);
        }
    }
}
