package org.glavo.oruto.widgets.osk;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.LogicalKey;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.ime.IMECompositionClause;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.widgets.ButtonMatrixCell;
import org.glavo.oruto.widgets.ButtonMatrixRow;
import org.glavo.oruto.widgets.ButtonMatrixSelectionMode;
import org.glavo.oruto.widgets.ButtonMatrixStyle;
import org.glavo.oruto.widgets.ButtonMatrixWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Theme-aware, non-focus-stealing virtual on-screen keyboard backed by a single
/// {@link ButtonMatrixWidget} with pluggable IME candidate bar and gamepad cursor navigation.
@NotNullByDefault
public final class OSKKeyboardWidget extends Component {
    /// Initial delay before repeating a held repeatable key (delegated to {@link ButtonMatrixWidget}).
    public static final Duration REPEAT_INITIAL_DELAY = ButtonMatrixWidget.REPEAT_INITIAL_DELAY;
    /// Interval between repeated activations while a repeatable key remains held.
    public static final Duration REPEAT_INTERVAL = ButtonMatrixWidget.REPEAT_INTERVAL;

    /// Immutable snapshot identifying a keyboard matrix configuration.
    @NotNullByDefault
    private record MatrixState(OSKLayerSpec layer, boolean shifted) {}

    /// Resolves the currently active text input client without changing focus.
    private final Supplier<@Nullable TextInputClient> targetResolver;
    /// Callback invoked when the user presses the dismiss key.
    private Runnable onDismiss = () -> {};
    /// Active keyboard layout definition.
    private final Signal<OSKLayout> layout;
    /// Currently selected layer identifier within {@link #layout}.
    private final Signal<String> layerId;
    /// Whether uppercase shift is active (one-shot or via caps lock).
    private final BooleanSignal shifted = Signal.ofBoolean(false);
    /// Whether uppercase is locked on until toggled off.
    private final BooleanSignal capsLocked = Signal.ofBoolean(false);
    /// Installed pure-Java input method engines.
    private @Unmodifiable List<OSKInputMethodEngine> engines = List.of(DirectOSKInputMethod.INSTANCE);
    /// Index of the active engine inside {@link #engines}.
    private final Signal<Integer> engineIndex = Signal.of(0);
    /// Current uncommitted preedit string owned by the active IME engine.
    private final Signal<String> preedit = Signal.of("");
    /// Current candidate list produced by the active IME engine.
    private final Signal<@Unmodifiable List<String>> candidates = Signal.of(List.of());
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
    /// Maps cell IDs in {@link #activeMatrix} back to their {@link OSKKeySpec}.
    private Map<String, OSKKeySpec> activeSpecs = Map.of();

    /// Creates a keyboard targeting the client supplied by {@code targetResolver} with the default QWERTY layout.
    public OSKKeyboardWidget(Supplier<@Nullable TextInputClient> targetResolver) {
        this(targetResolver, OSKLayouts.qwerty());
    }

    /// Creates a keyboard targeting the client supplied by {@code targetResolver} with an initial layout.
    public OSKKeyboardWidget(Supplier<@Nullable TextInputClient> targetResolver, OSKLayout initialLayout) {
        this.targetResolver = Objects.requireNonNull(targetResolver);
        this.layout = Signal.of(Objects.requireNonNull(initialLayout));
        this.layerId = Signal.of(initialLayout.defaultLayerId());
        focusable(false);
        semanticName("On-Screen Keyboard");
        style(s -> s.set(StyleKey.PADDING_INLINE, 6f).set(StyleKey.PADDING_BLOCK, 6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(palette().surfaceSubtle()))
                .bind(StyleKey.BORDER_COLOR, () -> isEPaper() ? palette().borderStrong() : palette().border())
                .borderWidth(1));
    }

