package org.glavo.oruto.widgets.osk;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.LogicalKey;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.spi.ime.IMECompositionClause;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Routes key actions to the active text client and owns the keyboard's composition state.
@NotNullByDefault
final class OSKInputDispatcher {
    /// Provides the mounted runtime and active layer.
    private final OSKKeyboardWidget keyboard;
    /// Resolves the currently active text input client without changing focus.
    private final Supplier<@Nullable TextInputClient> targetResolver;
    /// Callback invoked when the user presses the dismiss key.
    private Runnable onDismiss = () -> {};
    /// Whether uppercase shift is active (one-shot or via caps lock).
    final BooleanSignal shifted = Signal.ofBoolean(false);
    /// Whether uppercase is locked on until toggled off.
    final BooleanSignal capsLocked = Signal.ofBoolean(false);
    /// Installed pure-Java input method engines.
    private @Unmodifiable List<OSKInputMethodEngine> engines = List.of(DirectOSKInputMethod.INSTANCE);
    /// Index of the active engine inside {@link #engines}.
    private final Signal<Integer> engineIndex = Signal.of(0);
    /// Current uncommitted preedit string owned by the active IME engine.
    final Signal<String> preedit = Signal.of("");
    /// Current candidate list produced by the active IME engine.
    final Signal<@Unmodifiable List<String>> candidates = Signal.of(List.of());

    /// Resolves the target anew for each action.
    OSKInputDispatcher(OSKKeyboardWidget keyboard, Supplier<@Nullable TextInputClient> targetResolver) {
        this.keyboard = keyboard;
        this.targetResolver = Objects.requireNonNull(targetResolver);
    }

    /// Registers the dismissal handler.
    void onDismiss(Runnable callback) {
        onDismiss = Objects.requireNonNull(callback);
    }

    /// Cancels the previous composition before installing the new engine list.
    void inputMethods(List<OSKInputMethodEngine> nextEngines) {
        Objects.requireNonNull(nextEngines);
        resetComposition();
        engines = nextEngines.isEmpty() ? List.of(DirectOSKInputMethod.INSTANCE) : List.copyOf(nextEngines);
        engineIndex.set(0);
    }

    /// Clears shift and caps lock when the layout changes.
    void resetModifiers() {
        shifted.set(false);
        capsLocked.set(false);
    }

    /// Currently active input method engine.
    OSKInputMethodEngine activeEngine() {
        int idx = Math.clamp(engineIndex.peek(), 0, engines.size() - 1);
        return engines.get(idx);
    }

    /// Commits pending composition, sends Enter, and dismisses the keyboard.
    void submitAndDismiss() {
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

    /// Cancels a pending composition or dismisses an idle keyboard.
    void cancelOrDismiss() {
        if (!preedit.peek().isEmpty()) {
            resetComposition();
        } else {
            onDismiss.run();
        }
    }

    /// Activates the supplied key specification immediately without changing keyboard focus.
    void pressKey(OSKKeySpec spec) {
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
                if (keyboard.layout().layer(layer.layerId()) != null) {
                    keyboard.switchLayer(layer.layerId());
                }
            }
            case OSKKeyAction.Control control -> handleControl(control);
        }
    }

    /// Selects and commits the candidate at {@code candidateIndex} from the active IME engine.
    void selectCandidate(int candidateIndex) {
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
    void resetComposition() {
        @Nullable var client = editableClient();
        boolean hadPreedit = !preedit.peek().isEmpty();
        clearCompositionState();
        activeEngine().reset();
        if (hadPreedit && client != null && !client.isPassword()) {
            client.applyIMEEvent(new IMEEvent(IMEEventKind.CANCEL, "", -1, -1, List.of(), 0, 0));
        }
    }

    /// Handles non-text actions including modifier toggles, editing controls, and IME cycling.
    void handleControl(OSKKeyAction.Control control) {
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
        if (next.candidates().isEmpty()) keyboard.clearCandidateCursor();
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
        if (!keyboard.isMounted()) {
            return;
        }
        var rt = keyboard.runtime();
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
        keyboard.clearCandidateCursor();
    }
}
