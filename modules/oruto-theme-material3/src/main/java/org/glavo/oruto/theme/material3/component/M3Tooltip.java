package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ThemeContrast;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.TooltipAction;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.widgets.TooltipWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Thin Material Design 3 preset factory delegating to {@link TooltipWidget} while painting
/// native MD3 Plain (`inverseSurface`) and Rich (`surfaceContainer`, Level 2) tooltip surfaces.
@NotNullByDefault
public final class M3Tooltip extends AbstractWidgetSpec<M3Tooltip> {
    /// Wrapped anchor spec.
    private final WidgetSpec anchor;
    /// Whether this tooltip uses Rich MD3 presentation.
    private final boolean rich;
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

    private M3Tooltip(WidgetModifiers modifiers, WidgetSpec anchor, boolean rich,
                      Supplier<String> body, @Nullable String subhead, @Unmodifiable List<M3TooltipAction> actions,
                      @Nullable String shortcut, @Nullable TooltipPlacement placement,
                      @Nullable Long openDelayMillis, @Nullable Long closeDelayMillis, boolean persistent) {
        super(modifiers);
        this.anchor = Objects.requireNonNull(anchor, "anchor");
        this.rich = rich;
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
        return new M3Tooltip(WidgetModifiers.EMPTY, anchor, false,
                () -> text, null, List.of(), null, null, null, null, false);
    }

    /// Creates a plain MD3 tooltip spec bound to reactive text.
    public static M3Tooltip plain(WidgetSpec anchor, ReadableSignal<String> text) {
        Objects.requireNonNull(text, "text");
        return new M3Tooltip(WidgetModifiers.EMPTY, anchor, false,
                text::get, null, List.of(), null, null, null, null, false);
    }

    /// Creates a rich MD3 tooltip spec with static body copy.
    public static M3Tooltip rich(WidgetSpec anchor, String body) {
        Objects.requireNonNull(body, "body");
        return new M3Tooltip(WidgetModifiers.EMPTY, anchor, true,
                () -> body, null, List.of(), null, null, null, null, false);
    }

    /// Creates a rich MD3 tooltip spec bound to reactive body copy.
    public static M3Tooltip rich(WidgetSpec anchor, ReadableSignal<String> body) {
        Objects.requireNonNull(body, "body");
        return new M3Tooltip(WidgetModifiers.EMPTY, anchor, true,
                body::get, null, List.of(), null, null, null, null, false);
    }

    /// Creates a plain MD3 {@link TooltipWidget} wrapping an already-materialized anchor widget.
    public static TooltipWidget plainWidget(Widget anchor, String text) {
        Objects.requireNonNull(text, "text");
        return decorate(TooltipWidget.of(anchor, text), false);
    }

    /// Returns a copy setting the Rich tooltip subhead.
    public M3Tooltip subhead(@Nullable String value) {
        return new M3Tooltip(modifiers, anchor, rich, body, value, actions, shortcut,
                placement, openDelayMillis, closeDelayMillis, persistent);
    }

    /// Returns a copy configuring interactive actions on a Rich tooltip.
    public M3Tooltip actions(List<M3TooltipAction> values) {
        return new M3Tooltip(modifiers, anchor, rich, body, subhead,
                List.copyOf(Objects.requireNonNull(values, "values")), shortcut,
                placement, openDelayMillis, closeDelayMillis, persistent);
    }

    /// Returns a copy setting the optional keyboard shortcut hint on a Plain tooltip.
    public M3Tooltip shortcut(@Nullable String value) {
        return new M3Tooltip(modifiers, anchor, rich, body, subhead, actions, value,
                placement, openDelayMillis, closeDelayMillis, persistent);
    }

    /// Returns a copy overriding the preferred edge placement.
    public M3Tooltip placement(TooltipPlacement value) {
        return new M3Tooltip(modifiers, anchor, rich, body, subhead, actions, shortcut,
                Objects.requireNonNull(value, "value"), openDelayMillis, closeDelayMillis, persistent);
    }

    /// Returns a copy overriding the cold hover open delay in milliseconds.
    public M3Tooltip openDelayMillis(long value) {
        return new M3Tooltip(modifiers, anchor, rich, body, subhead, actions, shortcut,
                placement, value, closeDelayMillis, persistent);
    }

    /// Returns a copy overriding the exit close delay in milliseconds.
    public M3Tooltip closeDelayMillis(long value) {
        return new M3Tooltip(modifiers, anchor, rich, body, subhead, actions, shortcut,
                placement, openDelayMillis, value, persistent);
    }

    /// Returns a copy keeping a Rich tooltip open until explicit dismissal.
    public M3Tooltip persistent(boolean value) {
        return new M3Tooltip(modifiers, anchor, rich, body, subhead, actions, shortcut,
                placement, openDelayMillis, closeDelayMillis, value);
    }

    @Override
    protected M3Tooltip withModifiers(WidgetModifiers next) {
        return new M3Tooltip(next, anchor, rich, body, subhead, actions, shortcut,
                placement, openDelayMillis, closeDelayMillis, persistent);
    }

