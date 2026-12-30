package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Non-blocking onboarding callout with viewport-edge placement flipping and platform-ordered actions.
@NotNullByDefault
public final class TeachingTipWidget extends ContainerWidget {
    /// Visibility state of the tip.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Heading label.
    private String title = "";
    /// Supporting descriptive text.
    private String subtitle = "";
    /// Optional hero header widget.
    private @Nullable Widget heroContent;
    /// Optional icon displayed beside the title.
    private @Nullable StandardIcon icon;
    /// Optional anchor widget; when null the tip docks in a viewport corner.
    private @Nullable Widget target;
    /// Caller's preferred side relative to {@link #target}.
    private PopoverPlacement preferredPlacement = PopoverPlacement.BOTTOM_START;
    /// Effective placement after viewport-edge flipping.
    private PopoverPlacement resolvedPlacement = PopoverPlacement.BOTTOM_START;
    /// Whether outside presses dismiss the tip automatically.
    private boolean lightDismiss;
    /// Optional primary action button label and callback.
    private @Nullable String actionLabel;
    private @Nullable Runnable actionCallback;
    /// Optional close button label.
    private @Nullable String closeLabel;
    /// Built card widget containing hero, title, subtitle, and ordered action buttons.
    private @Nullable BoxWidget card;
    /// Ordered action buttons from the latest build for inspection/tests.
    private @Unmodifiable List<ActionButtonWidget> orderedButtons = List.of();

