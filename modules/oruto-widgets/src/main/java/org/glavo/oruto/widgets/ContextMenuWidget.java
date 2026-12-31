package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.widgets.StackWidget;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Attaches a secondary-click command menu to a widget subtree.
@NotNullByDefault
public final class ContextMenuWidget extends Component {
    /// Contextual trigger region.
    private final StackWidget stack;
    /// Popup with replaceable command presentation.
    private final MenuWidget menu;

    /// Wraps a subtree with a context command list.
    public ContextMenuWidget(Widget content, List<MenuItem> items) {
        menu = MenuWidget.of("Context menu", items);
        menu.fixedSize(0, 0);
        // Keep the popup programmatically focusable while excluding it from sequential Tab order.
        menu.focusScope(new FocusScopeConfig(false, -1));
        menu.touchSlopEnabled(false);
        stack = StackWidget.create().children(content, menu);
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, List.of(
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.UINavigationAction.SECONDARY, "Options")));
        stack.onPointer(EventPhase.CAPTURING, event -> {
            if (isDisabled() || event.target() == menu
                    || event.event().action() != PointerAction.DOWN || event.event().button() != 2) return;
            var snapshot = runtime().lastHitTestSnapshot();
            if (snapshot == null) return;
            var entry = snapshot.entry(menu, null);
            if (entry == null) entry = snapshot.entry(stack, null);
            if (entry == null) return;
            var box = entry.worldBounds();
            event.preventDefault();
            event.stopPropagation();
            var position = new Point(event.logicalX() - box.x(), event.logicalY() - box.y());
            if (menu.isExpanded()) menu.reshowAt(position);
            else menu.showAt(position);
            menu.retainRow(event.target());
        });
        stack.onNavigation(EventPhase.BUBBLING, cx -> {
            if (isDisabled() || menu.isExpanded() || cx.isDefaultPrevented() || !cx.event().isPressedOrRepeat()
                    || cx.event().action() != org.glavo.oruto.spi.controller.UINavigationAction.SECONDARY) return;
            var snapshot = runtime().lastHitTestSnapshot();
            if (snapshot == null) return;
            var menuEntry = snapshot.entry(menu, null);
            if (menuEntry == null) menuEntry = snapshot.entry(stack, null);
            var targetEntry = snapshot.entry(cx.target(), cx.targetPartId());
            if (menuEntry == null || targetEntry == null) return;
            var origin = menuEntry.worldBounds();
            var target = targetEntry.worldBounds();
            var pos = new Point(target.x() - origin.x(), target.maxY() - origin.y());
            menu.showAt(pos);
            menu.retainRow(cx.target());
            cx.preventDefault();
            cx.stopPropagation();
        });
    }

    /// Exposes the command controller.
    public MenuWidget menu() { return menu; }

    /// Secondary press anchors commands at the current logical point.
    @Override protected Widget build(BuildContext cx) {
        return stack;
    }
}
