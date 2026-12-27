package org.glavo.oruto.devtools;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.*;
import org.jetbrains.annotations.*;

/// Routes inspection commands before focus, capture or application defaults.
@NotNullByDefault
final class DevToolsController {
    /// Attached workspace.
    private final DevToolsSession session;
    /// Consumes the release even after selection exits picker mode.
    private int pressed = -1;

    /// Binds this controller to one runtime.
    DevToolsController(DevToolsSession session) { this.session = session; }

    /// Unmodified F12 or Alt+Shift+D toggles the inspector; Alt+Shift+P toggles picking.
    boolean key(KeyEvent event) {
        boolean chord = event.modifiersMask() == (KeyEvent.ALT | KeyEvent.SHIFT);
        boolean toggle = event.physicalKey() == PhysicalKey.F12 && event.modifiersMask() == 0
                || chord && event.physicalKey() == PhysicalKey.D;
        if (!toggle && !(chord && event.physicalKey() == PhysicalKey.P)) return false;
        if (event.action() == KeyAction.DOWN) {
            if (toggle) session.toggle();
            else session.setPickerActive(!session.isPickerActive());
        }
        return true;
    }

    /// Only intercepts events inside the application slot.
    boolean pointer(PointerEvent event) {
        if (event.action() == PointerAction.DOWN && event.pointerId() == pressed) pressed = -1;
        if (pressed == event.pointerId()) {
            if (event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL
                    || event.action() == PointerAction.LEAVE
                    || (event.action() == PointerAction.MOVE && (event.buttonsMask() & 1) == 0)) {
                pressed = -1;
                if (event.action() == PointerAction.LEAVE || event.action() == PointerAction.MOVE) return false;
            }
            return true;
        }
        if (!session.isPickerActive()) return false;
        @Nullable var snapshot = session.runtime().lastHitTestSnapshot();
        if (snapshot == null) return false;
        @Nullable var hit = snapshot.hitTest(event.x(), event.y(), event.kind(), session.runtime().visualPose());
        @Nullable Widget widget = hit == null ? null : hit.widget();
        if (widget == null || !session.contains(widget) || event.action() == PointerAction.LEAVE) {
            session.hover(null);
            return false;
        }
        session.hover(widget);
        if (event.action() == PointerAction.DOWN) {
            pressed = event.pointerId();
            session.select(widget);
            session.setPickerActive(false);
        }
        return true;
    }
}
