package org.glavo.oruto.widgets.osk;

import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.widgets.ButtonMatrixWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages virtual key and candidate focus without moving focus away from the text client.
@NotNullByDefault
final class OSKGamepadNavigator {
    /// Supplies the active layer and interaction environment.
    private final OSKKeyboardWidget keyboard;
    /// Dispatches the actions chosen by the virtual cursor.
    private final OSKInputDispatcher input;
    /// Virtual cursor row for gamepad navigation.
    private final Signal<Integer> cursorRow = Signal.of(0);
    /// Virtual cursor column for gamepad navigation.
    private final Signal<Integer> cursorCol = Signal.of(0);
    /// Highlighted candidate index in the IME bar, or {@code -1} when focus is on the keycap matrix.
    private final Signal<Integer> candidateCursor = Signal.of(-1);
    /// True once the gamepad cursor has moved or gamepad modality is active.
    private final BooleanSignal cursorActive = Signal.ofBoolean(false);
    /// Currently mounted matrix widget for the active layer.
    private @Nullable ButtonMatrixWidget activeMatrix;
    /// Currently mounted single-row candidate strip matrix, when candidates are non-empty.
    private @Nullable ButtonMatrixWidget activeCandidateStrip;

    /// Starts on the first key with the cursor hidden.
    OSKGamepadNavigator(OSKKeyboardWidget keyboard, OSKInputDispatcher input) {
        this.keyboard = keyboard;
        this.input = input;
    }

    /// Selects the first key of a newly activated layer.
    void reset() {
        cursorRow.set(0);
        cursorCol.set(0);
        candidateCursor.set(-1);
    }

    /// Returns focus to the matrix after the last candidate disappears.
    void clearCandidateCursor() {
        if (candidateCursor.peek() != -1) candidateCursor.set(-1);
    }

    /// Current gamepad virtual cursor row.
    int cursorRow() { return cursorRow.peek(); }

    /// Current gamepad virtual cursor column.
    int cursorCol() { return cursorCol.peek(); }

    /// Current highlighted IME candidate index, or {@code -1} when the cursor is on the keycap matrix.
    int candidateCursor() { return candidateCursor.peek(); }

    /// Activates the visual gamepad highlight cursor on the keycap matrix without stealing UI focus.
    void activateGamepadCursor() {
        cursorActive.set(true);
        syncCursorHighlight();
    }

    /// Handles a gamepad, remote, or rotary navigation event while the OSK is visible.
    /// Returns {@code true} when the event is consumed by the keyboard.
    boolean handleGamepadNavigation(UINavigationEvent event) {
        Objects.requireNonNull(event, "event");
        return switch (event.action()) {
            case UP, DOWN, LEFT, RIGHT, CONFIRM, CANCEL, SECONDARY, TERTIARY,
                 PAGE_PREV, PAGE_NEXT, MENU, VIEW, STEP_PREV, STEP_NEXT -> {
                if (!event.isPressedOrRepeat()) {
                    yield true;
                }
                applyGamepadNavigation(event);
                yield true;
            }
            default -> false;
        };
    }

    /// Applies one pressed or repeated navigation command without moving real focus off the text client.
    private void applyGamepadNavigation(UINavigationEvent event) {
        var list = input.candidates.peek();
        boolean hasCandidates = !list.isEmpty();
        switch (event.action()) {
            case UP -> {
                cursorActive.set(true);
                if (candidateCursor.peek() < 0 && cursorRow.peek() == 0 && hasCandidates) {
                    candidateCursor.set(0);
                    syncCursorHighlight();
                } else if (candidateCursor.peek() < 0) {
                    moveCursor(-1, 0);
                }
            }
            case DOWN -> {
                cursorActive.set(true);
                if (candidateCursor.peek() >= 0) {
                    candidateCursor.set(-1);
                    syncCursorHighlight();
                } else {
                    moveCursor(1, 0);
                }
            }
            case LEFT -> {
                cursorActive.set(true);
                if (candidateCursor.peek() >= 0 && hasCandidates) {
                    candidateCursor.set(Math.max(0, candidateCursor.peek() - 1));
                    syncCursorHighlight();
                } else {
                    moveCursor(0, -1);
                }
            }
            case RIGHT -> {
                cursorActive.set(true);
                if (candidateCursor.peek() >= 0 && hasCandidates) {
                    candidateCursor.set(Math.min(list.size() - 1, candidateCursor.peek() + 1));
                    syncCursorHighlight();
                } else {
                    moveCursor(0, 1);
                }
            }
            case CONFIRM -> {
                cursorActive.set(true);
                int idx = candidateCursor.peek();
                if (idx >= 0 && idx < list.size()) {
                    candidateCursor.set(-1);
                    input.selectCandidate(idx);
                    syncCursorHighlight();
                } else {
                    activateSelectedKey();
                }
            }
            case SECONDARY -> input.handleControl(OSKKeyAction.Control.BACKSPACE);
            case TERTIARY -> input.handleControl(OSKKeyAction.Control.SPACE);
            case PAGE_PREV -> {
                if (hasCandidates) {
                    cursorActive.set(true);
                    int cur = candidateCursor.peek();
                    candidateCursor.set(cur < 0 ? list.size() - 1 : Math.max(0, cur - 1));
                    syncCursorHighlight();
                } else {
                    input.handleControl(OSKKeyAction.Control.MOVE_LEFT);
                }
            }
            case PAGE_NEXT -> {
                if (hasCandidates) {
                    cursorActive.set(true);
                    int cur = candidateCursor.peek();
                    candidateCursor.set(cur < 0 ? 0 : Math.min(list.size() - 1, cur + 1));
                    syncCursorHighlight();
                } else {
                    input.handleControl(OSKKeyAction.Control.MOVE_RIGHT);
                }
            }
            case VIEW -> cycleLayerOrShift();
            case MENU -> input.submitAndDismiss();
            case CANCEL -> input.cancelOrDismiss();
            case STEP_PREV -> stepCursorLinear(-event.stepCount());
            case STEP_NEXT -> stepCursorLinear(event.stepCount());
            default -> {}
        }
    }