    /// Exposes the keyboard container as a semantic group.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.GROUP;
    }

    /// Creates a standalone keyboard whose target defaults to the focused widget in its owning runtime.
    public static OSKKeyboardWidget create() {
        var holder = new OSKKeyboardWidget[1];
        var keyboard = new OSKKeyboardWidget(() -> {
            var self = holder[0];
            if (self == null || !self.isMounted()) {
                return null;
            }
            var focus = self.runtime().focusManager().currentFocus();
            return focus != null && focus.widget() instanceof TextInputClient client ? client : null;
        });
        holder[0] = keyboard;
        return keyboard;
    }

    /// Sets the callback invoked when the dismiss key is pressed.
    public OSKKeyboardWidget onDismiss(Runnable callback) {
        checkMutation();
        this.onDismiss = Objects.requireNonNull(callback);
        return this;
    }

    /// Replaces the installed input method engines (empty list reverts to {@link DirectOSKInputMethod#INSTANCE}).
    public OSKKeyboardWidget inputMethods(List<OSKInputMethodEngine> nextEngines) {
        checkMutation();
        Objects.requireNonNull(nextEngines);
        resetComposition();
        engines = nextEngines.isEmpty() ? List.of(DirectOSKInputMethod.INSTANCE) : List.copyOf(nextEngines);
        engineIndex.set(0);
        return this;
    }

    /// Switches the active keyboard layout and resets layer/cursor/shift state.
    public OSKKeyboardWidget setLayout(OSKLayout nextLayout) {
        checkMutation();
        Objects.requireNonNull(nextLayout);
        if (layout.peek().equals(nextLayout)) {
            return this;
        }
        layout.set(nextLayout);
        layerId.set(nextLayout.defaultLayerId());
        shifted.set(false);
        capsLocked.set(false);
        cursorRow.set(0);
        cursorCol.set(0);
        candidateCursor.set(-1);
        return this;
    }

    /// Currently active layout.
    public OSKLayout layout() { return layout.peek(); }

    /// Currently active layer identifier.
    public String activeLayerId() { return layerId.peek(); }

    /// Currently active input method engine.
    public OSKInputMethodEngine activeEngine() {
        int idx = Math.clamp(engineIndex.peek(), 0, engines.size() - 1);
        return engines.get(idx);
    }

    /// Reactive current preedit string.
    public ReadableSignal<String> preedit() { return preedit; }

    /// Reactive candidate list emitted by the active input method engine.
    public ReadableSignal<@Unmodifiable List<String>> candidates() { return candidates; }

    /// Whether shift (one-shot or caps lock) is currently engaged.
    public ReadableBooleanSignal isShifted() { return shifted; }

    /// Whether caps lock is currently engaged.
    public ReadableBooleanSignal isCapsLocked() { return capsLocked; }

    /// Current gamepad virtual cursor row.
    public int cursorRow() { return cursorRow.peek(); }

    /// Current gamepad virtual cursor column.
    public int cursorCol() { return cursorCol.peek(); }

    /// Current highlighted IME candidate index, or {@code -1} when the cursor is on the keycap matrix.
    public int candidateCursor() { return candidateCursor.peek(); }

    /// Activates the visual gamepad highlight cursor on the keycap matrix without stealing UI focus.
    public void activateGamepadCursor() {
        cursorActive.set(true);
        syncCursorHighlight();
    }

    /// Handles a gamepad, remote, or rotary navigation event while the OSK is visible.
    /// Returns {@code true} when the event is consumed by the keyboard.
    public boolean handleGamepadNavigation(UINavigationEvent event) {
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
        var list = candidates.peek();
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
                    selectCandidate(idx);
                    syncCursorHighlight();
                } else {
                    activateSelectedKey();
                }
            }
            case SECONDARY -> handleBackspace();
            case TERTIARY -> handleControl(OSKKeyAction.Control.SPACE);
            case PAGE_PREV -> {
                if (hasCandidates) {
                    cursorActive.set(true);
                    int cur = candidateCursor.peek();
                    candidateCursor.set(cur < 0 ? list.size() - 1 : Math.max(0, cur - 1));
                    syncCursorHighlight();
                } else {
                    handleControl(OSKKeyAction.Control.MOVE_LEFT);
                }
            }
            case PAGE_NEXT -> {
                if (hasCandidates) {
                    cursorActive.set(true);
                    int cur = candidateCursor.peek();
                    candidateCursor.set(cur < 0 ? 0 : Math.min(list.size() - 1, cur + 1));
                    syncCursorHighlight();
                } else {
                    handleControl(OSKKeyAction.Control.MOVE_RIGHT);
                }
            }
            case VIEW -> cycleLayerOrShift();
            case MENU -> {
                @Nullable var client = editableClient();
                if (client != null && !client.isPassword() && !preedit.peek().isEmpty()) {
                    commitPendingPreedit(client);
                }
                if (client != null) {
                    dispatchKey(PhysicalKey.ENTER, null, 0);
                }
                clearCompositionState();
                onDismiss.run();
            }
            case CANCEL -> {
                if (!preedit.peek().isEmpty()) {
                    resetComposition();
                } else {
                    onDismiss.run();
                }
            }
            case STEP_PREV -> stepCursorLinear(-event.stepCount());
            case STEP_NEXT -> stepCursorLinear(event.stepCount());
            default -> {}
        }
    }

    /// Cycles to the next layer in the active layout, or toggles Shift when only one layer exists.
    private void cycleLayerOrShift() {
        var layers = layout.peek().layers();
        if (layers.size() <= 1) {
            handleControl(OSKKeyAction.Control.SHIFT);
            return;
        }
        String currentId = layerId.peek();
        int idx = 0;
        for (int i = 0; i < layers.size(); i++) {
            if (layers.get(i).id().equals(currentId)) {
                idx = (i + 1) % layers.size();
                break;
            }
        }
        layerId.set(layers.get(idx).id());
        cursorRow.set(0);
        cursorCol.set(0);
        candidateCursor.set(-1);
        syncCursorHighlight();
    }

    /// Steps the virtual cursor linearly across keycaps in reading order for rotary encoder entry.
    private void stepCursorLinear(int delta) {
        cursorActive.set(true);
        candidateCursor.set(-1);
        var rows = currentLayer().rows();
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
    public void moveCursor(int dRow, int dCol) {
        cursorActive.set(true);
        candidateCursor.set(-1);
        var layer = currentLayer();
        var rows = layer.rows();
        int nextRow = Math.clamp(cursorRow.peek() + dRow, 0, rows.size() - 1);
        int maxCol = rows.get(nextRow).keys().size() - 1;
        int nextCol = Math.clamp(cursorCol.peek() + dCol, 0, maxCol);
        cursorRow.set(nextRow);
        cursorCol.set(nextCol);
        syncCursorHighlight();
    }

    /// Activates the keycap currently highlighted by the virtual gamepad cursor.
    public void activateSelectedKey() {
        var layer = currentLayer();
        var rows = layer.rows();
        int row = Math.clamp(cursorRow.peek(), 0, rows.size() - 1);
        var keys = rows.get(row).keys();
        int col = Math.clamp(cursorCol.peek(), 0, keys.size() - 1);
        pressKey(keys.get(col));
    }

    /// Activates the supplied key specification immediately without changing keyboard focus.
    public void pressKey(OSKKeySpec spec) {
        Objects.requireNonNull(spec);
        switch (spec.action()) {
            case OSKKeyAction.Text text -> {
                String emitted = spec.effectiveLabel(shifted.peek());
                if (emitted.isEmpty()) {
                    emitted = text.value();
                }
                deliverText(emitted);
                if (shifted.peek() && !capsLocked.peek()) {
                    shifted.set(false);
                }
            }
            case OSKKeyAction.SwitchLayer layer -> {
                if (layout.peek().layer(layer.layerId()) != null) {
                    layerId.set(layer.layerId());
                    cursorRow.set(0);
                    cursorCol.set(0);
                    candidateCursor.set(-1);
                }
            }
            case OSKKeyAction.Control control -> handleControl(control);
        }
    }

    /// Selects and commits the candidate at {@code candidateIndex} from the active IME engine.
    public void selectCandidate(int candidateIndex) {
        @Nullable var client = editableClient();
        if (client == null || client.isPassword()) {
            clearCompositionState();
            return;
        }
        var current = preedit.peek();
        if (current.isEmpty()) {
            return;
        }
        var engine = activeEngine();
        var next = engine.selectCandidate(current, candidateIndex);
        applyEngineState(client, current, next);
    }

    /// Clears pending preedit/candidates and resets the active input method engine.
    public void resetComposition() {
        @Nullable var client = editableClient();
        boolean hadPreedit = !preedit.peek().isEmpty();
        clearCompositionState();
        activeEngine().reset();
        if (hadPreedit && client != null && !client.isPassword()) {
            client.applyIMEEvent(new IMEEvent(IMEEventKind.CANCEL, "", -1, -1, List.of(), 0, 0));
        }
    }

    /// Cleans up matrix references on unmount.
    @Override protected void onUnmount() {
        activeMatrix = null;
        activeCandidateStrip = null;
        activeSpecs = Map.of();
        super.onUnmount();
    }

    /// Tracks gamepad cursor highlight updates reactively while mounted.
    @Override protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            cursorActive.get();
            cursorRow.get();
            cursorCol.get();
            candidateCursor.get();
            environment().get(Environment.INPUT_MODALITY);
            syncCursorHighlight();
        });
    }

    /// Updates the highlighted cell on the active keycap matrix or candidate strip without touching real focus.
    private void syncCursorHighlight() {
        if (!isMounted()) return;
        boolean show = cursorActive.peek()
                || environment().get(Environment.INPUT_MODALITY) == InputModality.GAMEPAD;
        var list = candidates.peek();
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
    private static String cellId(int row, int col) {
        return "r" + row + "_c" + col;
    }

    /// Handles non-text actions including modifier toggles, editing controls, and IME cycling.
    private void handleControl(OSKKeyAction.Control control) {
        switch (control) {
            case SHIFT -> {
                if (capsLocked.peek()) {
                    capsLocked.set(false);
                    shifted.set(false);
                } else if (shifted.peek()) {
                    capsLocked.set(true);
                    shifted.set(true);
                } else {
                    shifted.set(true);
                }
            }
            case CAPS_LOCK -> {
                boolean next = !capsLocked.peek();
                capsLocked.set(next);
                shifted.set(next);
            }
            case BACKSPACE -> handleBackspace();
            case SPACE -> {
                @Nullable var client = editableClient();
                if (client == null) return;
                if (!client.isPassword() && !preedit.peek().isEmpty()) {
                    commitPendingPreedit(client);
                } else if (client.isPassword()) {
                    dispatchKey(PhysicalKey.SPACE, " ", 0);
                } else {
                    commitIME(client, " ");
                }
            }
            case ENTER -> {
                @Nullable var client = editableClient();
                if (client == null) return;
                if (!client.isPassword() && !preedit.peek().isEmpty()) {
                    commitPendingPreedit(client);
                } else {
                    dispatchKey(PhysicalKey.ENTER, null, 0);
                }
            }
            case TAB -> dispatchKey(PhysicalKey.TAB, null, 0);
            case MOVE_LEFT -> dispatchKey(PhysicalKey.LEFT, null, 0);
            case MOVE_RIGHT -> dispatchKey(PhysicalKey.RIGHT, null, 0);
            case CYCLE_INPUT_METHOD -> {
                if (engines.size() > 1) {
                    @Nullable var client = editableClient();
                    if (client != null && !client.isPassword() && !preedit.peek().isEmpty()) {
                        commitPendingPreedit(client);
                    }
                    activeEngine().reset();
                    clearCompositionState();
                    engineIndex.set((engineIndex.peek() + 1) % engines.size());
                }
            }
            case DISMISS -> {
                resetComposition();
                onDismiss.run();
            }
        }
    }

    /// Delivers printable text directly for passwords/direct mode, or feeds the active IME engine.
    private void deliverText(String value) {
        @Nullable var client = editableClient();
        if (client == null) {
            return;
        }
        // Password privacy: never feed keystrokes to an IME engine or display candidate suggestions.
        if (client.isPassword()) {
            clearCompositionState();
            dispatchKey(PhysicalKey.UNKNOWN, value, 0);
            return;
        }
        var engine = activeEngine();
        if (engine == DirectOSKInputMethod.INSTANCE) {
            clearCompositionState();
            commitIME(client, value);
            return;
        }
        String current = preedit.peek();
        var next = engine.onText(current, value);
        applyEngineState(client, current, next);
    }

    /// Handles backspace against active preedit first, otherwise dispatches a physical BACKSPACE key.
    private void handleBackspace() {
        @Nullable var client = editableClient();
        if (client == null) {
            return;
        }
        if (!client.isPassword() && !preedit.peek().isEmpty()) {
            String current = preedit.peek();
            var next = activeEngine().onBackspace(current);
            applyEngineState(client, current, next);
            return;
        }
        dispatchKey(PhysicalKey.BACKSPACE, null, 0);
    }

    /// Commits any pending composition using the active engine.
    private void commitPendingPreedit(TextInputClient client) {
        String current = preedit.peek();
        if (current.isEmpty()) {
            return;
        }
        var next = activeEngine().commitPreedit(current);
        applyEngineState(client, current, next);
    }

    /// Synchronizes UI candidate state and delivers IME events to the focused client.
    private void applyEngineState(TextInputClient client, String previousPreedit, OSKInputState next) {
        @Nullable String committed = next.committedText();
        if (committed != null && !committed.isEmpty()) {
            commitIME(client, committed);
        }
        String nextPreedit = next.preedit();
        preedit.set(nextPreedit);
        candidates.set(next.candidates());
        if (next.candidates().isEmpty() && candidateCursor.peek() != -1) {
            candidateCursor.set(-1);
        }
        if (!nextPreedit.isEmpty()) {
            client.applyIMEEvent(new IMEEvent(
                    IMEEventKind.UPDATE_PREEDIT,
                    nextPreedit,
                    -1,
                    -1,
                    List.of(new IMECompositionClause(0, nextPreedit.length(), true)),
                    nextPreedit.length(),
                    nextPreedit.length()
            ));
        } else if (!previousPreedit.isEmpty() && (committed == null || committed.isEmpty())) {
            client.applyIMEEvent(new IMEEvent(IMEEventKind.CANCEL, "", -1, -1, List.of(), 0, 0));
        }
    }

    /// Sends a single confirmed commit event to a non-password {@link TextInputClient}.
    private static void commitIME(TextInputClient client, String text) {
        client.applyIMEEvent(new IMEEvent(
                IMEEventKind.COMMIT,
                text,
                -1,
                -1,
                List.of(),
                text.length(),
                text.length()
        ));
    }

    /// Dispatches a synthetic DOWN + UP key transition through the owning runtime's dispatcher.
    private void dispatchKey(PhysicalKey key, @Nullable String text, int modifiers) {
        if (!isMounted()) {
            return;
        }
        var rt = runtime();
        long now = rt.deadlines().nowNanos();
        @Nullable var logical = text != null && !text.isEmpty()
                ? LogicalKey.of(text)
                : LogicalKey.named(key);
        rt.inputDispatcher().dispatchOrEnqueue(new KeyEvent(KeyAction.DOWN, key, logical, null, false, text, modifiers, now));
        rt.inputDispatcher().dispatchOrEnqueue(new KeyEvent(KeyAction.UP, key, logical, null, false, text, modifiers, now));
    }

    /// Returns the resolved target client if mounted and accepting edits.
    private @Nullable TextInputClient editableClient() {
        @Nullable var client = targetResolver.get();
        return client != null && client.acceptsEdits() ? client : null;
    }

    /// Clears local reactive preedit and candidate signals.
    private void clearCompositionState() {
        if (!preedit.peek().isEmpty()) preedit.set("");
        if (!candidates.peek().isEmpty()) candidates.set(List.of());
        if (candidateCursor.peek() != -1) candidateCursor.set(-1);
    }

    /// Resolves the currently active layer spec, falling back to the layout default.
    private OSKLayerSpec currentLayer() {
        @Nullable var layer = layout.peek().layer(layerId.peek());
        return layer != null ? layer : layout.peek().defaultLayer();
    }

    /// Active theme snapshot.
    private Theme theme() { return Theme.from(environment()); }

    /// Active theme palette.
    private ThemePalette palette() { return theme().palette(); }

    /// Whether the surface targets an e-paper medium requiring crisp borders and zero shadows.
    private boolean isEPaper() { return environment().get(Environment.DISPLAY_MEDIUM) == DisplayMedium.E_PAPER; }

    /// Builds the optional candidate bar and single {@link ButtonMatrixWidget} key grid.
    @Override protected Widget build(BuildContext cx) {
        var candidateStrip = SwitchWidget.of(
                candidates,
                list -> {
                    if (list.isEmpty()) {
                        activeCandidateStrip = null;
                        return BoxWidget.create();
                    }
                    return buildCandidateBar(list);
                }
        );
        var grid = SwitchWidget.of(
                Signal.computed(() -> {
                    var active = layout.get();
                    var id = layerId.get();
                    @Nullable var layer = active.layer(id);
                    return new MatrixState(layer != null ? layer : active.defaultLayer(), shifted.get());
                }),
                this::buildLayerMatrix
        );
        return FlexWidget.create(FlexDirection.BLOCK).gap(4).children(candidateStrip, grid);
    }

    /// Builds the clickable horizontal candidate strip backed by a single-row {@link ButtonMatrixWidget}.
    private Widget buildCandidateBar(@Unmodifiable List<String> list) {
        var preeditLabel = TextWidget.bind(preedit::get);
        preeditLabel.focusable(false);
        preeditLabel.style(s -> s.set(StyleKey.PADDING_BLOCK, 4f).set(StyleKey.PADDING_INLINE, 6f)
                .bind(StyleKey.FONT_SIZE, () -> theme().metrics().fontSm())
                .bind(StyleKey.FOREGROUND, () -> palette().accent()));
        var cells = new ArrayList<ButtonMatrixCell>(list.size());
        for (int i = 0; i < list.size(); i++) {
            String word = list.get(i);
            cells.add(ButtonMatrixCell.of("cand_" + i, word).accessibleName(word));
        }
        var strip = ButtonMatrixWidget.of(List.of(ButtonMatrixRow.of(cells)))
                .style(ButtonMatrixStyle.SEPARATED)
                .size(ControlSize.S)
                .gaps(4f, 4f)
                .focusOnPress(false)
                .slideSelection(false)
                .onActivate(id -> {
                    if (id.startsWith("cand_")) {
                        selectCandidate(Integer.parseInt(id.substring(5)));
                    }
                });
        strip.focusable(false);
        activeCandidateStrip = strip;
        boolean show = cursorActive.peek()
                || environment().get(Environment.INPUT_MODALITY) == InputModality.GAMEPAD;
        int candIdx = candidateCursor.peek();
        strip.highlightedId(show && candIdx >= 0 ? "cand_" + Math.clamp(candIdx, 0, list.size() - 1) : null);
        var row = FlexWidget.create(FlexDirection.INLINE).gap(4).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(preeditLabel, FlexLayoutData.grow(1f).applyTo(strip));
        row.focusable(false);
        return row;
    }

    /// Maps one {@link OSKLayerSpec} onto a single {@link ButtonMatrixWidget} with weighted cells,
    /// built-in hold-to-repeat, checked modifier keys, and non-focus-stealing activation.
    private Widget buildLayerMatrix(MatrixState state) {
        var layer = state.layer();
        boolean isShifted = state.shifted();
        var specMap = new HashMap<String, OSKKeySpec>();
        var matrixRows = new ArrayList<ButtonMatrixRow>(layer.rows().size());
        var shiftIds = new ArrayList<String>();
        var capsIds = new ArrayList<String>();
        var rows = layer.rows();
        for (int r = 0; r < rows.size(); r++) {
            var keys = rows.get(r).keys();
            var cells = new ArrayList<ButtonMatrixCell>(keys.size());
            for (int c = 0; c < keys.size(); c++) {
                var spec = keys.get(c);
                String id = cellId(r, c);
                specMap.put(id, spec);
                boolean isShift = spec.action() == OSKKeyAction.SHIFT;
                boolean isCaps = spec.action() == OSKKeyAction.CAPS_LOCK;
                if (isShift) shiftIds.add(id);
                if (isCaps) capsIds.add(id);
                var cell = ButtonMatrixCell.of(id, spec.effectiveLabel(isShifted))
                        .weight(spec.widthWeight())
                        .repeatable(spec.repeatable())
                        .checkable(isShift || isCaps)
                        .accessibleName(spec.accessibleName(isShifted));
                if (spec.action() == OSKKeyAction.ENTER) {
                    cell = cell.variant(ControlVariant.ACCENT);
                }
                cells.add(cell);
            }
            matrixRows.add(ButtonMatrixRow.of(cells));
        }
        var checkedIds = Signal.computed(() -> {
            var active = new HashSet<String>();
            if (shifted.get()) active.addAll(shiftIds);
            if (capsLocked.get()) active.addAll(capsIds);
            return Set.copyOf(active);
        });
        var matrix = ButtonMatrixWidget.of(matrixRows)
                .style(ButtonMatrixStyle.SEPARATED)
                .selectionMode(ButtonMatrixSelectionMode.NONE)
                .size(ControlSize.M)
                .gaps(4f, 4f)
                .focusOnPress(false)
                .slideSelection(false)
                .checkedIds(checkedIds, ignored -> {})
                .onActivate(id -> {
                    @Nullable var spec = activeSpecs.get(id);
                    if (spec != null) pressKey(spec);
                });
        matrix.focusable(false);
        activeMatrix = matrix;
        activeSpecs = specMap;
        boolean show = (cursorActive.peek()
                || environment().get(Environment.INPUT_MODALITY) == InputModality.GAMEPAD)
                && candidateCursor.peek() < 0;
        matrix.highlightedId(show ? cellId(cursorRow.peek(), cursorCol.peek()) : null);
        return matrix;
    }
}
