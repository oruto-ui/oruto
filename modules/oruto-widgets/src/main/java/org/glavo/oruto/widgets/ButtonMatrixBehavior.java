package org.glavo.oruto.widgets;

import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Interaction handler managing capture, slide-across, hold-to-repeat, keyboard, and A11y actions
/// for {@link ButtonMatrixWidget}.
@NotNullByDefault
final class ButtonMatrixBehavior implements ControlBehavior<ButtonMatrixWidget> {
    /// Initial cell captured on pointer-down when {@code slideSelection == false}.
    private @Nullable ButtonMatrixWidget.Entry initialPress;

    @Override
    public void pointer(ButtonMatrixWidget c, RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        if (e.button() > 1 && (e.action() == PointerAction.DOWN || e.action() == PointerAction.UP)) {
            return;
        }
        if (e.action() == PointerAction.DOWN && !c.pointerDown) {
            @Nullable var hit = c.layout.hitEntryWorld(c, e.x(), e.y());
            if (hit == null && cx.targetPartId() != null) {
                @Nullable var byPart = c.byPart.get(cx.targetPartId());
                if (byPart != null && !byPart.cell().disabled()) hit = byPart;
            }
            if (hit == null) return;
            c.lastFocusedId = hit.cell().id();
            if (c.focusOnPress()) {
                c.ownerRuntime().focusManager().requestFocus(new FocusTarget(c, hit.partId()), false);
            }
            c.capturedPointer = e.pointerId();
            c.pointerDown = true;
            initialPress = hit;
            c.ownerRuntime().inputDispatcher().setPointerCapture(
                    c.capturedPointer, c, hit.partId(), PointerCaptureMode.INTERRUPTIBLE);
            c.setActivePressed(hit, true);
        } else if (c.pointerDown && e.pointerId() == c.capturedPointer && e.action() == PointerAction.MOVE) {
            @Nullable var over = c.layout.hitEntryWorld(c, e.x(), e.y());
            if (c.slideSelection()) {
                c.setActivePressed(over, true);
            } else {
                c.setActivePressed(over == initialPress ? initialPress : null, false);
            }
        } else if (c.pointerDown && e.pointerId() == c.capturedPointer
                && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
            @Nullable var releaseTarget = e.action() == PointerAction.UP
                    ? (c.slideSelection() ? c.layout.hitEntryWorld(c, e.x(), e.y())
                            : (c.layout.hitEntryWorld(c, e.x(), e.y()) == initialPress ? initialPress : null))
                    : null;
            boolean alreadyFiredOnPress = releaseTarget != null && releaseTarget.cell().repeatable();
            c.ownerRuntime().inputDispatcher().releasePointerCapture(c.capturedPointer);
            initialPress = null;
            c.cancelPressAndRepeat();
            if (releaseTarget != null && !alreadyFiredOnPress) {
                c.activateEntry(releaseTarget);
            }
        }
    }

    @Override
    public InputMap<ButtonMatrixWidget> defaultInputMap() {
        return ButtonMatrixWidget.DEFAULT_INPUT_MAP;
    }

    @Override
    public void key(ButtonMatrixWidget c, RoutedEventContext<KeyEvent> cx) {
        var event = cx.event();
        if (event.action() == KeyAction.UP) return;
        var key = event.physicalKey();
        if (key == PhysicalKey.SPACE || key == PhysicalKey.ENTER) {
            if ((event.modifiersMask() & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META | KeyEvent.SHIFT)) != 0) {
                return;
            }
            if (event.action() == KeyAction.DOWN && cx.targetPartId() != null) {
                @Nullable var entry = c.byPart.get(cx.targetPartId());
                if (entry != null) {
                    c.lastFocusedId = entry.cell().id();
                    c.activateEntry(entry);
                }
            }
        } else if (!c.navigate(key, cx.targetPartId())) {
            return;
        }
        cx.preventDefault();
    }

    @Override
    public boolean perform(ButtonMatrixWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
        if (action != SemanticAction.CLICK || part == null) return false;
        @Nullable var entry = c.byPart.get(part);
        if (entry == null || entry.cell().disabled()) return false;
        c.lastFocusedId = entry.cell().id();
        c.activateEntry(entry);
        return true;
    }
}
