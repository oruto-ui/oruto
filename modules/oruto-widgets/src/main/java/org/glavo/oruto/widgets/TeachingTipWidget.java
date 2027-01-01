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
    /// Optional platform-ordered button bar backing primary/cancel actions.
    private @Nullable ButtonBarWidget buttonBar;
    /// Restores focus to the triggering element when closed.
    private final OverlayFocusRestorer focusRestorer = new OverlayFocusRestorer();
    /// Active LIFO Back dismissal handler while open.
    private @Nullable Runnable backUnsubscribe;

    /// Creates a closed teaching tip.
    public TeachingTipWidget() {
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Sets the heading label.
    public TeachingTipWidget title(String value) {
        checkMutation();
        title = Objects.requireNonNull(value, "title");
        rebuildCard();
        return this;
    }

    /// Sets the descriptive body text.
    public TeachingTipWidget subtitle(String value) {
        checkMutation();
        subtitle = Objects.requireNonNull(value, "subtitle");
        rebuildCard();
        return this;
    }

    /// Installs or clears an optional hero header widget.
    public TeachingTipWidget heroContent(@Nullable Widget content) {
        checkMutation();
        heroContent = content;
        rebuildCard();
        return this;
    }

    /// Installs or clears an optional icon.
    public TeachingTipWidget icon(@Nullable StandardIcon value) {
        checkMutation();
        icon = value;
        rebuildCard();
        return this;
    }

    /// Sets or clears the target widget this tip anchors to.
    public TeachingTipWidget target(@Nullable Widget widget) {
        checkMutation();
        target = widget;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the preferred placement relative to {@link #target}.
    public TeachingTipWidget preferredPlacement(PopoverPlacement placement) {
        checkMutation();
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
        checkMutation();
        lightDismiss = enabled;
        return this;
    }

    /// Configures an optional primary action button.
    public TeachingTipWidget actionButton(String label, Runnable action) {
        checkMutation();
        actionLabel = Objects.requireNonNull(label, "label");
        actionCallback = Objects.requireNonNull(action, "action");
        rebuildCard();
        return this;
    }

    /// Configures an optional close/cancel button.
    public TeachingTipWidget closeButton(String label) {
        checkMutation();
        closeLabel = Objects.requireNonNull(label, "label");
        rebuildCard();
        return this;
    }

    /// Returns the ordered action buttons generated using {@link ButtonBarWidget} and {@link PlatformEtiquette}.
    public @Unmodifiable List<ActionButtonWidget> orderedButtons() {
        return buttonBar == null ? List.of() : buttonBar.orderedButtons();
    }

    /// Applies pre-mount visibility immediately and observes subsequent changes after commit.
    void bindController(TeachingTipController controller) {
        if (controller.isOpen()) open();
        attachMountEffect(scope -> {
            var generation = controller.attach(this);
            scope.onDispose(() -> controller.detach(this, generation));
            postEffect(() -> {
                if (controller.isOpenSignal().get()) open();
                else close();
            });
        });
    }

    /// Displays the tip, captures focus for restoration, and registers a Back dismissal handler.
    public void open() {
        checkMutation();
        if (!open.peek()) {
            if (isMounted()) focusRestorer.capture(this);
            rebuildCard();
            open.set(true);
            registerBack();
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.SEMANTICS);
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Dismisses the tip, unregisters Back dismissal, and restores focus if it was open.
    public void close() {
        checkMutation();
        if (open.peek()) {
            unregisterBack();
            open.set(false);
            if (isMounted()) focusRestorer.restoreAfterCommit(this, () -> !open.peek());
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.SEMANTICS);
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Exposes dialog semantics with the tip title as accessible name.
    @Override
    public org.glavo.oruto.core.semantics.SemanticRole semanticRole() {
        return org.glavo.oruto.core.semantics.SemanticRole.DIALOG;
    }

    /// Exposes the tip title as its accessible name.
    @Override
    public String semanticName() {
        return title.isEmpty() ? super.semanticName() : title;
    }

    /// Registers Back handler if already open when mounted.
    @Override
    protected void onMount() {
        super.onMount();
        if (open.peek()) registerBack();
    }

    /// Releases Back handler and focus snapshot on unmount.
    @Override
    protected void onUnmount() {
        unregisterBack();
        focusRestorer.clear();
        super.onUnmount();
    }

    /// Registers a LIFO Back dismissal handler with the enclosing window host session.
    private void registerBack() {
        if (backUnsubscribe != null || !isMounted()) return;
        @Nullable var session = environment().get(org.glavo.oruto.core.host.WindowHostSession.CURRENT);
        if (session != null) {
            backUnsubscribe = session.pushBackHandler(() -> {
                if (!open.peek()) return false;
                close();
                return true;
            });
        }
    }

    /// Removes the previously registered Back handler, if any.
    private void unregisterBack() {
        if (backUnsubscribe != null) {
            backUnsubscribe.run();
            backUnsubscribe = null;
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
        var barItems = new ArrayList<ButtonBarItem>(2);
        if (actionLabel != null && actionCallback != null) {
            barItems.add(ButtonBarItem.primary(actionLabel, actionCallback));
        }
        if (closeLabel != null) {
            barItems.add(ButtonBarItem.cancel(closeLabel, this::close));
        }
        if (!barItems.isEmpty()) {
            buttonBar = ButtonBarWidget.of(barItems);
            rows.add(buttonBar);
        } else {
            buttonBar = null;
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
        var pos = AnchoredOverlayLayout.placeAbsolute(
                a, new Size(vw, vh), m.width(), m.height(), preferredPlacement, gap);
        resolvedPlacement = pos.resolvedPlacement();
        cx.place(card, pos.x(), pos.y());
        return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
    }
}