    /// Cycles to the next layer in the active layout, or toggles Shift when only one layer exists.
    private void cycleLayerOrShift() {
        var layers = keyboard.layout().layers();
        if (layers.size() <= 1) {
            input.handleControl(OSKKeyAction.Control.SHIFT);
            return;
        }
        String currentId = keyboard.activeLayerId();
        int idx = 0;
        for (int i = 0; i < layers.size(); i++) {
            if (layers.get(i).id().equals(currentId)) {
                idx = (i + 1) % layers.size();
                break;
            }
        }
        keyboard.switchLayer(layers.get(idx).id());
        syncCursorHighlight();
    }

    /// Steps the virtual cursor linearly across keycaps in reading order for rotary encoder entry.
    private void stepCursorLinear(int delta) {
        cursorActive.set(true);
        candidateCursor.set(-1);
        var rows = keyboard.currentLayer().rows();
        int curRow = Math.clamp(cursorRow.peek(), 0, rows.size() - 1);
        int curCol = Math.clamp(cursorCol.peek(), 0, rows.get(curRow).keys().size() - 1);
        int total = 0;
        int flat = 0;
        for (int r = 0; r < rows.size(); r++) {
            if (r == curRow) {
                flat = total + curCol;
            }
            total += rows.get(r).keys().size();
        }
        if (total == 0) {
            return;
        }
        int target = Math.clamp(flat + delta, 0, total - 1);
        int offset = 0;
        for (int r = 0; r < rows.size(); r++) {
            int size = rows.get(r).keys().size();
            if (target < offset + size) {
                cursorRow.set(r);
                cursorCol.set(target - offset);
                syncCursorHighlight();
                return;
            }
            offset += size;
        }
    }

    /// Moves the virtual gamepad keycap cursor within the active layer without stealing real UI focus.
    void moveCursor(int dRow, int dCol) {
        cursorActive.set(true);
        candidateCursor.set(-1);
        var layer = keyboard.currentLayer();
        var rows = layer.rows();
        int nextRow = Math.clamp(cursorRow.peek() + dRow, 0, rows.size() - 1);
        int maxCol = rows.get(nextRow).keys().size() - 1;
        int nextCol = Math.clamp(cursorCol.peek() + dCol, 0, maxCol);
        cursorRow.set(nextRow);
        cursorCol.set(nextCol);
        syncCursorHighlight();
    }

    /// Activates the keycap currently highlighted by the virtual gamepad cursor.
    void activateSelectedKey() {
        var layer = keyboard.currentLayer();
        var rows = layer.rows();
        int row = Math.clamp(cursorRow.peek(), 0, rows.size() - 1);
        var keys = rows.get(row).keys();
        int col = Math.clamp(cursorCol.peek(), 0, keys.size() - 1);
        input.pressKey(keys.get(col));
    }

    /// Releases all matrix references at unmount.
    void detach() {
        activeMatrix = null;
        activeCandidateStrip = null;
    }

    /// Highlights the current key when a new layer is built.
    void attachMatrix(ButtonMatrixWidget matrix) {
        activeMatrix = matrix;
        boolean show = visible() && candidateCursor.peek() < 0;
        matrix.highlightedId(show ? cellId(cursorRow.peek(), cursorCol.peek()) : null);
    }

    /// Highlights a selected candidate in a new strip, or clears the old strip reference.
    void attachCandidateStrip(@Nullable ButtonMatrixWidget strip, int size) {
        activeCandidateStrip = strip;
        if (strip == null) return;
        int index = candidateCursor.peek();
        strip.highlightedId(visible() && index >= 0 ? "cand_" + Math.clamp(index, 0, size - 1) : null);
    }

    /// Replays highlight changes when cursor or input modality signals change.
    void watchHighlight() {
        cursorActive.get();
        cursorRow.get();
        cursorCol.get();
        candidateCursor.get();
        keyboard.environment().get(Environment.INPUT_MODALITY);
        syncCursorHighlight();
    }

    /// Whether the user has activated the cursor or is currently using a gamepad.
    private boolean visible() {
        return cursorActive.peek() || keyboard.environment().get(Environment.INPUT_MODALITY) == InputModality.GAMEPAD;
    }

    /// Updates the highlighted cell on the active keycap matrix or candidate strip without touching real focus.
    private void syncCursorHighlight() {
        if (!keyboard.isMounted()) return;
        boolean show = visible();
        var list = input.candidates.peek();
        int candIdx = candidateCursor.peek();
        @Nullable var strip = activeCandidateStrip;
        @Nullable var matrix = activeMatrix;
        if (show && candIdx >= 0 && strip != null && !list.isEmpty()) {
            strip.highlightedId("cand_" + Math.clamp(candIdx, 0, list.size() - 1));
            if (matrix != null) matrix.highlightedId(null);
            return;
        }
        if (strip != null) strip.highlightedId(null);
        if (matrix != null) {
            matrix.highlightedId(show ? cellId(cursorRow.peek(), cursorCol.peek()) : null);
        }
    }

    /// Stable cell ID for a keycap position within a layer.
    static String cellId(int row, int col) {
        return "r" + row + "_c" + col;
    }
}
