package org.glavo.oruto.terminal;

import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Routes a terminal's keyboard and pointer stream to local selection or the guest's active protocol.
/// A behavior instance belongs to one view.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TerminalViewBehavior implements ControlBehavior<TerminalView> {
    /// Captured logical pointer.
    private int pointer = -1;
    /// Guest button number while forwarding a mouse press.
    private int button = -1;
    /// Whether a local cell drag may extend the selection.
    private boolean selecting;
    /// Whether the thumb owns the drag.
    private boolean scrolling;
    /// Pointer offset from the top of a grabbed thumb.
    private float grab;

    /// Creates an idle interaction state.
    public TerminalViewBehavior() {}

    /// Excludes thumb drags and guest reporting from the scroll arena.
    boolean captured(int id) { return pointer == id; }

    /// Retires any incomplete interaction.
    void reset() {
        pointer = button = -1;
        selecting = scrolling = false;
    }

    /// Maps a hit to a one-cell-wide grid position.
    private static int col(TerminalView c, float x) {
        return Math.clamp((int) (x / c.cellWidth()), 0, c.snapshot().columns() - 1);
    }

    /// Clamps captured pointer motion to the visible rows.
    private static int row(TerminalView c, float y) {
        return Math.clamp((int) (y / c.cellHeight()), 0, c.snapshot().rows() - 1);
    }

    /// Shift temporarily bypasses terminal mouse reporting.
    private static boolean report(TerminalSnapshot snapshot, int modifiers) {
        return snapshot.sgrMouse() && (snapshot.mousePress() || snapshot.mouseDrag() || snapshot.mouseMotion())
                && (modifiers & KeyEvent.SHIFT) == 0;
    }

    /// The guest gets first refusal on wheel events before the shared scroll driver.
    void wheel(TerminalView c, RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        if (event.action() != PointerAction.SCROLL || cx.isDefaultPrevented() || !cx.hasRemainingScroll()
                || !report(c.snapshot(), event.modifiersMask()) || cx.targetPartId() == TerminalView.SCROLLBAR) return;
        int code = cx.remainingScrollY() != 0 ? (cx.remainingScrollY() < 0 ? 64 : 65)
                : (cx.remainingScrollX() < 0 ? 66 : 67);
        c.session().sendMouse(code, col(c, cx.localX()), row(c, cx.localY()), false, event.modifiersMask());
        cx.consumeScrollDelta(cx.remainingScrollX(), cx.remainingScrollY());
        cx.preventDefault();
    }

    /// Captures one physical press and keeps its route stable across the viewport.
    @Override public void pointer(TerminalView c, RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        var action = e.action();
        if (action == PointerAction.SCROLL || pointer != -1 && pointer != e.pointerId()) return;
        int x = col(c, cx.localX()), y = row(c, cx.localY());
        int mods = e.modifiersMask();
        var dispatcher = c.runtime().inputDispatcher();
        if (action == PointerAction.DOWN) {
            c.requestFocus();
            if (cx.targetPartId() == TerminalView.SCROLLBAR) {
                scrolling = true;
                var thumb = c.thumb();
                grab = thumb.contains(cx.localX(), cx.localY()) ? cx.localY() - thumb.y() : thumb.height() / 2;
                dragThumb(c, cx.localY());
            } else if ((mods & (KeyEvent.CTRL | KeyEvent.META)) != 0 && c.openLink(x, y)) {
                return;
            } else if (report(c.snapshot(), mods)) {
                button = Math.clamp(e.button() - 1, 0, 2);
                c.session().sendMouse(button, x, y, false, mods);
            } else {
                if (e.button() > 1) return;
                int clicks = (Math.max(cx.clickCount(), 1) - 1) % 3 + 1;
                c.startSelection(x, y, clicks, (mods & KeyEvent.ALT) != 0);
                if (e.kind() == PointerKind.TOUCH) return;
                selecting = clicks == 1;
            }
            pointer = e.pointerId();
            dispatcher.setPointerCapture(pointer, c, cx.targetPartId());
        } else if (action == PointerAction.MOVE) {
            if (scrolling) dragThumb(c, cx.localY());
            else if (selecting) c.extendSelection(x, y);
            else if (report(c.snapshot(), mods)
                    && (c.snapshot().mouseMotion() || button >= 0 && c.snapshot().mouseDrag())) {
                c.session().sendMouse(32 + (button >= 0 ? button : 3), x, y, false, mods);
            }
        } else if (pointer != -1 && (action == PointerAction.UP || action == PointerAction.CANCEL)) {
            if (button >= 0) c.session().sendMouse(button, x, y, true, mods);
            else if (selecting && action == PointerAction.UP) c.extendSelection(x, y);
            dispatcher.releasePointerCapture(pointer);
            reset();
        }
    }

    /// Maps bounded thumb travel to retained history.
    private void dragThumb(TerminalView c, float y) {
        var pos = c.verticalScrollPosition();
        double track = c.trackHeight() - c.thumb().height();
        if (track > 0) pos.jumpTo((y - grab) * pos.maxScrollExtent() / track);
    }

    /// Preserves Ctrl+C as interrupt when no text is selected.
    @Override public void key(TerminalView c, RoutedEventContext<KeyEvent> cx) {
        var event = cx.event();
        var key = event.physicalKey();
        int mods = event.modifiersMask();
        boolean command = (mods & (KeyEvent.CTRL | KeyEvent.META)) != 0;
        boolean shift = (mods & KeyEvent.SHIFT) != 0;
        if (c.hasPreedit()) {
            if (event.action() == KeyAction.DOWN && key == PhysicalKey.ESCAPE) c.cancelPreedit();
        } else if (command && key == PhysicalKey.C && (shift || !c.selectedText().isEmpty())) {
            if (event.action() == KeyAction.DOWN) c.copySelection();
        } else if (command && key == PhysicalKey.V || shift && key == PhysicalKey.INSERT) {
            if (event.action() == KeyAction.DOWN) c.pasteClipboard();
        } else if (shift && (key == PhysicalKey.PAGE_UP || key == PhysicalKey.PAGE_DOWN)) {
            var axis = c.verticalScrollPosition();
            if (event.action() != KeyAction.UP) axis.scrollBy(axis.viewportExtent() * (key == PhysicalKey.PAGE_UP ? -1 : 1));
        } else if (!c.session().sendKey(event)) return;
        cx.preventDefault();
    }

    /// Supports keyboard-equivalent text insertion and accessible scrolling.
    @Override public boolean perform(TerminalView c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
        if (part == TerminalView.SCROLLBAR) {
            var axis = c.verticalScrollPosition();
            if (action == SemanticAction.SET_VALUE && arg instanceof Number n) axis.jumpTo(n.doubleValue());
            else if (action == SemanticAction.INCREMENT) return axis.scrollBy(c.cellHeight());
            else if (action == SemanticAction.DECREMENT) return axis.scrollBy(-c.cellHeight());
            else return false;
        } else if (action == SemanticAction.SET_TEXT && arg instanceof String text) c.pasteText(text);
        else if (action == SemanticAction.FOCUS || action == SemanticAction.CLICK) c.requestFocus();
        else return false;
        return true;
    }
}
