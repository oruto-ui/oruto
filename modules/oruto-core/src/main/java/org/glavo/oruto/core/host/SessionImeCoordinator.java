package org.glavo.oruto.core.host;

import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.ime.ImeAnchor;
import org.glavo.oruto.spi.ime.ImeInputCapability;
import org.glavo.oruto.spi.ime.ImeInputMode;
import org.glavo.oruto.spi.ime.ImeInputOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages native and remote IME editor binding, session fencing, visual anchor updates,
/// surrounding text delivery, and primary text-editing clipboard shortcuts.
@NotNullByDefault
final class SessionImeCoordinator {
    /// Detects macOS command shortcuts independently of Linux/Windows Control.
    private static final boolean MAC_OS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).contains("mac");

    /// Platform host owning the event loop for asynchronous clipboard completions.
    private final PlatformHost host;
    /// Single-writer UI runtime owning focus state.
    private final UiRuntime ui;
    /// Native input method adapter for this surface.
    private final @Nullable ImeInputCapability ime;
    /// Optional native clipboard used by text-editing shortcuts.
    private final @Nullable ClipboardCapability clipboard;
    /// Executes deferred callbacks inside the owning session's guarded input path.
    private final Consumer<Runnable> input;
    /// Reports whether the owning session has begun closing.
    private final BooleanSupplier isClosed;
    /// Reads the latest presented visual pose.
    private final Supplier<PresentedVisualPose> presentation;
    /// Resolves the hit-test snapshot matching a presented pose.
    private final Function<PresentedVisualPose, @Nullable HitTestSnapshot> presentedHits;

    /// Optional browser input method adapter, detached with the last controller.
    private @Nullable ImeInputCapability remoteIme;
    /// Field owning the active composition session.
    private @Nullable TextInputClient editor;
    /// Mode options used to activate the current context.
    private @Nullable ImeInputOptions imeOptions;
    /// Session identity held by active IME callbacks.
    private long imeSession;
    /// Suppresses owner IME binding while an owned non-activating popup is open.
    private boolean suspended;

    /// Creates an IME and text-shortcut coordinator for a single window or popup session.
    SessionImeCoordinator(PlatformHost host, UiRuntime ui, @Nullable ImeInputCapability ime,
                          @Nullable ClipboardCapability clipboard, Consumer<Runnable> input,
                          BooleanSupplier isClosed, Supplier<PresentedVisualPose> presentation,
                          Function<PresentedVisualPose, @Nullable HitTestSnapshot> presentedHits) {
        this.host = host;
        this.ui = ui;
        this.ime = ime;
        this.clipboard = clipboard;
        this.input = input;
        this.isClosed = isClosed;
        this.presentation = presentation;
        this.presentedHits = presentedHits;
    }

    /// Registers focus tracking and deactivates any initial native IME state.
    void initialize() {
        if (ime != null) {
            ui.focusManager().setFocusListener(this::syncEditor);
            ime.setActive(false, ImeInputMode.TEXT);
        }
    }

    /// Detaches the focus listener during constructor rollback.
    void detachFocusListener() {
        if (ime != null) ui.focusManager().setFocusListener(null);
    }

    /// Installs or removes a remote IME adapter without affecting native clipboard ownership.
    void setRemoteIme(@Nullable ImeInputCapability remote) {
        if (remoteIme != null) disconnectEditor(remoteIme);
        remoteIme = remote;
        if (ime == null) ui.focusManager().setFocusListener(remoteIme == null ? null : this::syncEditor);
        if (remoteIme == null && ime == null) editor = null;
        if (remoteIme != null) {
            if (editor != null && editor == focusedEditor()) connectEditor(remoteIme, editor, imeSession);
            else syncEditor();
            if (editor != null) remoteIme.updateAnchor(visualAnchor(editor, presentation.get()));
        }
    }

    /// Synchronizes IME state, surrounding text, and anchor geometry after a logical commit.
    void onCommit(PresentedVisualPose visual) {
        if (ime == null && remoteIme == null) return;
        syncEditor();
        if (editor != null) {
            if (ime != null && imeOptions != null && imeOptions.mode() != ImeInputMode.PASSWORD
                    && !editor.isPassword() && ime.needsSurroundingText()) {
                editor.supplySurroundingText(ime);
            }
            updateAnchor(editor, visual);
        }
    }

    /// Follows independent visual pose updates without scheduling a logical commit.
    void onVisualPoseChanged(PresentedVisualPose visual) {
        if (ime == null && remoteIme == null) return;
        syncEditor();
        if (editor != null) updateAnchor(editor, visual);
    }

    /// Only an enabled field in the current modal scope may accept native edits.
    @Nullable TextInputClient focusedEditor() {
        @Nullable var target = ui.focusManager().currentFocus();
        @Nullable var hits = ui.lastHitTestSnapshot();
        return target != null && target.widget() instanceof TextInputClient field && hits != null
                && !hits.isBlocked(target.widget(), null, ui.visualPose()) && field.acceptsEdits() ? field : null;
    }

    /// Focused text input in the current modal scope, including read-only fields for copy and select-all.
    private @Nullable TextInput focusedTextInput() {
        @Nullable var target = ui.focusManager().currentFocus();
        @Nullable var hits = ui.lastHitTestSnapshot();
        return target != null && target.widget() instanceof TextInput field && hits != null
                && field.isMounted() && !hits.isBlocked(target.widget(), null, ui.visualPose()) ? field : null;
    }

    /// Suspends or resumes IME binding on this session without changing focused widget state.
    void setSuspended(boolean value) {
        if (suspended == value) return;
        suspended = value;
        syncEditor();
    }

    /// Disconnects the old listener before cancellation can send synchronous messages.
    void syncEditor() {
        if (ime == null && remoteIme == null) return;
        @Nullable TextInputClient next = isClosed.getAsBoolean() || suspended ? null : focusedEditor();
        @Nullable var options = next == null ? null : next.imeInputOptions();
        if (editor == next && (next == null || Objects.equals(options, imeOptions) && next.sessionId() == imeSession)) {
            return;
        }
        if (editor != null) {
            if (ime != null) disconnectEditor(ime);
            if (remoteIme != null) disconnectEditor(remoteIme);
        }
        editor = next;
        imeOptions = options;
        if (next == null) return;

        long connection = next.sessionId();
        imeSession = connection;
        if (ime != null) connectEditor(ime, next, connection);
        if (remoteIme != null) connectEditor(remoteIme, next, connection);
    }

    /// Cancels only after detaching callbacks from the previous editor.
    private static void disconnectEditor(ImeInputCapability adapter) {
        adapter.setListener(null);
        adapter.cancelComposition();
        adapter.setActive(false, ImeInputMode.TEXT);
    }

    /// Rejects edits that outlive the focused editor session.
    private void connectEditor(ImeInputCapability adapter, TextInputClient next, long connection) {
        adapter.setListener(event -> input.accept(() -> {
            if (next == focusedEditor() && next.sessionId() == connection) next.applyImeEvent(event);
        }));
        adapter.setActive(true, Objects.requireNonNull(imeOptions));
        if (next instanceof Widget widget && widget.layoutGeometry() != null && ui.lastHitTestSnapshot() != null
                && ui.lastHitTestSnapshot().entry(widget, null) != null) {
            adapter.updateAnchor(visualAnchor(next, presentation.get()));
        }
    }

    /// Resolves both native and remote insertion rectangles against the same displayed pose.
    private void updateAnchor(TextInputClient client, PresentedVisualPose visual) {
        var anchor = visualAnchor(client, visual);
        if (ime != null) ime.updateAnchor(anchor);
        if (remoteIme != null) remoteIme.updateAnchor(anchor);
    }

    /// Editor geometry already includes layout and scroll translations in viewport units.
    private ImeAnchor visualAnchor(TextInputClient client, PresentedVisualPose visual) {
        var anchor = client.imeAnchor();
        @Nullable var hits = presentedHits.apply(visual);
        if (hits == null || !hits.hasVisualTransforms() || !(client instanceof Widget widget)) return anchor;
        var target = anchor.targetClauseLogical();
        return new ImeAnchor(target.isEmpty() ? target : hits.projectBounds(widget, target, visual.pose()),
                hits.projectBounds(widget, anchor.caretLogical(), visual.pose()), anchor.orientation());
    }

    /// Retains the source selection until the platform accepts the copy.
    boolean handleShortcut(KeyEvent event) {
        if (event.action() == KeyAction.UP) return false;
        int primary = MAC_OS ? KeyEvent.META : KeyEvent.CTRL;
        if (event.modifiersMask() != primary) return false;
        if (!(focusedTextInput() instanceof TextInput field) || field.hasPreedit()) return false;
        boolean cutOrPaste = event.physicalKey() == PhysicalKey.X || event.physicalKey() == PhysicalKey.V;
        if (cutOrPaste && !field.acceptsEdits()) return field.isReadOnly();
        int start = field.selectionStartUtf16(), end = field.selectionEndUtf16();
        long revision = field.editRevision(), connection = field.sessionId();
        switch (event.physicalKey()) {
            case A -> {
                field.select(0, field.text().length());
                return true;
            }
            case C, X -> {
                if (clipboard == null) return false;
                if (!field.isPassword() && start < end) {
                    clipboard.write(DataTransfer.ofText(field.text().substring(start, end)));
                    if (event.physicalKey() == PhysicalKey.X) {
                        paste(field, connection, revision, start, end, "");
                    }
                }
            }
            case V -> {
                if (clipboard == null) return false;
                clipboard.readAsync().thenAccept(data -> {
                    @Nullable String text = data.getText();
                    if (text != null) host.eventLoop().post(() ->
                            input.accept(() -> paste(field, connection, revision, start, end, text)));
                });
            }
            default -> { return false; }
        }
        return true;
    }

    /// Rejects clipboard completions after an intervening edit, selection change or focus loss.
    private void paste(TextInput field, long connection, long revision, int start, int end, String value) {
        if (focusedEditor() != field || connection != field.sessionId() || revision != field.editRevision()
                || start != field.selectionStartUtf16() || end != field.selectionEndUtf16()) return;
        String singleLine = value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
        int caret = start + singleLine.length();
        field.applyTextEdit(new TextEditTransaction(connection, revision, field.session().nextSequence(),
                start, end, singleLine, "", caret, caret));
    }

    /// Detaches focus listeners and cancels active native or remote IME adapters during teardown.
    void close(boolean surfaceClosed) {
        if (ime == null && remoteIme == null) return;
        ui.focusManager().setFocusListener(null);
        if (remoteIme != null) disconnectEditor(remoteIme);
        if (ime != null && !surfaceClosed) disconnectEditor(ime);
        editor = null;
    }

    /// Maps common virtual key codes independently of printable text.
    static PhysicalKey physicalKey(int code) {
        if (code >= 'A' && code <= 'Z') return PhysicalKey.values()[code - 'A'];
        if (code >= '0' && code <= '9') return PhysicalKey.values()[PhysicalKey.DIGIT_0.ordinal() + code - '0'];
        return switch (code) {
            case 112 -> PhysicalKey.F1;
            case 113 -> PhysicalKey.F2;
            case 114 -> PhysicalKey.F3;
            case 115 -> PhysicalKey.F4;
            case 116 -> PhysicalKey.F5;
            case 117 -> PhysicalKey.F6;
            case 118 -> PhysicalKey.F7;
            case 119 -> PhysicalKey.F8;
            case 120 -> PhysicalKey.F9;
            case 121 -> PhysicalKey.F10;
            case 122 -> PhysicalKey.F11;
            case 123 -> PhysicalKey.F12;
            case 8 -> PhysicalKey.BACKSPACE;
            case 9 -> PhysicalKey.TAB;
            case 13 -> PhysicalKey.ENTER;
            case 16 -> PhysicalKey.SHIFT;
            case 17 -> PhysicalKey.CONTROL;
            case 18 -> PhysicalKey.ALT;
            case 27 -> PhysicalKey.ESCAPE;
            case 32 -> PhysicalKey.SPACE;
            case 33 -> PhysicalKey.PAGE_UP;
            case 34 -> PhysicalKey.PAGE_DOWN;
            case 35 -> PhysicalKey.END;
            case 36 -> PhysicalKey.HOME;
            case 37 -> PhysicalKey.LEFT;
            case 38 -> PhysicalKey.UP;
            case 39 -> PhysicalKey.RIGHT;
            case 40 -> PhysicalKey.DOWN;
            case 45 -> PhysicalKey.INSERT;
            case 46 -> PhysicalKey.DELETE;
            case 91, 92 -> PhysicalKey.META;
            case 188 -> PhysicalKey.COMMA;
            case 190 -> PhysicalKey.PERIOD;
            default -> PhysicalKey.UNKNOWN;
        };
    }
}
