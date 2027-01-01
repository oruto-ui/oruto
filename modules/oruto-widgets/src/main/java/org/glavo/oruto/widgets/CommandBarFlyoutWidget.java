package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Non-modal floating selection toolbar backed by a compact {@link CommandBarWidget}.
@NotNullByDefault
public final class CommandBarFlyoutWidget extends ContainerWidget {
    /// Whether the flyout is currently displayed.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Anchor rectangle in viewport logical coordinates.
    private Rect anchorRect = Rect.EMPTY;
    /// Inner command bar rendered inside the floating surface.
    private final CommandBarWidget bar = new CommandBarWidget().labelPosition(CommandBarLabelPosition.COLLAPSED);
    /// Elevated surface container holding the bar.
    private final BoxWidget surface;
    /// Tracks whether the flyout placed above the anchor due to bottom edge pressure.
    private boolean placedAbove;

    /// Creates a hidden selection flyout.
    public CommandBarFlyoutWidget() {
        bar.escapeRestoresPrimary = false;
        surface = BoxWidget.create().child(bar);
        surface.focusScope(FocusScopeConfig.toolbar());
        surface.hitTestPolicy(HitTestPolicy.OPAQUE);
        surface.style(s -> s.paddingInline(6).paddingBlock(4).borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Theme.from(environment()).metrics().popoverRadius()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(environment()).palette().borderSubtle())
                .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationMd()));
        children(surface);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        onKey(EventPhase.BUBBLING, cx -> {
            if (isOpen() && cx.event().action() == KeyAction.DOWN && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                boolean hadFocus = focusManager().isAncestorOrSelfFocused(this);
                hide();
                if (hadFocus) focusManager().restorePrimaryFocus(FocusOrigin.KEYBOARD);
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
    }

    /// Configures primary compact icon commands.
    public CommandBarFlyoutWidget primaryCommands(List<CommandBarItem> items) {
        bar.primaryCommands(items);
        return this;
    }

    /// Configures primary compact icon commands backed by live observable {@link UIAction}s.
    public CommandBarFlyoutWidget primaryActions(List<@Nullable UIAction> actions) {
        bar.primaryActions(actions);
        return this;
    }

    /// Configures secondary commands placed inside the flyout's overflow menu.
    public CommandBarFlyoutWidget secondaryCommands(List<CommandBarItem> items) {
        bar.secondaryCommands(items);
        return this;
    }

    /// Configures secondary overflow commands backed by live observable {@link UIAction}s.
    public CommandBarFlyoutWidget secondaryActions(List<@Nullable UIAction> actions) {
        bar.secondaryActions(actions);
        return this;
    }

    /// Shows the flyout anchored to {@code rect} in logical viewport coordinates.
    public void showAt(Rect rect) {
        checkMutation();
        anchorRect = Objects.requireNonNull(rect, "rect");
        open.set(true);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Hides the flyout.
    public void hide() {
        checkMutation();
        if (open.peek()) {
            open.set(false);
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Reports whether the flyout is currently visible.
    public boolean isOpen() {
        return open.peek();
    }

    /// Reports whether the latest layout flipped this flyout above its anchor rectangle.
    public boolean isPlacedAbove() {
        return placedAbove;
    }

    /// Only participates in painting, hit testing, and focus while open.
    @Override
    public @Unmodifiable List<org.glavo.oruto.core.component.Widget> activeChildren() {
        return isOpen() ? children() : List.of();
    }

    /// Elevates the flyout above normal content when open.
    @Override
    public boolean isOverlay() {
        return isOpen();
    }

    /// Dismisses on outside press when open.
    @Override
    public void onOutsidePress() {
        hide();
    }

    /// Places the flyout above or below {@link #anchorRect}, clamped within viewport bounds.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        if (!isOpen()) {
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }
        float vw = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : 800f;
        float vh = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : 600f;
        var m = cx.layout(surface, BoxConstraints.loose(new Size(vw, vh)), false);
        var pos = AnchoredOverlayLayout.placeAbsolute(
                anchorRect, new Size(vw, vh), m.width(), m.height(), PopoverPlacement.BOTTOM_START, 6f);
        placedAbove = pos.flippedAbove();
        cx.place(surface, pos.x(), pos.y());
        return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
    }
}
