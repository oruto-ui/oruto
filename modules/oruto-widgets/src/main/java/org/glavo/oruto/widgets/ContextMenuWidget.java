package org.glavo.oruto.widgets;

import java.util.List;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.ContextMenuTrigger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Attaches a platform-aware contextual command menu to a widget subtree.
@NotNullByDefault
public final class ContextMenuWidget extends Component {
    /// Logical drag tolerance allowed between right-button press and release under {@link ContextMenuTrigger#ON_RELEASE}.
    private static final float RELEASE_SLOP_DP = 6f;

    /// Contextual trigger region.
    private final StackWidget stack;
    /// Popup with replaceable command presentation.
    private final MenuWidget menu;
    /// Tracks an in-progress secondary-button press when {@link ContextMenuTrigger#ON_RELEASE} is active.
    private int pendingRightPointer = -1;
    /// Origin coordinates of the pending secondary-button press.
    private float pendingRightX, pendingRightY;
    /// Target widget hit during the pending secondary-button press.
    private @Nullable Widget pendingRightTarget;

    /// Wraps a subtree with a context command list.
    public ContextMenuWidget(Widget content, List<MenuItem> items) {
        menu = MenuWidget.of("Context menu", items);
        menu.fixedSize(0, 0);
        // Keep the popup programmatically focusable while excluding it from sequential Tab order.
        menu.focusScope(new FocusScopeConfig(false, -1));
        menu.touchSlopEnabled(false);
        stack = StackWidget.create().children(content, menu);
        focusedValue(FocusedValues.GAMEPAD_HINTS, List.of(
                GamepadHint.of(UINavigationAction.SECONDARY, "Options")));
        stack.onPointer(EventPhase.CAPTURING, event -> {
            if (SkinDrawing.isEffectivelyDisabled(this) || event.target() == menu) return;
            var trigger = environment().get(Environment.PLATFORM_BEHAVIOR).contextMenuTrigger();
            var sample = event.event();
            var action = sample.action();
            int button = sample.button();
            boolean ctrlClick = trigger == ContextMenuTrigger.ON_PRESS_WITH_CTRL_CLICK
                    && button == 1
                    && (sample.modifiersMask() & KeyEvent.CTRL) != 0
                    && (sample.modifiersMask() & (KeyEvent.META | KeyEvent.ALT)) == 0;

            if (trigger == ContextMenuTrigger.ON_RELEASE && button == 2) {
                if (action == PointerAction.DOWN) {
                    pendingRightPointer = sample.pointerId();
                    pendingRightX = event.logicalX();
                    pendingRightY = event.logicalY();
                    pendingRightTarget = event.target();
                    event.preventDefault();
                    event.stopPropagation();
                    return;
                }
                if (action == PointerAction.CANCEL && sample.pointerId() == pendingRightPointer) {
                    clearPendingRight();
                    return;
                }
                if (action == PointerAction.UP && sample.pointerId() == pendingRightPointer) {
                    double dist = Math.hypot(event.logicalX() - pendingRightX, event.logicalY() - pendingRightY);
                    @Nullable Widget target = pendingRightTarget;
                    clearPendingRight();
                    event.preventDefault();
                    event.stopPropagation();
                    if (dist <= RELEASE_SLOP_DP) {
                        openAtLogical(event.logicalX(), event.logicalY(), target != null ? target : event.target());
                    }
                    return;
                }
            }
            if (action != PointerAction.DOWN) return;
            boolean secondaryPress = button == 2 || ctrlClick;
            if (!secondaryPress) return;
            if (trigger == ContextMenuTrigger.ON_PRESS || trigger == ContextMenuTrigger.ON_PRESS_WITH_CTRL_CLICK) {
                event.preventDefault();
                event.stopPropagation();
                openAtLogical(event.logicalX(), event.logicalY(), event.target());
            }
        });
        stack.onKey(EventPhase.BUBBLING, cx -> {
            if (SkinDrawing.isEffectivelyDisabled(this) || menu.isExpanded() || cx.isDefaultPrevented()
                    || cx.event().action() != KeyAction.DOWN) {
                return;
            }
            var event = cx.event();
            boolean shiftF10 = event.physicalKey() == PhysicalKey.F10
                    && (event.modifiersMask() & KeyEvent.SHIFT) != 0
                    && (event.modifiersMask() & (KeyEvent.CTRL | KeyEvent.META | KeyEvent.ALT)) == 0;
            boolean contextKey = event.physicalKey() == PhysicalKey.CONTEXT_MENU;
            if (!shiftF10 && !contextKey) return;
            if (openAtWidgetBottom(cx.target(), cx.targetPartId())) {
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
        stack.onNavigation(EventPhase.BUBBLING, cx -> {
            if (SkinDrawing.isEffectivelyDisabled(this) || menu.isExpanded() || cx.isDefaultPrevented()
                    || !cx.event().isPressedOrRepeat()
                    || cx.event().action() != UINavigationAction.SECONDARY) return;
            if (openAtWidgetBottom(cx.target(), cx.targetPartId())) {
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
    }

    /// Clears state for a tracked secondary-button press awaiting release.
    private void clearPendingRight() {
        pendingRightPointer = -1;
        pendingRightTarget = null;
    }

    /// Opens or relocates the menu at surface-local logical coordinates.
    private void openAtLogical(float logicalX, float logicalY, Widget target) {
        var snapshot = runtime().lastHitTestSnapshot();
        if (snapshot == null) return;
        var entry = snapshot.entry(menu, null);
        if (entry == null) entry = snapshot.entry(stack, null);
        if (entry == null) return;
        var box = entry.worldBounds();
        var position = new Point(logicalX - box.x(), logicalY - box.y());
        if (menu.isExpanded()) menu.reshowAt(position);
        else menu.showAt(position);
        menu.retainRow(target);
    }

    /// Opens the menu anchored below the focused widget or subpart.
    private boolean openAtWidgetBottom(Widget target, @Nullable org.glavo.oruto.core.control.PartId part) {
        var snapshot = runtime().lastHitTestSnapshot();
        if (snapshot == null) return false;
        var menuEntry = snapshot.entry(menu, null);
        if (menuEntry == null) menuEntry = snapshot.entry(stack, null);
        var targetEntry = snapshot.entry(target, part);
        if (menuEntry == null || targetEntry == null) return false;
        var origin = menuEntry.worldBounds();
        var bounds = targetEntry.worldBounds();
        var pos = new Point(bounds.x() - origin.x(), bounds.maxY() - origin.y());
        menu.showAt(pos);
        menu.retainRow(target);
        return true;
    }

    /// Exposes the command controller.
    public MenuWidget menu() { return menu; }

    /// Anchors commands according to {@link Environment#PLATFORM_BEHAVIOR}.
    @Override protected Widget build(BuildContext cx) {
        return stack;
    }
}