    @Override
    protected Widget createWidget() {
        var widget = rich
                ? TooltipWidget.rich(anchor.materialize(), body)
                : TooltipWidget.of(anchor.materialize(), body);
        if (subhead != null) widget.subhead(subhead);
        if (!actions.isEmpty()) {
            widget.actions(actions.stream().map(a -> TooltipAction.of(a.label(), a.onClick())).toList());
        }
        if (shortcut != null) widget.shortcut(shortcut);
        if (placement != null) widget.placement(placement);
        if (openDelayMillis != null) widget.openDelayMillis(openDelayMillis);
        if (closeDelayMillis != null) widget.closeDelayMillis(closeDelayMillis);
        if (persistent) widget.persistent(true);
        return decorate(widget, rich);
    }

    private static TooltipWidget decorate(TooltipWidget tooltip, boolean rich) {
        tooltip.surfaceFactory((owner, onSurfaceHover, dismiss) -> {
            var transition = PresenceTransition.fade()
                    .combinedWith(PresenceTransition.scale(0.94f))
                    .withTransition(new TweenTransition(150_000_000L, Material3MotionScheme.EASING_DEFAULT_EFFECTS));
            if (!rich) {
                var label = TextWidget.bind(owner.textSupplier());
                M3Typography.apply(label, t -> t.bodySmall());
                label.style(s -> s.bind(StyleKey.FOREGROUND,
                        () -> Material3Tokens.from(owner.environment()).colors().inverseOnSurface()));
                Widget content;
                @Nullable String resolvedShortcut = owner.effectiveShortcut();
                if (resolvedShortcut == null || resolvedShortcut.isEmpty()) {
                    content = label;
                } else {
                    var keyText = TextWidget.of(resolvedShortcut);
                    M3Typography.apply(keyText, t -> t.bodySmall());
                    keyText.style(s -> s.bind(StyleKey.FOREGROUND, () -> ThemeContrast.withAlpha(
                            Material3Tokens.from(owner.environment()).colors().inverseOnSurface(), 0.72f)));
                    content = FlexWidget.create(FlexDirection.INLINE)
                            .gap(8f)
                            .crossAxisAlignment(CrossAxisAlignment.CENTER)
                            .children(label, keyText);
                }
                var plainBox = BoxWidget.create().child(content);
                plainBox.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
                plainBox.style(s -> s.paddingInline(8f).paddingBlock(4f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Material3Tokens.from(owner.environment()).colors().inverseSurface()))
                        .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Material3Tokens.from(owner.environment()).shapes().extraSmall())));
                plainBox.transition(transition, transition);
                return plainBox;
            }
            var col = ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.START);
            var children = new ArrayList<Widget>(3);
            @Nullable String sub = owner.subhead();
            if (sub != null && !sub.isEmpty()) {
                var heading = TextWidget.of(sub);
                M3Typography.apply(heading, t -> t.titleSmall());
                heading.style(s -> s.bind(StyleKey.FOREGROUND,
                        () -> Material3Tokens.from(owner.environment()).colors().onSurfaceVariant()));
                children.add(heading);
            }
            var bodyText = TextWidget.bind(owner.textSupplier()).maxLines(6);
            M3Typography.apply(bodyText, t -> t.bodyMedium());
            bodyText.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(owner.environment()).colors().onSurfaceVariant()));
            children.add(bodyText);
            var acts = owner.actions();
            if (!acts.isEmpty()) {
                var row = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
                int limit = Math.min(2, acts.size());
                var buttons = new Widget[limit];
                for (int i = 0; i < limit; i++) {
                    var act = acts.get(i);
                    var btn = ActionButtonWidget.of(act.label(), () -> {
                        act.onClick().run();
                        dismiss.run();
                    }).controlStyle(ControlStyle.QUIET).size(ControlSize.S);
                    btn.style(s -> s.bind(StyleKey.FOREGROUND,
                            () -> Material3Tokens.from(owner.environment()).colors().primary()));
                    buttons[i] = btn;
                }
                row.children(buttons);
                children.add(BoxWidget.create().child(row).style(s -> s.paddingBlock(4f)));
            }
            col.children(children.toArray(Widget[]::new));
            var surface = new RichSurface(col, onSurfaceHover);
            surface.transition(transition, transition);
            return surface;
        });
        return tooltip;
    }

    /// Elevated hover-bridged container for MD3 Rich tooltips (`surfaceContainer`, Level 2, `12dp` radius).
    @NotNullByDefault
    private static final class RichSurface extends ContainerWidget implements UnderlayPainter, HoverBoundary {
        private final Consumer<Boolean> onHover;

        RichSurface(Widget content, Consumer<Boolean> onHover) {
            this.onHover = onHover;
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override public void onHoverWithin(boolean inside) {
            onHover.accept(inside);
        }

        @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var shape = RoundedRect.of(bounds, CornerRadii.all(tokens.shapes().medium()));
            Material3Elevation.drawElevation(canvas, shape, tokens.colors(), Material3Elevation.LEVEL_2, 1f);
            canvas.fillRoundedRect(shape, Brush.solid(tokens.colors().surfaceContainer()));
        }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float px = 16f;
            float py = 12f;
            var m = cx.layout(children().getFirst(), limits.deflate(px * 2f, py * 2f), false);
            var total = limits.constrain(new org.glavo.oruto.base.geometry.Size(m.width() + px * 2f, m.height() + py * 2f));
            cx.place(children().getFirst(), px, py);
            return LayoutMetrics.of(total.width(), total.height());
        }
    }
}