    /// Creates a closed teaching tip.
    public TeachingTipWidget() {
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Sets the heading label.
    public TeachingTipWidget title(String value) {
        title = Objects.requireNonNull(value, "title");
        rebuildCard();
        return this;
    }

    /// Sets the descriptive body text.
    public TeachingTipWidget subtitle(String value) {
        subtitle = Objects.requireNonNull(value, "subtitle");
        rebuildCard();
        return this;
    }

    /// Installs or clears an optional hero header widget.
    public TeachingTipWidget heroContent(@Nullable Widget content) {
        heroContent = content;
        rebuildCard();
        return this;
    }

    /// Installs or clears an optional icon.
    public TeachingTipWidget icon(@Nullable StandardIcon value) {
        icon = value;
        rebuildCard();
        return this;
    }

    /// Sets or clears the target widget this tip anchors to.
    public TeachingTipWidget target(@Nullable Widget widget) {
        target = widget;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the preferred placement relative to {@link #target}.
    public TeachingTipWidget preferredPlacement(PopoverPlacement placement) {
        preferredPlacement = Objects.requireNonNull(placement, "placement");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the effective placement chosen during the latest layout pass after edge flipping.
    public PopoverPlacement resolvedPlacement() {
        return resolvedPlacement;
    }

    /// Controls whether clicking outside dismisses this tip (default {@code false}).
    public TeachingTipWidget lightDismiss(boolean enabled) {
        lightDismiss = enabled;
        return this;
    }

    /// Configures an optional primary action button.
    public TeachingTipWidget actionButton(String label, Runnable action) {
        actionLabel = Objects.requireNonNull(label, "label");
        actionCallback = Objects.requireNonNull(action, "action");
        rebuildCard();
        return this;
    }

    /// Configures an optional close/cancel button.
    public TeachingTipWidget closeButton(String label) {
        closeLabel = Objects.requireNonNull(label, "label");
        rebuildCard();
        return this;
    }

    /// Returns the ordered action buttons generated using {@link PlatformEtiquette}.
    public @Unmodifiable List<ActionButtonWidget> orderedButtons() {
        return orderedButtons;
    }

    /// Displays the tip.
    public void open() {
        checkMutation();
        if (!open.peek()) {
            rebuildCard();
            open.set(true);
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Dismisses the tip.
    public void close() {
        checkMutation();
        if (open.peek()) {
            open.set(false);
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Reports whether the tip is currently open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Elevates the tip above normal content when open.
    @Override
    public boolean isOverlay() {
        return isOpen();
    }

    /// Dismisses only when {@link #lightDismiss} is enabled.
    @Override
    public void onOutsidePress() {
        if (lightDismiss) close();
    }

    /// Only participates in paint, hit testing, and focus while open.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return isOpen() ? children() : List.of();
    }

    /// Constructs the callout card with platform-ordered primary/cancel buttons.
    private void rebuildCard() {
        var rows = new ArrayList<Widget>();
        if (heroContent != null) rows.add(heroContent);
        if (!title.isEmpty()) {
            rows.add(TextWidget.of(title));
        }
        if (!subtitle.isEmpty()) {
            rows.add(TextWidget.of(subtitle));
        }
        var rawButtons = new ArrayList<ActionButtonWidget>(2);
        if (actionLabel != null && actionCallback != null) {
            rawButtons.add(ActionButtonWidget.of(actionLabel, actionCallback).role(ActionRole.PRIMARY));
        }
        if (closeLabel != null) {
            rawButtons.add(ActionButtonWidget.of(closeLabel, this::close)
                    .controlStyle(ControlStyle.OUTLINE)
                    .role(ActionRole.CANCEL));
        }
        var etiquette = environment().get(PlatformEtiquette.KEY);
        orderedButtons = etiquette.orderActions(rawButtons, ActionButtonWidget::role);
        if (!orderedButtons.isEmpty()) {
            rows.add(FlexWidget.create(FlexDirection.INLINE).gap(8)
                    .children(orderedButtons.toArray(Widget[]::new)));
        }
        var content = FlexWidget.create(FlexDirection.BLOCK).gap(8)
                .children(rows.toArray(Widget[]::new));
        card = BoxWidget.create().child(content);
        card.hitTestPolicy(HitTestPolicy.OPAQUE);
        card.style(s -> s.paddingInline(16).paddingBlock(12).borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Theme.from(environment()).metrics().popoverRadius()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(environment()).palette().borderSubtle())
                .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationMd()));
        children(card);
    }

    /// Resolves edge-flipped placement and positions the card inside viewport bounds.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        if (!isOpen() || card == null) {
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }
        float vw = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : 800f;
        float vh = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : 600f;
        var m = cx.layout(card, BoxConstraints.loose(new Size(Math.min(360f, vw), vh)), false);
        float gap = 10f;
        @Nullable var hits = isMounted() ? runtime().lastHitTestSnapshot() : null;
        @Nullable var anchorHit = (target == null || hits == null) ? null : hits.entry(target, null);
        if (anchorHit == null) {
            resolvedPlacement = preferredPlacement;
            cx.place(card, Math.max(0f, vw - m.width() - 16f), Math.max(0f, vh - m.height() - 16f));
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }
        Rect a = anchorHit.worldBounds();
        PopoverPlacement placement = preferredPlacement;
        if (isBottom(placement) && a.maxY() + gap + m.height() > vh && a.y() - gap - m.height() >= 0f) {
            placement = flipVertical(placement);
        } else if (isTop(placement) && a.y() - gap - m.height() < 0f && a.maxY() + gap + m.height() <= vh) {
            placement = flipVertical(placement);
        } else if (placement == PopoverPlacement.END && a.maxX() + gap + m.width() > vw && a.x() - gap - m.width() >= 0f) {
            placement = PopoverPlacement.START;
        } else if (placement == PopoverPlacement.START && a.x() - gap - m.width() < 0f && a.maxX() + gap + m.width() <= vw) {
            placement = PopoverPlacement.END;
        }
        resolvedPlacement = placement;
        float x = switch (placement) {
            case START -> a.x() - gap - m.width();
            case END -> a.maxX() + gap;
            case TOP, BOTTOM -> a.centerX() - m.width() * 0.5f;
            case TOP_END, BOTTOM_END -> a.maxX() - m.width();
            case TOP_START, BOTTOM_START -> a.x();
        };
        float y = switch (placement) {
            case TOP, TOP_START, TOP_END -> a.y() - gap - m.height();
            case BOTTOM, BOTTOM_START, BOTTOM_END -> a.maxY() + gap;
            case START, END -> a.centerY() - m.height() * 0.5f;
        };
        cx.place(card, Math.clamp(x, 0f, Math.max(0f, vw - m.width())),
                Math.clamp(y, 0f, Math.max(0f, vh - m.height())));
        return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
    }

    /// Reports whether placement sits below the anchor.
    private static boolean isBottom(PopoverPlacement p) {
        return p == PopoverPlacement.BOTTOM || p == PopoverPlacement.BOTTOM_START || p == PopoverPlacement.BOTTOM_END;
    }

    /// Reports whether placement sits above the anchor.
    private static boolean isTop(PopoverPlacement p) {
        return p == PopoverPlacement.TOP || p == PopoverPlacement.TOP_START || p == PopoverPlacement.TOP_END;
    }

    /// Flips a vertical placement to the opposite side of the anchor.
    private static PopoverPlacement flipVertical(PopoverPlacement p) {
        return switch (p) {
            case BOTTOM -> PopoverPlacement.TOP;
            case BOTTOM_START -> PopoverPlacement.TOP_START;
            case BOTTOM_END -> PopoverPlacement.TOP_END;
            case TOP -> PopoverPlacement.BOTTOM;
            case TOP_START -> PopoverPlacement.BOTTOM_START;
            case TOP_END -> PopoverPlacement.BOTTOM_END;
            default -> p;
        };
    }
}
